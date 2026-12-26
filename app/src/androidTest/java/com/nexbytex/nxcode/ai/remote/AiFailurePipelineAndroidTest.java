package com.nexbytex.nxcode.ai.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.credentials.AiCredentialException;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.http.HttpCall;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.http.HttpTransport;
import com.nexbytex.nxcode.ui.ai.AiChatSession;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * On-device verification of the remote failure pipeline: credential lookup,
 * request construction, HTTP status classification and the chat session's
 * error delivery. Everything is fake — an in-memory credential store, a fixed
 * network state and a queued transport — so this test never touches production
 * preferences, credentials or the network.
 */
@RunWith(AndroidJUnit4.class)
public class AiFailurePipelineAndroidTest {

    private static final String FAKE_KEY = "fake-gemini-key-device-test-0001";
    private static final long MESSAGE_ID = 7L;

    /** Captured from the Generative Language API with a deliberately fake key. */
    private static final String GEMINI_INVALID_KEY_BODY = "{"
            + "\"error\":{"
            + "\"code\":400,"
            + "\"message\":\"API key not valid. Please pass a valid API key.\","
            + "\"status\":\"INVALID_ARGUMENT\","
            + "\"details\":[{"
            + "\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\","
            + "\"reason\":\"API_KEY_INVALID\","
            + "\"domain\":\"googleapis.com\","
            + "\"metadata\":{\"service\":\"generativelanguage.googleapis.com\"}"
            + "}]}}";

    private static final String GEMINI_SUCCESS_SSE =
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hello\"}]}}]}\n"
                    + "\n"
                    + "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\" world\"}]},"
                    + "\"finishReason\":\"STOP\"}]}\n"
                    + "\n";

    private AiExecutor executor;

    @After
    public void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Test
    public void rejectedKeyArrivesAsAnActionableConfigurationError() {
        QueueTransport transport = new QueueTransport()
                .enqueue(400, "application/json", GEMINI_INVALID_KEY_BODY);
        Harness harness = harness(transport);

        boolean accepted = harness.session.send(request(), MESSAGE_ID, harness.listener);

        assertTrue(accepted);
        assertEquals(1, harness.listener.failures);
        assertEquals(0, harness.listener.completions);
        assertNotNull(harness.listener.error);
        assertEquals(AiErrorCode.CONFIG_INVALID, harness.listener.error.getCode());
        assertTrue(harness.listener.error.getMessage().contains("rejected the API key"));
        assertTrue(harness.listener.error.getMessage().contains("Settings"));
        assertFalse(harness.listener.error.getMessage().contains(FAKE_KEY));

        HttpRequest sent = transport.lastRequest();
        assertEquals("POST", sent.getMethod());
        assertEquals(FAKE_KEY, sent.getHeaders().get("x-goog-api-key"));
        assertFalse(sent.getUrl().contains(FAKE_KEY));
        assertTrue(sent.getUrl().contains("gemini-flash-latest:streamGenerateContent"));
        assertEquals(1, transport.requests.size());
    }

    @Test
    public void successfulStreamReachesTheSessionAsOneCompletedAnswer() {
        QueueTransport transport = new QueueTransport()
                .enqueue(200, "text/event-stream", GEMINI_SUCCESS_SSE);
        Harness harness = harness(transport);

        boolean accepted = harness.session.send(request(), MESSAGE_ID, harness.listener);

        assertTrue(accepted);
        assertEquals(0, harness.listener.failures);
        assertEquals(1, harness.listener.completions);
        assertEquals("Hello world", harness.listener.completedText);
        assertEquals(2, harness.listener.deltas.size());
        assertEquals("Hello world", harness.listener.deltas.get(1));
        assertFalse(harness.session.isRunning());
    }

    @Test
    public void missingCredentialFailsBeforeAnyRequestIsOpened() {
        QueueTransport transport = new QueueTransport();
        Harness harness = harness(transport, false);

        harness.session.send(request(), MESSAGE_ID, harness.listener);

        assertEquals(1, harness.listener.failures);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, harness.listener.error.getCode());
        assertEquals(0, transport.requests.size());
    }

    private Harness harness(QueueTransport transport) {
        return harness(transport, true);
    }

    private Harness harness(QueueTransport transport, boolean withCredential) {
        MemoryCredentialStore store = new MemoryCredentialStore();
        if (withCredential) {
            store.put(GeminiProvider.PROVIDER_ID, FAKE_KEY);
        }
        GeminiProvider provider = new GeminiProvider(store, transport, () -> true);
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(provider);
        executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        return new Harness(new AiChatSession(executor));
    }

    private static AiRequest request() {
        return AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addMessage(AiMessage.user("hello"))
                .build();
    }

    private static final class Harness {

        final AiChatSession session;
        final RecordingListener listener = new RecordingListener();

        Harness(AiChatSession session) {
            this.session = session;
        }
    }

    private static final class RecordingListener implements AiChatSession.Listener {

        final List<String> deltas = new ArrayList<>();
        int failures;
        int completions;
        int cancellations;
        String completedText;
        AiError error;

        @Override
        public void onText(long messageId, @NonNull String accumulatedText) {
            deltas.add(accumulatedText);
        }

        @Override
        public void onCompleted(long messageId, @NonNull String text) {
            completions++;
            completedText = text;
        }

        @Override
        public void onFailed(long messageId, @Nullable String partialText, @NonNull AiError error) {
            failures++;
            this.error = error;
        }

        @Override
        public void onCancelled(long messageId, @Nullable String partialText) {
            cancellations++;
        }
    }

    private static final class MemoryCredentialStore implements AiCredentialStore {

        private final Map<String, String> values = new HashMap<>();

        void put(String providerId, String secret) {
            values.put(providerId, secret);
        }

        @Nullable
        @Override
        public AiSecret get(@NonNull String providerId) {
            String value = values.get(providerId);
            return value == null ? null : new AiSecret(value);
        }

        @Override
        public boolean has(@NonNull String providerId) {
            return values.containsKey(providerId);
        }

        @Override
        public void save(@NonNull String providerId, @NonNull String secret)
                throws AiCredentialException {
            values.put(providerId, secret);
        }

        @Override
        public void clear(@NonNull String providerId) {
            values.remove(providerId);
        }
    }

    private static final class QueueTransport implements HttpTransport {

        private final Deque<FakeCall> queued = new ArrayDeque<>();
        final List<HttpRequest> requests = new ArrayList<>();

        QueueTransport enqueue(int status, @Nullable String contentType, String body) {
            queued.add(new FakeCall(status, contentType, body));
            return this;
        }

        @NonNull
        HttpRequest lastRequest() {
            return requests.get(requests.size() - 1);
        }

        @NonNull
        @Override
        public HttpCall open(@NonNull HttpRequest request) throws IOException {
            requests.add(request);
            FakeCall call = queued.poll();
            if (call == null) {
                throw new IOException("no queued response");
            }
            return call;
        }
    }

    private static final class FakeCall implements HttpCall {

        private final int status;
        @Nullable
        private final String contentType;
        private final String[] lines;
        private int index;
        private boolean closed;

        FakeCall(int status, @Nullable String contentType, String body) {
            this.status = status;
            this.contentType = contentType;
            this.lines = splitLines(body);
        }

        @Override
        public int getStatusCode() {
            return status;
        }

        @Nullable
        @Override
        public String getHeaderField(@NonNull String name) {
            return "content-type".equalsIgnoreCase(name) ? contentType : null;
        }

        @Nullable
        @Override
        public String readLine() {
            if (closed || index >= lines.length) {
                return null;
            }
            return lines[index++];
        }

        @Override
        public void close() {
            closed = true;
        }

        private static String[] splitLines(String body) {
            List<String> out = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < body.length(); i++) {
                if (body.charAt(i) == '\n') {
                    out.add(stripCr(body.substring(start, i)));
                    start = i + 1;
                }
            }
            if (start < body.length()) {
                out.add(stripCr(body.substring(start)));
            }
            return out.toArray(new String[0]);
        }

        private static String stripCr(String line) {
            return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
        }
    }
}
