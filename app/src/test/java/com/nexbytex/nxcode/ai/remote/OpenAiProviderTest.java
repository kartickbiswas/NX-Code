package com.nexbytex.nxcode.ai.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.http.HttpTransportException;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.MemoryCredentialStore;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Network;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Observer;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.OpenFailureTransport;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Response;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Transport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI provider behaviour against a deterministic HTTP transport: auth header
 * placement, documented request parameters, SSE parsing, finish/error mapping,
 * cancellation, timeouts and secret redaction.
 */
public class OpenAiProviderTest {

    private static final String ENDPOINT =
            "https://api.openai.com/v1/chat/completions";

    private MemoryCredentialStore credentials;
    private Network network;
    private Transport transport;
    private OpenAiProvider provider;
    private AiCancellationToken token;

    @Before
    public void setUp() {
        credentials = new MemoryCredentialStore()
                .put(OpenAiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        network = new Network();
        transport = new Transport();
        provider = new OpenAiProvider(credentials, transport, network);
        token = new AiCancellationToken();
        transport.token = token;
    }

    // ------------------------------------------------------------- registration

    @Test
    public void registersCuratedModelsAndHonestCapabilities() {
        assertEquals("openai", provider.getId());
        assertEquals("OpenAI", provider.getDisplayName());
        assertEquals("gpt-4.1-mini", provider.getDefaultModelId());
        assertTrue("remote providers need a key", provider.requiresCredential());
        assertTrue(provider.isAvailable());

        AiProviderCapabilities capabilities = provider.getCapabilities();
        assertTrue(capabilities.supportsStreaming());
        assertTrue(capabilities.supportsSystemMessages());
        assertTrue(capabilities.supportsModelSelection());
        assertTrue(capabilities.supportsPerformanceLevels());
        assertTrue(capabilities.supportsReasoningControl());
        assertFalse("vision inputs are not implemented yet",
                capabilities.supportsVisionInput());
        assertFalse("document uploads are not implemented yet",
                capabilities.supportsDocumentInput());
        assertFalse("native tool calling is not implemented yet",
                capabilities.supportsToolCalling());

        assertTrue(provider.getModels().size() >= 4);
        AiModel gpt5 = findModel("gpt-5");
        assertNotNull(gpt5);
        assertTrue("gpt-5 exposes reasoning", gpt5.getCapabilities().supportsReasoning());
        AiModel gpt41 = findModel("gpt-4.1");
        assertNotNull(gpt41);
        assertFalse("gpt-4.1 is not a reasoning model",
                gpt41.getCapabilities().supportsReasoning());
    }

    @Test
    public void availabilityRequiresBothNetworkAndAStoredKey() {
        assertTrue(provider.isAvailable());

        network.online = false;
        assertFalse("offline is unavailable", provider.isAvailable());

        network.online = true;
        credentials.clear(OpenAiProvider.PROVIDER_ID);
        assertFalse("missing key is unavailable", provider.isAvailable());
    }

    @Test
    public void missingCredentialFailsBeforeAnyNetworkCall() {
        credentials.clear(OpenAiProvider.PROVIDER_ID);
        Observer observer = new Observer();

        provider.execute(request("hello"), observer, token);

        assertEquals("no HTTP exchange is opened", 0, transport.opens);
        assertEquals(1, observer.terminals());
        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("API key"));
        assertTrue(observer.failure.getMessage().contains("Settings"));
    }

    // ------------------------------------------------------------ request shape

    @Test
    public void sendsAuthenticatedStreamingRequestWithHistory() throws Exception {
        AiRequest request = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addSystem("Be terse.")
                .addUser("Hi")
                .modelId("gpt-4.1-mini")
                .temperature(0.3)
                .build();
        Response response = Response.sse(sse(
                delta("Hel", null),
                delta("lo", "stop"),
                "[DONE]"));

        Observer observer = execute(request, response);

        assertEquals("exactly one terminal outcome", 1, observer.terminals());
        assertEquals(java.util.Arrays.asList("Hel", "lo"), observer.deltas);
        assertEquals("Hello", observer.completedText);
        assertEquals(AiFinishReason.STOP, observer.finishReason);

        assertEquals(1, transport.opens);
        HttpRequest sent = transport.lastRequest();
        assertEquals(ENDPOINT, sent.getUrl());
        assertEquals("POST", sent.getMethod());
        assertEquals("Bearer " + RemoteTestFakes.API_KEY,
                sent.getHeaders().get("Authorization"));
        assertEquals("application/json", sent.getHeaders().get("Content-Type"));
        assertEquals("text/event-stream", sent.getHeaders().get("Accept"));
        assertEquals(15_000, sent.getConnectTimeoutMs());
        assertEquals(45_000, sent.getReadTimeoutMs());
        assertFalse("request logging must not expose the key",
                sent.toString().contains(RemoteTestFakes.API_KEY));
        assertTrue("the call is always closed", transport.lastCall.isClosed());

        JSONObject body = new JSONObject(sent.getBody());
        assertEquals("gpt-4.1-mini", body.getString("model"));
        assertTrue(body.getBoolean("stream"));
        assertEquals(1536, body.getInt("max_completion_tokens"));
        assertEquals(0.3, body.getDouble("temperature"), 0.0001);
        assertFalse("non-reasoning models carry no reasoning_effort",
                body.has("reasoning_effort"));

        JSONArray messages = body.getJSONArray("messages");
        assertEquals(2, messages.length());
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        assertEquals("Be terse.", messages.getJSONObject(0).getString("content"));
        assertEquals("user", messages.getJSONObject(1).getString("role"));
        assertEquals("Hi", messages.getJSONObject(1).getString("content"));
    }

    @Test
    public void attachedContextIsSentAsTheLeadingSystemMessage() throws Exception {
        AssembledAiContext context = new AiContextAssembler().assemble(
                java.util.Collections.singletonList(
                        RemoteContextFakes.source("Open file A.java", "line one")));
        AiRequest request = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addSystem("Be terse.")
                .addUser("What does this do?")
                .context(context)
                .build();

        JSONArray messages = captureBody(request).getJSONArray("messages");

        assertEquals(3, messages.length());
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        String leading = messages.getJSONObject(0).getString("content");
        assertTrue(leading, leading.contains("Shared context"));
        assertTrue(leading, leading.contains("[Open file A.java]"));
        assertTrue(leading, leading.contains("line one"));
        assertEquals("the user's own system message follows the context",
                "Be terse.", messages.getJSONObject(1).getString("content"));
        assertEquals("user", messages.getJSONObject(2).getString("role"));
        assertEquals("What does this do?",
                messages.getJSONObject(2).getString("content"));
    }

    @Test
    public void usesTheProviderDefaultModelWhenTheRequestOmitsOne() throws Exception {
        JSONObject body = captureBody(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello")
                .build());

        assertEquals("gpt-4.1-mini", body.getString("model"));
    }

    @Test
    public void mapsPerformanceLevelsToBudgetsAndReasoningEffort() throws Exception {
        JSONObject fast = captureBody(levelRequest("gpt-5", AiPerformanceLevel.FAST, 0.7));
        assertEquals(512, fast.getInt("max_completion_tokens"));
        assertEquals("low", fast.getString("reasoning_effort"));
        assertFalse("reasoning models reject sampling parameters", fast.has("temperature"));

        JSONObject balanced = captureBody(
                levelRequest("gpt-5-mini", AiPerformanceLevel.BALANCED, null));
        assertEquals(1536, balanced.getInt("max_completion_tokens"));
        assertEquals("medium", balanced.getString("reasoning_effort"));

        JSONObject deep = captureBody(
                levelRequest("o4-mini", AiPerformanceLevel.DEEP, null));
        assertEquals(4096, deep.getInt("max_completion_tokens"));
        assertEquals("high", deep.getString("reasoning_effort"));

        AiRequest explicit = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId("gpt-5")
                .maxTokens(99)
                .performanceLevel(AiPerformanceLevel.DEEP)
                .build();
        assertEquals("an explicit budget wins", 99,
                captureBody(explicit).getInt("max_completion_tokens"));
    }

    @Test
    public void timeoutsGrowWithThePerformanceLevel() {
        assertEquals(30_000, captureReadTimeout(levelRequest(
                "gpt-4o-mini", AiPerformanceLevel.FAST, null)));
        assertEquals(45_000, captureReadTimeout(levelRequest(
                "gpt-4o-mini", AiPerformanceLevel.BALANCED, null)));
        assertEquals(90_000, captureReadTimeout(levelRequest(
                "gpt-4o-mini", AiPerformanceLevel.DEEP, null)));
    }

    @Test
    public void keepsTemperatureForNonReasoningModels() throws Exception {
        JSONObject body = captureBody(levelRequest(
                "gpt-4o", AiPerformanceLevel.BALANCED, 0.2));

        assertTrue(body.has("temperature"));
        assertEquals(0.2, body.getDouble("temperature"), 0.0001);
        assertFalse(body.has("reasoning_effort"));
    }

    @Test
    public void toolMessagesAreRejectedBeforeTheNetwork() {
        AiRequest request = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hi")
                .addMessage(AiMessage.of(AiRole.TOOL, "result"))
                .build();
        Observer observer = new Observer();

        provider.execute(request, observer, token);

        assertEquals(0, transport.opens);
        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.INVALID_REQUEST, observer.failure.getCode());
    }

    // ------------------------------------------------------------ stream parsing

    @Test
    public void streamErrorEventFailsAndRedactsTheServerMessage() {
        Response response = Response.sse(sse(
                "{\"error\":{\"message\":\"Invalid key sk-abcdef123456\"}}"));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        AiError failure = observer.failure;
        assertNotNull(failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, failure.getCode());
        assertTrue(failure.getMessage().contains("OpenAI reported"));
        assertTrue(failure.getMessage().contains("sk-[redacted]"));
        assertFalse("the raw key must never appear",
                failure.getMessage().contains("sk-abcdef123456"));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void truncatedStreamFailsInsteadOfReportingSuccess() {
        Response response = Response.sse(sse(delta("partial", null)));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(java.util.Collections.singletonList("partial"), observer.deltas);
        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("before it was complete"));
    }

    @Test
    public void malformedStreamFailsCleanly() {
        Response response = Response.sse(sse("not-json"));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("unreadable stream"));
    }

    @Test
    public void lengthFinishReasonIsReported() {
        Response response = Response.sse(sse(delta("cut", "length"), "[DONE]"));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(AiFinishReason.LENGTH, observer.finishReason);
        assertEquals("cut", observer.completedText);
    }

    @Test
    public void unsupportedFinishReasonFailsExplicitly() {
        Response response = Response.sse(sse(delta("x", "content_filter"), "[DONE]"));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("content_filter"));
    }

    @Test
    public void nonStreamedJsonCompletionIsAccepted() {
        Response response = Response.json(200,
                "{\"choices\":[{\"message\":{\"content\":\"Hi there\"},"
                        + "\"finish_reason\":\"length\"}]}");
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        assertEquals("Hi there", observer.completedText);
        assertEquals(AiFinishReason.LENGTH, observer.finishReason);
        assertTrue("non-streamed responses emit no deltas", observer.deltas.isEmpty());
    }

    @Test
    public void unreadableNonStreamedBodyFailsWithServerDetail() {
        Response response = Response.json(200,
                "{\"error\":{\"message\":\"model not found\"}}");
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("model not found"));
    }

    // ------------------------------------------------------------- HTTP failures

    @Test
    public void httpFailuresMapToHonestActionableErrors() {
        assertFailure(401, "{\"error\":{\"message\":\"bad key \"}}",
                AiErrorCode.CONFIG_INVALID, "rejected the API key");
        assertFailure(403, "{}", AiErrorCode.CONFIG_INVALID, "rejected the API key");
        assertFailure(404, "{}", AiErrorCode.CONFIG_INVALID, "model or endpoint");
        assertFailure(429, "{}", AiErrorCode.EXECUTION_FAILED, "rate limit");
        assertFailure(500, "{}", AiErrorCode.EXECUTION_FAILED, "unavailable");
        assertFailure(400, "{\"error\":{\"message\":\"bad api_key=abcdef\"}}",
                AiErrorCode.INVALID_REQUEST, "api_key=[redacted]");
    }

    @Test
    public void httpErrorNeverLeaksTheSubmittedKey() {
        Response response = Response.json(401,
                "{\"error\":{\"message\":\"Incorrect API key provided: "
                        + RemoteTestFakes.API_KEY + "\"}}");
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        String rendered = observer.failure.getMessage()
                + " " + observer.failure.getDetail() + " " + observer.failure;
        assertFalse(rendered.contains(RemoteTestFakes.API_KEY));
    }

    // -------------------------------------------------- transport/cancellation

    @Test
    public void transportFailureIsReportedWithoutSecrets() {
        Response response = Response.sse("").failOnRead(0,
                new IOException("connection reset; Bearer " + RemoteTestFakes.API_KEY));
        Observer observer = execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello").build(), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("Could not reach OpenAI"));
        assertNotNull(observer.failure.getDetail());
        assertTrue(observer.failure.getDetail().contains("IOException"));
        assertFalse(observer.failure.getDetail().contains(RemoteTestFakes.API_KEY));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void cancellationBeforeStartNeverOpensTheNetwork() {
        token.cancel();
        Observer observer = new Observer();

        provider.execute(request("hello"), observer, token);

        assertEquals(0, transport.opens);
        assertTrue(observer.events.isEmpty());
    }

    @Test
    public void midStreamCancellationStopsWithoutATerminalEvent() {
        Response response = Response.sse(sse(
                delta("one", null),
                delta("two", "stop"),
                "[DONE]")).cancelOnRead(2);
        transport.enqueue(response);
        Observer observer = new Observer();

        provider.execute(request("hello"), observer, token);

        assertTrue(token.isCancelled());
        assertEquals(java.util.Collections.singletonList("one"), observer.deltas);
        assertEquals("a cancelled request reports no completion", 0, observer.terminals());
    }

    // --------------------------------------------------------------- diagnostics

    @Test
    public void missingCredentialIsDiagnosedAsItsOwnStage() {
        credentials.clear(OpenAiProvider.PROVIDER_ID);
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer = new Observer();
        try {
            provider.execute(request("hello"), observer, token);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals("no HTTP exchange is opened", 0, transport.opens);
        assertEquals(1, observer.terminals());
        String failure = firstLineStartingWith(lines, "ai-failure ");
        assertNotNull(failure);
        assertTrue(failure, failure.contains("provider=openai"));
        assertTrue(failure, failure.contains("stage=credential"));
        assertTrue(failure, failure.contains("code=CONFIG_INVALID"));
        for (String line : lines) {
            assertFalse("no credential is logged", line.contains(RemoteTestFakes.API_KEY));
        }
    }

    @Test
    public void outgoingRequestIsLoggedWithHostPathAndModelOnly() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                    .addUser("hello")
                    .modelId("gpt-4o-mini")
                    .build(),
                    Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        } finally {
            AiDiagnostics.setSink(null);
        }

        String request = firstLineStartingWith(lines, "ai-request ");
        assertNotNull(request);
        assertTrue(request, request.startsWith("ai-request provider=openai method=POST"));
        assertTrue(request, request.contains("model=gpt-4o-mini"));
        assertTrue(request, request.contains("host=api.openai.com"));
        assertTrue(request, request.contains("path=/v1/chat/completions"));
        assertFalse("no query string is logged", request.contains("?"));
        assertFalse("no credential is logged", request.contains(RemoteTestFakes.API_KEY));

        String response = firstLineStartingWith(lines, "ai-response ");
        assertNotNull(response);
        assertTrue(response, response.startsWith("ai-response provider=openai http=200"));
        assertTrue(response, response.contains("headers_ms="));

        String stream = firstLineStartingWith(lines, "ai-stream ");
        assertNotNull(stream);
        assertTrue(stream,
                stream.startsWith("ai-stream provider=openai stage=complete http=200"));
        assertTrue(stream, stream.contains("events=2"));
        assertTrue(stream, stream.contains("chars=2"));
        for (String line : lines) {
            assertFalse("no prompt text is logged", line.contains("hello"));
            assertFalse("no credential is logged", line.contains(RemoteTestFakes.API_KEY));
        }
    }

    @Test
    public void httpErrorStatusIsClassifiedAndRetryAfterIsReported() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer;
        try {
            observer = execute(request("hello"), Response.json(429,
                    "{\"error\":{\"message\":\"Rate limit reached\"}}")
                    .retryAfter("30"));
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(1, observer.terminals());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("retry after 30 seconds"));

        String http = firstLineStartingWith(lines, "ai-http ");
        assertNotNull(http);
        assertTrue(http, http.startsWith("ai-http provider=openai stage=http http=429"));
        assertTrue(http, http.contains("classification=rate_limited"));

        String response = firstLineStartingWith(lines, "ai-response ");
        assertNotNull(response);
        assertTrue(response, response.contains("http=429"));
        assertTrue(response, response.contains("retry_after=30"));
        for (String line : lines) {
            assertFalse("no server text is logged", line.contains("Rate limit reached"));
            assertFalse("no credential is logged", line.contains(RemoteTestFakes.API_KEY));
        }
    }

    @Test
    public void headerWaitTimeoutIsNotReportedAsAStreamingStall() {
        OpenFailureTransport failing = new OpenFailureTransport().failWith(
                new HttpTransportException(HttpTransportException.Stage.HEADERS,
                        new SocketTimeoutException("Read timed out")));
        OpenAiProvider guarded = new OpenAiProvider(credentials, failing, network);
        Observer observer = new Observer();
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            guarded.execute(request("hello"), observer, token);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("did not start responding within 45 seconds"));
        assertFalse(message, message.contains("while generating the answer"));
        assertFalse(message, message.contains("rejected the API key"));

        String failure = firstLineStartingWith(lines, "ai-failure ");
        assertNotNull(failure);
        assertTrue(failure, failure.contains("stage=headers"));
        assertTrue(failure, failure.contains("exception=SocketTimeoutException"));
    }

    @Test
    public void connectFailureNamesTheConnectionPhase() {
        OpenFailureTransport failing = new OpenFailureTransport().failWith(
                new HttpTransportException(HttpTransportException.Stage.CONNECT,
                        new SocketTimeoutException("connect timed out")));
        OpenAiProvider guarded = new OpenAiProvider(credentials, failing, network);
        Observer observer = new Observer();

        guarded.execute(request("hello"), observer, token);

        assertEquals(1, observer.terminals());
        assertTrue(observer.failure.getMessage(), observer.failure.getMessage()
                .contains("Could not connect to OpenAI within 15 seconds"));
        assertFalse(observer.failure.getMessage().contains("streaming"));
    }

    @Test
    public void streamStallIsDiagnosedWithTimingAndKeepsPartialText() {
        Response response = Response.sse(sse(
                delta("partial answer", null),
                delta(" never arrived", "stop")))
                .failOnRead(2, new SocketTimeoutException("Read timed out"));
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer;
        try {
            observer = execute(request("hello"), response);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(java.util.Collections.singletonList("partial answer"), observer.deltas);
        assertEquals(1, observer.terminals());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("stopped sending data for 45 seconds"));
        assertTrue(message, message.contains("partial answer is kept"));

        String failure = firstLineStartingWith(lines, "ai-failure ");
        assertNotNull(failure);
        assertTrue(failure, failure.contains("stage=stream"));
        assertTrue(failure, failure.contains("http=200"));
        assertTrue(failure, failure.contains("chars=14"));
        for (String line : lines) {
            assertFalse("no generated text is logged", line.contains("partial answer"));
        }
    }

    @Test
    public void errorBodyReadFailureStillReportsTheHttpStatus() {
        Response response = Response.json(503, "{}")
                .failOnRead(0, new SocketTimeoutException("Read timed out"));
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer;
        try {
            observer = execute(request("hello"), response);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(1, observer.terminals());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("HTTP 503"));
        assertTrue(message, message.contains("temporarily unavailable"));
        assertFalse(message, message.contains("Could not reach"));

        String failure = firstLineStartingWith(lines, "ai-failure ");
        assertNotNull(failure);
        assertTrue(failure, failure.contains("stage=error-body"));
        assertTrue(failure, failure.contains("http=503"));
    }

    @Test
    public void truncatedStreamIsLoggedAsTruncatedNotComplete() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        try {
            execute(request("hello"), Response.sse(sse(delta("partial", null))));
        } finally {
            AiDiagnostics.setSink(null);
        }

        String stream = firstLineStartingWith(lines, "ai-stream ");
        assertNotNull(stream);
        assertTrue(stream, stream.contains("stage=truncated"));
        assertTrue(stream, stream.contains("chars=7"));
        assertFalse("a truncated stream is never logged as complete",
                stream.contains("stage=complete"));
    }

    @Test
    public void cancelledStreamIsLoggedWithItsStage() {
        Response response = Response.sse(sse(
                delta("one", null),
                delta("two", "stop"),
                "[DONE]")).cancelOnRead(2);
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer = new Observer();
        try {
            transport.enqueue(response);
            provider.execute(request("hello"), observer, token);
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals("a cancelled request reports no terminal", 0, observer.terminals());
        String stream = firstLineStartingWith(lines, "ai-stream ");
        assertNotNull(stream);
        assertTrue(stream, stream.contains("stage=cancelled"));
    }

    // ------------------------------------------------------------------ helpers

    @Nullable
    private static String firstLineStartingWith(List<String> lines, String prefix) {
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                return line;
            }
        }
        return null;
    }

    private Observer execute(AiRequest request, Response response) {
        Observer observer = new Observer();
        transport.enqueue(response);
        provider.execute(request, observer, token);
        return observer;
    }

    private void assertFailure(int status, String body, AiErrorCode code, String fragment) {
        Observer observer = execute(request("hello"), Response.json(status, body));

        assertEquals(1, observer.terminals());
        assertNotNull(observer.failure);
        assertEquals("HTTP " + status, code, observer.failure.getCode());
        assertTrue("HTTP " + status + ": " + observer.failure.getMessage(),
                observer.failure.getMessage().contains(fragment));
    }

    private JSONObject captureBody(AiRequest request) {
        transport.enqueue(Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        provider.execute(request, new Observer(), token);
        HttpRequest sent = transport.lastRequest();
        assertNotNull(sent.getBody());
        try {
            return new JSONObject(sent.getBody());
        } catch (JSONException malformed) {
            throw new AssertionError("request body is not JSON", malformed);
        }
    }

    private int captureReadTimeout(AiRequest request) {
        transport.enqueue(Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        provider.execute(request, new Observer(), token);
        return transport.lastRequest().getReadTimeoutMs();
    }

    private static AiRequest request(String content) {
        return AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser(content)
                .build();
    }

    private static AiRequest levelRequest(String model,
                                          AiPerformanceLevel level,
                                          @Nullable Double temperature) {
        AiRequest.Builder builder = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId(model)
                .performanceLevel(level);
        if (temperature != null) {
            builder.temperature(temperature);
        }
        return builder.build();
    }

    @Nullable
    private AiModel findModel(String id) {
        for (AiModel model : provider.getModels()) {
            if (model.getId().equals(id)) {
                return model;
            }
        }
        return null;
    }

    @NonNull
    private static String sse(String... dataPayloads) {
        StringBuilder body = new StringBuilder();
        for (String payload : dataPayloads) {
            body.append("data: ").append(payload).append("\n\n");
        }
        return body.toString();
    }

    @NonNull
    private static String delta(String content, @Nullable String finishReason) {
        return "{\"choices\":[{\"delta\":{\"content\":\"" + content + "\"},"
                + "\"finish_reason\":"
                + (finishReason == null ? "null" : "\"" + finishReason + "\"")
                + "}]}";
    }
}
