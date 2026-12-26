package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiNetworkStatus;
import com.nexbytex.nxcode.ai.AiProviderObserver;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.credentials.AiCredentialException;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.http.HttpCall;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.http.HttpTransport;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic remote-provider fakes: in-memory credentials, fixed network
 * state, a queued HTTP transport that records requests, and an observer that
 * records every callback. No test touches the real network or a real key.
 */
final class RemoteTestFakes {

    static final String API_KEY = "sk-test-abc123SECRET";

    private RemoteTestFakes() {
    }

    static final class MemoryCredentialStore implements AiCredentialStore {

        private final Map<String, String> values = new HashMap<>();

        MemoryCredentialStore put(String providerId, String secret) {
            values.put(providerId, secret);
            return this;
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

    static final class Network implements AiNetworkStatus {

        boolean online = true;

        @Override
        public boolean isOnline() {
            return online;
        }
    }

    /** One queued HTTP response; line-oriented like the real transport. */
    static final class Response {

        final int status;
        @Nullable
        final String contentType;
        final String body;
        @Nullable
        String retryAfter;
        int failAtLine = -1;
        int cancelAtLine = -1;
        @Nullable
        IOException failure;

        private Response(int status, @Nullable String contentType, String body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }

        static Response sse(String body) {
            return new Response(200, "text/event-stream", body);
        }

        static Response json(int status, String body) {
            return new Response(status, "application/json", body);
        }

        Response retryAfter(@Nullable String value) {
            this.retryAfter = value;
            return this;
        }

        Response failOnRead(int line, IOException cause) {
            this.failAtLine = line;
            this.failure = cause;
            return this;
        }

        Response cancelOnRead(int line) {
            this.cancelAtLine = line;
            return this;
        }
    }

    static final class Transport implements HttpTransport {

        final List<HttpRequest> requests = new ArrayList<>();
        final Deque<Response> queued = new ArrayDeque<>();
        @Nullable
        AiCancellationToken token;
        @Nullable
        Call lastCall;
        int opens;

        Transport enqueue(Response response) {
            queued.add(response);
            return this;
        }

        @NonNull
        HttpRequest lastRequest() {
            if (requests.isEmpty()) {
                throw new AssertionError("no request was opened");
            }
            return requests.get(requests.size() - 1);
        }

        @NonNull
        @Override
        public HttpCall open(@NonNull HttpRequest request) throws IOException {
            opens++;
            requests.add(request);
            Response response = queued.poll();
            if (response == null) {
                throw new IOException("no queued response for " + request);
            }
            lastCall = new Call(response, token);
            return lastCall;
        }
    }

    /** Fails inside {@link HttpTransport#open} at a chosen stage. */
    static final class OpenFailureTransport implements HttpTransport {

        final List<HttpRequest> requests = new ArrayList<>();
        int opens;
        @Nullable
        IOException failure;

        OpenFailureTransport failWith(@NonNull IOException value) {
            this.failure = value;
            return this;
        }

        @Nullable
        HttpRequest lastRequest() {
            return requests.isEmpty() ? null : requests.get(requests.size() - 1);
        }

        @NonNull
        @Override
        public HttpCall open(@NonNull HttpRequest request) throws IOException {
            opens++;
            requests.add(request);
            IOException configured = failure;
            throw configured == null ? new IOException("no failure configured") : configured;
        }
    }

    static final class Call implements HttpCall {

        private final Response response;
        @Nullable
        private final AiCancellationToken token;
        private final String[] lines;
        private int index;
        private boolean closed;

        Call(Response response, @Nullable AiCancellationToken token) {
            this.response = response;
            this.token = token;
            this.lines = splitLines(response.body);
        }

        boolean isClosed() {
            return closed;
        }

        @Override
        public int getStatusCode() {
            return response.status;
        }

        @Nullable
        @Override
        public String getHeaderField(@NonNull String name) {
            if ("content-type".equalsIgnoreCase(name)) {
                return response.contentType;
            }
            if ("retry-after".equalsIgnoreCase(name)) {
                return response.retryAfter;
            }
            return null;
        }

        @Nullable
        @Override
        public String readLine() throws IOException {
            if (closed) {
                return null;
            }
            if (response.failAtLine == index) {
                index++;
                IOException failure = response.failure;
                throw failure == null ? new IOException("simulated read failure") : failure;
            }
            if (index >= lines.length) {
                return null;
            }
            String line = lines[index];
            boolean cancel = response.cancelAtLine >= 0 && index >= response.cancelAtLine;
            index++;
            if (cancel && token != null) {
                token.cancel();
            }
            return line;
        }

        @Override
        public void close() {
            closed = true;
        }

        /** Mirrors the transport: lines split on LF with a trailing CR removed. */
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

    /** Records every provider callback so terminal-count invariants are checkable. */
    static final class Observer implements AiProviderObserver {

        final List<String> deltas = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        boolean completed;
        String completedText;
        AiFinishReason finishReason;
        @Nullable
        AiError failure;

        @Override
        public void onTextDelta(@NonNull String delta) {
            deltas.add(delta);
            events.add("delta");
        }

        @Override
        public void onCompleted(@NonNull String text, @NonNull AiFinishReason reason) {
            completed = true;
            completedText = text;
            finishReason = reason;
            events.add("completed");
        }

        @Override
        public void onFailed(@NonNull AiError error) {
            failure = error;
            events.add("failed");
        }

        int terminals() {
            return (completed ? 1 : 0) + (failure == null ? 0 : 1);
        }
    }
}
