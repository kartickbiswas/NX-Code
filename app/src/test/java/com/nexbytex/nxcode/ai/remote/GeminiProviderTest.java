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
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiRole;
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
 * Gemini provider behaviour against a deterministic transport: API-key header,
 * role/system mapping, thinking-budget mapping, SSE and JSON parsing, finish and
 * error mapping, cancellation and secret redaction.
 */
public class GeminiProviderTest {

    private static final String ENDPOINT_PREFIX =
            "https://generativelanguage.googleapis.com/v1beta/models/";

    private MemoryCredentialStore credentials;
    private Network network;
    private Transport transport;
    private GeminiProvider provider;
    private AiCancellationToken token;

    @Before
    public void setUp() {
        credentials = new MemoryCredentialStore()
                .put(GeminiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        network = new Network();
        transport = new Transport();
        provider = new GeminiProvider(credentials, transport, network);
        token = new AiCancellationToken();
        transport.token = token;
    }

    // ------------------------------------------------------------- registration

    @Test
    public void registersCuratedModelsAndHonestCapabilities() {
        assertEquals("gemini", provider.getId());
        assertEquals("Google Gemini", provider.getDisplayName());
        assertEquals("gemini-flash-latest", provider.getDefaultModelId());
        assertTrue(provider.requiresCredential());
        assertTrue(provider.isAvailable());

        AiProviderCapabilities capabilities = provider.getCapabilities();
        assertTrue(capabilities.supportsStreaming());
        assertTrue(capabilities.supportsSystemMessages());
        assertTrue(capabilities.supportsModelSelection());
        assertTrue(capabilities.supportsPerformanceLevels());
        assertTrue(capabilities.supportsReasoningControl());
        assertFalse(capabilities.supportsVisionInput());
        assertFalse(capabilities.supportsDocumentInput());
        assertFalse(capabilities.supportsToolCalling());

        assertEquals(2, provider.getModels().size());
        assertNotNull(findModel("gemini-flash-latest"));
        assertTrue(findModel("gemini-3.8-flash").getCapabilities().supportsReasoning());
        assertNull("the pinned 2.5 Flash is retired for new users and answers 404",
                findModel("gemini-2.5-flash"));
        assertNull("2.0 Flash was shut down on 2026-06-01 and answers 404",
                findModel("gemini-2.0-flash"));
        assertFalse(provider.hasLiveModelList());
    }

    @Test
    public void availabilityRequiresBothNetworkAndAStoredKey() {
        assertTrue(provider.isAvailable());

        network.online = false;
        assertFalse(provider.isAvailable());

        network.online = true;
        credentials.clear(GeminiProvider.PROVIDER_ID);
        assertFalse(provider.isAvailable());
    }

    @Test
    public void missingCredentialFailsBeforeAnyNetworkCall() {
        credentials.clear(GeminiProvider.PROVIDER_ID);
        Observer observer = new Observer();

        provider.execute(request("hello"), observer, token);

        assertEquals(0, transport.opens);
        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("API key"));
    }

    // ------------------------------------------------------------ request shape

    @Test
    public void sendsKeyInHeaderAndMapsRolesAndSystemInstruction() throws Exception {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addSystem("Be terse.")
                .addUser("Hi")
                .addMessage(AiMessage.assistant("Hello!"))
                .modelId("gemini-2.5-flash")
                .temperature(0.4)
                .build();
        Response response = Response.sse(sse(
                candidate("Hel", null),
                candidate("lo", "STOP")));

        Observer observer = execute(request, response);

        assertEquals(java.util.Arrays.asList("Hel", "lo"), observer.deltas);
        assertEquals("Hello", observer.completedText);
        assertEquals(AiFinishReason.STOP, observer.finishReason);
        assertEquals(1, observer.terminals());

        HttpRequest sent = transport.lastRequest();
        assertEquals(ENDPOINT_PREFIX + "gemini-2.5-flash:streamGenerateContent?alt=sse",
                sent.getUrl());
        assertEquals("POST", sent.getMethod());
        assertEquals(RemoteTestFakes.API_KEY, sent.getHeaders().get("x-goog-api-key"));
        assertNull("the key must never travel as a bearer header",
                sent.getHeaders().get("Authorization"));
        assertFalse(sent.getUrl().contains(RemoteTestFakes.API_KEY));
        assertEquals(15_000, sent.getConnectTimeoutMs());
        assertEquals(45_000, sent.getReadTimeoutMs());
        assertTrue(transport.lastCall.isClosed());

        JSONObject body = new JSONObject(sent.getBody());
        JSONObject instruction = body.getJSONObject("systemInstruction");
        assertEquals("Be terse.", instruction.getJSONArray("parts")
                .getJSONObject(0).getString("text"));

        JSONArray contents = body.getJSONArray("contents");
        assertEquals(2, contents.length());
        assertEquals("user", contents.getJSONObject(0).getString("role"));
        assertEquals("Hi", contents.getJSONObject(0).getJSONArray("parts")
                .getJSONObject(0).getString("text"));
        assertEquals("model", contents.getJSONObject(1).getString("role"));
        assertEquals("Hello!", contents.getJSONObject(1).getJSONArray("parts")
                .getJSONObject(0).getString("text"));

        JSONObject generation = body.getJSONObject("generationConfig");
        assertEquals(1536, generation.getInt("maxOutputTokens"));
        assertEquals(0.4, generation.getDouble("temperature"), 0.0001);
        assertFalse("Balanced keeps the model's own thinking default",
                generation.has("thinkingConfig"));
    }

    @Test
    public void attachedContextJoinsTheSystemInstructionAheadOfUserSystemText() throws Exception {
        AssembledAiContext context = new AiContextAssembler().assemble(
                java.util.Collections.singletonList(
                        RemoteContextFakes.source("Open file A.java", "line one")));
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addSystem("Be terse.")
                .addUser("What does this do?")
                .context(context)
                .build();

        JSONObject body = captureBody(request);

        String instruction = body.getJSONObject("systemInstruction")
                .getJSONArray("parts").getJSONObject(0).getString("text");
        int header = instruction.indexOf("Shared context");
        int label = instruction.indexOf("[Open file A.java]");
        int content = instruction.indexOf("line one");
        int ownSystem = instruction.indexOf("Be terse.");
        assertTrue("context header first", header >= 0 && header < label);
        assertTrue("label before content", label < content);
        assertTrue("the user's own system text follows the context",
                content < ownSystem);

        JSONArray contents = body.getJSONArray("contents");
        assertEquals(1, contents.length());
        assertEquals("user", contents.getJSONObject(0).getString("role"));
        assertEquals("What does this do?", contents.getJSONObject(0)
                .getJSONArray("parts").getJSONObject(0).getString("text"));
    }

    @Test
    public void usesTheProviderDefaultModelWhenTheRequestOmitsOne() throws Exception {
        JSONObject body = captureBody(AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .build());

        assertNotNull(body);
        assertTrue(transport.lastRequest().getUrl().contains("gemini-flash-latest"));
    }

    @Test
    public void mapsPerformanceLevelsToThinkingBudgets() throws Exception {
        JSONObject fastFlash = captureBody(levelRequest(
                "gemini-2.5-flash", AiPerformanceLevel.FAST));
        assertEquals(512, fastFlash.getJSONObject("generationConfig")
                .getInt("maxOutputTokens"));
        assertEquals(0, thinkingBudget(fastFlash));

        JSONObject fastPro = captureBody(levelRequest(
                "gemini-2.5-pro", AiPerformanceLevel.FAST));
        assertEquals("Pro documents a 128-token minimum", 128, thinkingBudget(fastPro));

        JSONObject deep = captureBody(levelRequest(
                "gemini-2.5-flash", AiPerformanceLevel.DEEP));
        assertEquals(4096, deep.getJSONObject("generationConfig")
                .getInt("maxOutputTokens"));
        assertEquals(8192, thinkingBudget(deep));

        JSONObject balanced = captureBody(levelRequest(
                "gemini-2.5-flash", AiPerformanceLevel.BALANCED));
        assertFalse(balanced.getJSONObject("generationConfig").has("thinkingConfig"));

        JSONObject nonThinking = captureBody(levelRequest(
                "gemini-2.0-flash", AiPerformanceLevel.DEEP));
        assertFalse("2.0 models expose no thinking budget",
                nonThinking.getJSONObject("generationConfig").has("thinkingConfig"));
    }

    @Test
    public void explicitBudgetWinsOverTheLevelDefault() throws Exception {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId("gemini-2.5-flash")
                .maxTokens(77)
                .performanceLevel(AiPerformanceLevel.DEEP)
                .build();

        assertEquals(77, captureBody(request).getJSONObject("generationConfig")
                .getInt("maxOutputTokens"));
    }

    @Test
    public void timeoutsGrowWithThePerformanceLevel() {
        assertEquals(30_000, captureReadTimeout(levelRequest(
                "gemini-2.0-flash", AiPerformanceLevel.FAST)));
        assertEquals(45_000, captureReadTimeout(levelRequest(
                "gemini-2.0-flash", AiPerformanceLevel.BALANCED)));
        assertEquals(90_000, captureReadTimeout(levelRequest(
                "gemini-2.0-flash", AiPerformanceLevel.DEEP)));
    }

    @Test
    public void invalidModelIdIsRejectedBeforeTheNetwork() {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId("gemini/../../secret")
                .build();
        Observer observer = new Observer();

        provider.execute(request, observer, token);

        assertEquals(0, transport.opens);
        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.INVALID_REQUEST, observer.failure.getCode());
    }

    @Test
    public void resourceStyleModelNamesCollapseIntoOnePathSegment() {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId("models/models/gemini-2.5-flash:generateContent?key=ignored")
                .build();
        transport.enqueue(Response.sse(sse(candidate("ok", "STOP"))));

        provider.execute(request, new Observer(), token);

        HttpRequest sent = transport.lastRequest();
        assertEquals(ENDPOINT_PREFIX + "gemini-2.5-flash:streamGenerateContent?alt=sse",
                sent.getUrl());
        assertFalse(sent.getUrl().contains("models/models"));
        assertFalse(sent.getUrl().contains("generateContent?"));
        assertFalse(sent.getUrl().contains("key=ignored"));
    }

    @Test
    public void toolMessagesAreRejectedBeforeTheNetwork() {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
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
    public void skipsThoughtPartsAndReportsTheVisibleText() {
        Response response = Response.sse(sse(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"plan\",\"thought\":true},"
                        + "{\"text\":\"Answer\"}]}}]}",
                candidate(" more", "STOP")));

        Observer observer = execute(request("hello"), response);

        assertEquals(java.util.Arrays.asList("Answer", " more"), observer.deltas);
        assertEquals("Answer more", observer.completedText);
    }

    @Test
    public void maxTokensFinishReasonIsReported() {
        Observer observer = execute(request("hello"),
                Response.sse(sse(candidate("cut", "MAX_TOKENS"))));

        assertEquals(AiFinishReason.LENGTH, observer.finishReason);
        assertEquals("cut", observer.completedText);
    }

    @Test
    public void blockedPromptFailsExplicitly() {
        Response response = Response.sse(sse(
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}"));
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("blocked the prompt"));
        assertTrue(observer.failure.getMessage().contains("SAFETY"));
    }

    @Test
    public void streamErrorEventIsRedacted() {
        Response response = Response.sse(sse(
                "{\"error\":{\"message\":\"bad key sk-abcdef123456\"}}"));
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("sk-[redacted]"));
        assertFalse(observer.failure.getMessage().contains("sk-abcdef123456"));
    }

    @Test
    public void truncatedStreamFailsInsteadOfReportingSuccess() {
        Observer observer = execute(request("hello"),
                Response.sse(sse(candidate("partial", null))));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("before it was complete"));
    }

    @Test
    public void unsupportedFinishReasonFailsExplicitly() {
        Observer observer = execute(request("hello"),
                Response.sse(sse(candidate("x", "RECITATION"))));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("RECITATION"));
    }

    @Test
    public void nonStreamedJsonArrayIsAccepted() {
        Response response = Response.json(200,
                "[{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hi\"}]}}]},"
                        + "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\" there\"}]},"
                        + "\"finishReason\":\"STOP\"}]}]");
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        assertEquals("Hi there", observer.completedText);
        assertEquals(AiFinishReason.STOP, observer.finishReason);
        assertTrue(observer.deltas.isEmpty());
    }

    @Test
    public void nonStreamedBodyWithoutAFinishReasonFails() {
        Response response = Response.json(200,
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hi\"}]}}]}");
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("before it was complete"));
    }

    // ------------------------------------------------------------- HTTP failures

    @Test
    public void httpFailuresMapToHonestActionableErrors() {
        assertFailure(401, "{}", AiErrorCode.CONFIG_INVALID, "rejected the API key");
        assertFailure(403, "{}", AiErrorCode.CONFIG_INVALID, "rejected the API key");
        assertFailure(404, "{}", AiErrorCode.CONFIG_INVALID,
                "did not identify a missing model");
        assertFailure(429, "{}", AiErrorCode.EXECUTION_FAILED, "rate limit");
        assertFailure(503, "{}", AiErrorCode.EXECUTION_FAILED, "unavailable");
        assertFailure(400, "{\"error\":{\"message\":\"bad field\"}}",
                AiErrorCode.INVALID_REQUEST, "bad field");
    }

    @Test
    public void serviceUnavailableIsTransientAndQuotesRetryAfter() {
        List<String> lines = new ArrayList<>();
        AiDiagnostics.setSink(lines::add);
        Observer observer;
        try {
            observer = execute(request("hello"), Response.json(503,
                    "{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\","
                            + "\"message\":\"The model is overloaded.\"}}")
                    .retryAfter("30"));
        } finally {
            AiDiagnostics.setSink(null);
        }

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("temporarily unavailable"));
        assertTrue(message, message.contains("not an API key or model problem"));
        assertTrue(message, message.contains("retry after 30 seconds"));
        assertFalse(message, message.contains("rejected the API key"));

        String http = firstLineStartingWith(lines, "ai-http ");
        assertNotNull(http);
        assertTrue(http, http.contains("classification=service_unavailable"));
        assertTrue(http, http.contains("api_status=UNAVAILABLE"));
        String response = firstLineStartingWith(lines, "ai-response ");
        assertNotNull(response);
        assertTrue(response, response.contains("http=503"));
        assertTrue(response, response.contains("retry_after=30"));
        for (String line : lines) {
            assertFalse("the server message is not logged",
                    line.contains("The model is overloaded"));
            assertFalse("the key is not logged", line.contains(RemoteTestFakes.API_KEY));
        }
    }

    @Test
    public void quotaExhaustionIsNotCalledARateLimit() {
        Observer quota = execute(request("hello"), Response.json(429,
                "{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\","
                        + "\"message\":\"You exceeded your current quota.\","
                        + "\"details\":[{\"@type\":\"type.googleapis.com/"
                        + "google.rpc.QuotaFailure\",\"violations\":[{\"quotaMetric\":"
                        + "\"generate_content_free_tier_requests\"}]}]}}").retryAfter("42"));

        assertEquals(1, quota.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, quota.failure.getCode());
        assertTrue(quota.failure.getMessage(), quota.failure.getMessage()
                .contains("quota exceeded"));
        assertTrue(quota.failure.getMessage().contains("retry after 42 seconds"));
        assertFalse(quota.failure.getMessage().contains("rate limit reached"));

        Observer rate = execute(request("hello"), Response.json(429,
                "{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\","
                        + "\"message\":\"slow down\"}}"));
        assertTrue(rate.failure.getMessage(), rate.failure.getMessage()
                .contains("rate limit reached"));
    }

    @Test
    public void invalidKeyReportedAsHttp400BecomesAnActionableConfigurationError() {
        // Google reports a rejected API key as HTTP 400 / API_KEY_INVALID, not 401.
        Observer observer = execute(request("hello"), Response.json(400,
                "{\"error\":{\"code\":400,"
                        + "\"message\":\"API key not valid. Please pass a valid API key.\","
                        + "\"status\":\"INVALID_ARGUMENT\","
                        + "\"details\":[{\"reason\":\"API_KEY_INVALID\"}]}}"));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("rejected the API key"));
        assertTrue(observer.failure.getMessage().contains("Settings"));
    }

    @Test
    public void httpErrorNeverLeaksTheSubmittedKey() {
        Response response = Response.json(401,
                "{\"error\":{\"message\":\"API key not valid: "
                        + RemoteTestFakes.API_KEY + "\"}}");
        Observer observer = execute(request("hello"), response);

        String rendered = observer.failure.getMessage()
                + " " + observer.failure.getDetail() + " " + observer.failure;
        assertFalse(rendered.contains(RemoteTestFakes.API_KEY));
    }

    @Test
    public void modelSpecific404NamesTheSavedModelAndSuggestsRefreshing() {
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId("gemini-2.0-flash")
                .build();
        Observer observer = execute(request, Response.json(404,
                "{\"error\":{\"code\":404,\"message\":\"models/gemini-2.0-flash is not found"
                        + " for API version v1beta, or is not supported for generateContent."
                        + " Call ListModels to see the list of available models.\"}}"));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage(), observer.failure.getMessage()
                .contains("could not find the selected model \"gemini-2.0-flash\""));
        assertTrue(observer.failure.getMessage().contains("Refresh models"));
    }

    @Test
    public void a404WithoutModelEvidenceDoesNotBlameTheEndpoint() {
        Observer observer = execute(request("hello"), Response.json(404, "{}"));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage(), observer.failure.getMessage()
                .contains("did not identify a missing model"));
        assertFalse("no endpoint verdict without evidence",
                observer.failure.getMessage().contains("could not find the API endpoint"));
        assertFalse(observer.failure.getMessage().contains("selected model"));
    }

    @Test
    public void a404ThatNamesTheUrlIsAnEndpointProblem() {
        Observer observer = execute(request("hello"), Response.json(404,
                "{\"error\":{\"code\":404,\"message\":\"The requested URL"
                        + " /v1beta/models/gemini-2.5-flash:streamGenerateContent was not found"
                        + " on this server.\",\"status\":\"NOT_FOUND\"}}"));

        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        assertTrue(observer.failure.getMessage(), observer.failure.getMessage()
                .contains("could not find the API endpoint"));
    }

    @Test
    public void retiredModel404ExplainsThatTheModelIsNoLongerAvailable() {
        Observer observer = execute(request("hello"), Response.json(404,
                "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"message\":\"This model"
                        + " models/gemini-2.5-flash is no longer available to new users."
                        + " Please update your code to use models/gemini-3.8-flash.\"}}"));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.CONFIG_INVALID, observer.failure.getCode());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains(
                "can no longer use the selected model \"gemini-flash-latest\""));
        assertTrue(message, message.contains("no longer available"));
        assertTrue(message, message.contains("choose a newer model"));
        assertFalse("the endpoint is not blamed without proof",
                message.contains("could not find the API endpoint"));
    }

    @Test
    public void outgoingRequestIsLoggedWithHostPathAndModelOnly() {
        java.util.List<String> lines = new java.util.ArrayList<>();
        com.nexbytex.nxcode.ai.AiDiagnostics.setSink(lines::add);
        try {
            execute(request("hello"), Response.sse(sse(candidate("ok", "STOP"))));
        } finally {
            com.nexbytex.nxcode.ai.AiDiagnostics.setSink(null);
        }

        String request = null;
        String response = null;
        String stream = null;
        for (String line : lines) {
            if (line.startsWith("ai-request ")) {
                request = line;
            } else if (line.startsWith("ai-response ")) {
                response = line;
            } else if (line.startsWith("ai-stream ")) {
                stream = line;
            }
        }
        assertNotNull(request);
        String line = request;
        assertTrue(line, line.startsWith("ai-request provider=gemini method=POST"));
        assertTrue(line, line.contains("model=gemini-flash-latest"));
        assertTrue(line, line.contains("host=generativelanguage.googleapis.com"));
        assertTrue(line, line.contains(
                "path=/v1beta/models/gemini-flash-latest:streamGenerateContent"));
        assertFalse("no query string is logged", line.contains("?"));
        assertFalse("no credential is logged", line.contains(RemoteTestFakes.API_KEY));

        assertNotNull(response);
        assertTrue(response, response.startsWith("ai-response provider=gemini http=200"));
        assertTrue(response, response.contains("headers_ms="));
        assertNotNull(stream);
        assertTrue(stream, stream.startsWith("ai-stream provider=gemini stage=complete http=200"));
        assertTrue(stream, stream.contains("events=1"));
        assertTrue(stream, stream.contains("chars=2"));
        for (String diagnostic : lines) {
            assertFalse("no prompt text is logged", diagnostic.contains("hello"));
            assertFalse("no credential is logged",
                    diagnostic.contains(RemoteTestFakes.API_KEY));
        }
    }

    @Test
    public void structured404LogsOnlyClassificationAndEnumFields() {
        java.util.List<String> lines = new java.util.ArrayList<>();
        com.nexbytex.nxcode.ai.AiDiagnostics.setSink(lines::add);
        try {
            execute(request("hello"), Response.json(404,
                    "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"message\":\"models/"
                            + "gemini-2.5-flash is not found for API version v1beta, or is not"
                            + " supported for streamGenerateContent. Call ListModels.\","
                            + "\"details\":[{\"reason\":\"MODEL_NOT_FOUND\"}]}}"));
        } finally {
            com.nexbytex.nxcode.ai.AiDiagnostics.setSink(null);
        }

        String http = null;
        for (String line : lines) {
            if (line.startsWith("ai-http ")) {
                http = line;
            }
        }
        assertNotNull(http);
        assertEquals("ai-http provider=gemini stage=http http=404"
                        + " classification=model_not_found api_status=NOT_FOUND"
                        + " api_reason=MODEL_NOT_FOUND",
                http);
        for (String line : lines) {
            assertFalse("no body text is logged", line.contains("ListModels"));
            assertFalse("no credential is logged", line.contains(RemoteTestFakes.API_KEY));
        }
    }

    // ---------------------------------------------------------- model discovery

    @Test
    public void refreshReplacesTheCuratedListWithTheLiveCatalog() {
        transport.enqueue(Response.json(200, "{\"models\":["
                + "{\"name\":\"models/gemini-2.5-flash\","
                + "\"displayName\":\"Gemini 2.5 Flash\","
                + "\"supportedGenerationMethods\":[\"generateContent\","
                + "\"streamGenerateContent\"]},"
                + "{\"name\":\"models/text-embedding-004\","
                + "\"displayName\":\"Embedding\","
                + "\"supportedGenerationMethods\":[\"embedContent\"]}]}"));

        GeminiProvider.ModelRefreshResult result = provider.refreshModels();

        assertTrue(result.isSuccess());
        assertTrue(provider.hasLiveModelList());
        assertEquals(1, provider.getModels().size());
        assertEquals("gemini-2.5-flash", provider.getModels().get(0).getId());
        assertEquals("Gemini 2.5 Flash", provider.getModels().get(0).getDisplayName());
        assertEquals("gemini-2.5-flash", provider.getDefaultModelId());

        HttpRequest listRequest = transport.lastRequest();
        assertEquals("GET", listRequest.getMethod());
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",
                listRequest.getUrl());
        assertEquals(RemoteTestFakes.API_KEY,
                listRequest.getHeaders().get("x-goog-api-key"));
        assertFalse(listRequest.getUrl().contains(RemoteTestFakes.API_KEY));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void failedRefreshKeepsThePreviousList() {
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/gemini-2.5-pro\","
                + "\"supportedGenerationMethods\":[\"streamGenerateContent\"]}]}"));
        assertTrue(provider.refreshModels().isSuccess());
        assertEquals(1, provider.getModels().size());

        transport.enqueue(Response.json(500, "{}"));
        GeminiProvider.ModelRefreshResult failed = provider.refreshModels();

        assertFalse(failed.isSuccess());
        assertNotNull(failed.getError());
        assertEquals(AiErrorCode.EXECUTION_FAILED, failed.getError().getCode());
        assertEquals("the last good list survives", 1, provider.getModels().size());
        assertEquals("gemini-2.5-pro", provider.getModels().get(0).getId());
    }

    @Test
    public void successfulRefreshWithNoCompatibleModelsIsNotAFailure() {
        transport.enqueue(Response.json(200, "{\"models\":[{\"name\":\"models/embedding-001\","
                + "\"supportedGenerationMethods\":[\"embedContent\"]}]}"));

        GeminiProvider.ModelRefreshResult result = provider.refreshModels();

        assertTrue(result.isSuccess());
        assertTrue(result.getModels().isEmpty());
        assertTrue(provider.getModels().isEmpty());
        assertEquals("gemini-flash-latest", provider.getDefaultModelId());
    }

    @Test
    public void refreshWithoutACredentialFailsBeforeTheNetwork() {
        credentials.clear(GeminiProvider.PROVIDER_ID);

        GeminiProvider.ModelRefreshResult result = provider.refreshModels();

        assertFalse(result.isSuccess());
        assertEquals(0, transport.opens);
        assertEquals(AiErrorCode.CONFIG_INVALID, result.getError().getCode());
    }

    // -------------------------------------------------- transport/cancellation

    @Test
    public void transportFailureIsReportedWithoutSecrets() {
        Response response = Response.sse("").failOnRead(0,
                new IOException("reset; x-goog-api-key: " + RemoteTestFakes.API_KEY));
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("Could not reach Gemini"));
        assertNotNull(observer.failure.getDetail());
        assertTrue(observer.failure.getDetail().contains("IOException"));
        assertFalse(observer.failure.getDetail().contains(RemoteTestFakes.API_KEY));
        assertTrue(transport.lastCall.isClosed());
    }

    @Test
    public void headerWaitTimeoutIsNotReportedAsAStreamingStall() {
        OpenFailureTransport failing = new OpenFailureTransport().failWith(
                new HttpTransportException(HttpTransportException.Stage.HEADERS,
                        new SocketTimeoutException("Read timed out")));
        GeminiProvider guarded = new GeminiProvider(credentials, failing, network);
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
        assertTrue(message, message.contains("may still be running"));
        assertFalse(message, message.contains("while generating the answer"));
        assertFalse(message, message.contains("rejected the API key"));

        String failure = firstLineStartingWith(lines, "ai-failure ");
        assertNotNull(failure);
        assertTrue(failure, failure.contains("stage=headers"));
        assertTrue(failure, failure.contains("exception=SocketTimeoutException"));
    }

    @Test
    public void connectTimeoutNamesTheConnectionPhase() {
        OpenFailureTransport failing = new OpenFailureTransport().failWith(
                new HttpTransportException(HttpTransportException.Stage.CONNECT,
                        new SocketTimeoutException("connect timed out")));
        GeminiProvider guarded = new GeminiProvider(credentials, failing, network);
        Observer observer = new Observer();

        guarded.execute(request("hello"), observer, token);

        assertEquals(1, observer.terminals());
        assertTrue(observer.failure.getMessage(), observer.failure.getMessage()
                .contains("Could not connect to Gemini within 15 seconds"));
        assertFalse(observer.failure.getMessage().contains("streaming"));
    }

    @Test
    public void streamStallPreservesPartialTextAndSaysWhy() {
        Response response = Response.sse(sse(
                candidate("partial answer", null),
                candidate(" never arrived", "STOP")))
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
        assertNull(observer.completedText);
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
    public void errorBodyReadTimeoutStillReportsTheHttpStatus() {
        Response response = Response.json(503, "{}")
                .failOnRead(0, new SocketTimeoutException("Read timed out"));
        Observer observer = execute(request("hello"), response);

        assertEquals(1, observer.terminals());
        String message = observer.failure.getMessage();
        assertTrue(message, message.contains("HTTP 503"));
        assertTrue(message, message.contains("temporarily unavailable"));
        assertFalse(message, message.contains("Could not reach"));
    }

    @Test
    public void malformedSsePayloadFailsWithoutEchoingIt() {
        Observer observer = execute(request("hello"),
                Response.sse("data: {not json sk-abcdef123456}\n\n"));

        assertEquals(1, observer.terminals());
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("unreadable stream"));
        assertFalse(observer.failure.getMessage().contains("sk-abcdef123456"));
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
                candidate("one", null),
                candidate("two", "STOP"))).cancelOnRead(2);
        transport.enqueue(response);
        Observer observer = new Observer();

        provider.execute(request("hello"), observer, token);

        assertTrue(token.isCancelled());
        assertEquals(java.util.Collections.singletonList("one"), observer.deltas);
        assertEquals(0, observer.terminals());
    }

    // ------------------------------------------------------------------ helpers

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
        transport.enqueue(Response.sse(sse(candidate("ok", "STOP"))));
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
        transport.enqueue(Response.sse(sse(candidate("ok", "STOP"))));
        provider.execute(request, new Observer(), token);
        return transport.lastRequest().getReadTimeoutMs();
    }

    private static int thinkingBudget(JSONObject body) throws JSONException {
        return body.getJSONObject("generationConfig")
                .getJSONObject("thinkingConfig")
                .getInt("thinkingBudget");
    }

    private static AiRequest request(String content) {
        return AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser(content)
                .build();
    }

    private static AiRequest levelRequest(String model, AiPerformanceLevel level) {
        return AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("hello")
                .modelId(model)
                .performanceLevel(level)
                .build();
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

    @Nullable
    private static String firstLineStartingWith(@NonNull List<String> lines,
                                                @NonNull String prefix) {
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                return line;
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
    private static String candidate(String text, @Nullable String finishReason) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + text + "\"}]}"
                + (finishReason == null ? "" : ",\"finishReason\":\"" + finishReason + "\"")
                + "}]}";
    }
}
