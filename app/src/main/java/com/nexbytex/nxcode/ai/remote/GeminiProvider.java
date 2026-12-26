package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiModel;
import com.nexbytex.nxcode.ai.AiModelCapabilities;
import com.nexbytex.nxcode.ai.AiNetworkStatus;
import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiProviderObserver;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiSecret;
import com.nexbytex.nxcode.ai.context.AiContextRenderer;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.http.HttpCall;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.http.HttpTransport;
import com.nexbytex.nxcode.ai.http.HttpTransportException;
import com.nexbytex.nxcode.ai.http.SseReader;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Google Gemini provider over the HTTPS Generative Language API, streamed with
 * server-sent events.
 *
 * <p>Performance mapping (documented parameters only):</p>
 * <ul>
 *   <li>{@code generationConfig.maxOutputTokens} comes from the request's
 *       explicit budget or the level default (512 / 1536 / 4096).</li>
 *   <li>Thinking-capable models ({@code gemini-2.5*}, {@code gemini-3*}) get a
 *       {@code thinkingConfig.thinkingBudget}: Fast disables thinking on Flash
 *       and uses the minimum allowed budget (128) on Pro, Balanced omits the
 *       field so the model's own default applies, Deep uses 8192.</li>
 *   <li>Read timeouts grow with the level (30s / 45s / 90s).</li>
 * </ul>
 *
 * <p>The API key is sent as the {@code x-goog-api-key} header — never in the
 * URL — so it cannot leak through request logging or error text.</p>
 */
public final class GeminiProvider extends AbstractRemoteAiProvider {

    public static final String PROVIDER_ID = "gemini";
    private static final String ENDPOINT_PREFIX =
            "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final String DEFAULT_MODEL_ID = "gemini-flash-latest";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int MAX_COMPLETION_BODY_CHARS = 8_000_000;

    private static final AiProviderCapabilities CAPABILITIES =
            AiProviderCapabilities.builder()
                    .streaming(true)
                    .systemMessages(true)
                    .modelSelection(true)
                    .performanceLevels(true)
                    .reasoningControl(true)
                    .visionInput(false)
                    .documentInput(false)
                    .toolCalling(false)
                    .build();

    /**
     * Curated fallback used until a successful Models API refresh. The pinned
     * dated ids are gone: Google retired them for new users while the Models
     * API still lists them, and the streaming endpoint answers 404. The
     * {@code -latest} alias and the successor id below are what Google answers
     * with, and only models that the live catalog reports are durable.
     */
    private static final List<AiModel> FALLBACK_MODELS = Collections.unmodifiableList(Arrays.asList(
            model("gemini-flash-latest", "Gemini Flash Latest", true, false),
            model("gemini-3.8-flash", "Gemini 3.8 Flash", true, true)));

    private final GeminiModelCatalog catalog;
    private volatile List<AiModel> liveModels = Collections.emptyList();
    private volatile boolean liveCatalog;

    public GeminiProvider(@NonNull AiCredentialStore credentialStore,
                          @NonNull HttpTransport transport,
                          @NonNull AiNetworkStatus networkStatus) {
        super(credentialStore, transport, networkStatus);
        this.catalog = new GeminiModelCatalog(transport);
    }

    @NonNull
    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return "Google Gemini";
    }

    @NonNull
    @Override
    public AiProviderCapabilities getCapabilities() {
        return CAPABILITIES;
    }

    @NonNull
    @Override
    public List<AiModel> getModels() {
        return liveCatalog ? liveModels : FALLBACK_MODELS;
    }

    @NonNull
    @Override
    public String getDefaultModelId() {
        List<AiModel> models = getModels();
        if (models.isEmpty()) {
            return DEFAULT_MODEL_ID;
        }
        for (AiModel model : models) {
            if (DEFAULT_MODEL_ID.equals(model.getId())) {
                return DEFAULT_MODEL_ID;
            }
        }
        // The curated default was retired from this key's catalog; use the
        // first model Google still offers rather than sending a known-dead id.
        return models.get(0).getId();
    }

    @Override
    public boolean supportsModelRefresh() {
        return true;
    }

    /** True after a successful Models API refresh. */
    public boolean hasLiveModelList() {
        return liveCatalog;
    }

    /**
     * Refreshes the model list from the Models API. Blocking — call from a
     * worker thread. A failed refresh leaves the previous list untouched; a
     * successful refresh can still return zero compatible models, which is
     * reported separately from a failure.
     */
    @NonNull
    public ModelRefreshResult refreshModels() {
        AiSecret secret = credential();
        if (secret == null) {
            return ModelRefreshResult.failure(missingCredentialError());
        }
        GeminiModelCatalog.Snapshot snapshot =
                catalog.fetch(secret, new AiCancellationToken());
        if (!snapshot.isSuccess()) {
            AiError error = snapshot.getError();
            return ModelRefreshResult.failure(error == null
                    ? AiError.of(AiErrorCode.EXECUTION_FAILED,
                    "Gemini model discovery failed.")
                    : error);
        }
        liveModels = snapshot.getModels();
        liveCatalog = true;
        return ModelRefreshResult.success(snapshot.getModels());
    }

    /** Outcome of one user-triggered model refresh. */
    public static final class ModelRefreshResult {

        private final boolean success;
        private final List<AiModel> models;
        @Nullable
        private final AiError error;

        private ModelRefreshResult(boolean success,
                                   @NonNull List<AiModel> models,
                                   @Nullable AiError error) {
            this.success = success;
            this.models = Collections.unmodifiableList(new java.util.ArrayList<>(models));
            this.error = error;
        }

        @NonNull
        static ModelRefreshResult success(@NonNull List<AiModel> models) {
            return new ModelRefreshResult(true, models, null);
        }

        @NonNull
        static ModelRefreshResult failure(@NonNull AiError error) {
            return new ModelRefreshResult(false, Collections.emptyList(), error);
        }

        public boolean isSuccess() {
            return success;
        }

        /** Discovered models that support streaming generation; empty when none. */
        @NonNull
        public List<AiModel> getModels() {
            return models;
        }

        @Nullable
        public AiError getError() {
            return error;
        }
    }

    @Override
    public void execute(@NonNull AiRequest request,
                        @NonNull AiProviderObserver observer,
                        @NonNull AiCancellationToken cancellation) {
        AiSecret secret = credential();
        if (secret == null) {
            observer.onFailed(missingCredentialError());
            return;
        }
        if (cancellation.isCancelled()) {
            return;
        }

        HttpRequest httpRequest;
        String modelId;
        try {
            modelId = safeModelId(request.getModelId());
            httpRequest = buildHttpRequest(request, secret, modelId);
        } catch (JSONException | IllegalArgumentException encoding) {
            AiDiagnostics.failure(getId(), "request", 0,
                    AiErrorCode.INVALID_REQUEST, encoding);
            observer.onFailed(AiError.of(AiErrorCode.INVALID_REQUEST,
                    "The request could not be prepared for Gemini."
                            + (encoding instanceof IllegalArgumentException
                            && encoding.getMessage() != null
                            ? " " + encoding.getMessage() : "")));
            return;
        }

        AiDiagnostics.request(getId(), httpRequest.getMethod(), modelId,
                RemoteAiSupport.safeHost(httpRequest.getUrl()),
                RemoteAiSupport.safePath(httpRequest.getUrl()));

        HttpCall call = null;
        StreamState state = new StreamState();
        long startNanos = System.nanoTime();
        int httpStatus = 0;
        try {
            call = transport().open(httpRequest);
            httpStatus = call.getStatusCode();
            String retryAfter = call.getHeaderField("Retry-After");
            AiDiagnostics.response(getId(), httpStatus, elapsedMs(startNanos), retryAfter);
            if (httpStatus < 200 || httpStatus >= 300) {
                String body;
                try {
                    body = SseReader.readBody(call, RemoteAiSupport.MAX_ERROR_BODY_CHARS);
                } catch (IOException readFailure) {
                    // The status is already known; report it instead of turning
                    // a server error into a generic connection failure.
                    AiDiagnostics.failure(getId(), "error-body", httpStatus,
                            AiErrorCode.EXECUTION_FAILED, readFailure,
                            elapsedMs(startNanos), -1, 0, 0);
                    observer.onFailed(RemoteAiSupport.streamHttpFailure(getId(), "Gemini",
                            httpStatus, null, false, modelId, retryAfter));
                    return;
                }
                observer.onFailed(RemoteAiSupport.streamHttpFailure(getId(), "Gemini",
                        httpStatus, body,
                        RemoteAiSupport.indicatesCredentialRejection(body), modelId,
                        retryAfter));
                return;
            }

            if (!RemoteAiSupport.isEventStream(call.getHeaderField("Content-Type"))) {
                String body = SseReader.readBody(call, MAX_COMPLETION_BODY_CHARS);
                StreamState completion = parseCompletion(body);
                if (completion == null) {
                    AiDiagnostics.stream(getId(), "json", httpStatus, elapsedMs(startNanos),
                            -1, -1, 0, 0);
                    observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned an unreadable response."));
                    return;
                }
                AiDiagnostics.stream(getId(), "json", httpStatus, elapsedMs(startNanos),
                        -1, -1, 0, completion.text.length());
                if (completion.error != null) {
                    observer.onFailed(completion.error);
                    return;
                }
                if (!completion.finishReasonSeen) {
                    observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "The Gemini response ended before it was complete."));
                    return;
                }
                observer.onCompleted(completion.text.toString(), completion.finishReason);
                return;
            }

            SseReader.read(call, cancellation, (eventName, data) -> {
                long at = elapsedMs(startNanos);
                state.events++;
                if (state.firstEventMs < 0) {
                    state.firstEventMs = at;
                }
                int before = state.text.length();
                try {
                    applyResponse(new JSONObject(data.trim()), observer, state);
                } catch (JSONException malformed) {
                    state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                            "Gemini returned an unreadable stream.");
                }
                if (state.firstTextMs < 0 && state.text.length() > before) {
                    state.firstTextMs = at;
                }
                return state.error == null;
            });
            if (cancellation.isCancelled()) {
                logStream(state, httpStatus, startNanos, "cancelled");
                return;
            }
            if (state.error != null) {
                logStream(state, httpStatus, startNanos, "error");
                observer.onFailed(state.error);
                return;
            }
            if (!state.finishReasonSeen) {
                logStream(state, httpStatus, startNanos, "truncated");
                observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "The Gemini response ended before it was complete."));
                return;
            }
            logStream(state, httpStatus, startNanos, "complete");
            observer.onCompleted(state.text.toString(), state.finishReason);
        } catch (IOException failure) {
            if (!cancellation.isCancelled()) {
                if (failure instanceof HttpTransportException) {
                    HttpTransportException transportFailure = (HttpTransportException) failure;
                    observer.onFailed(RemoteAiSupport.transportFailure(getId(), "Gemini",
                            transportFailure.getStage(), transportFailure.getCauseException(),
                            CONNECT_TIMEOUT_MS, readTimeoutMs(request.getPerformanceLevel())));
                } else if (httpStatus > 0) {
                    observer.onFailed(RemoteAiSupport.streamFailure(getId(), "Gemini",
                            httpStatus, failure, readTimeoutMs(request.getPerformanceLevel()),
                            elapsedMs(startNanos), state.firstEventMs, state.events,
                            state.text.length()));
                } else {
                    observer.onFailed(RemoteAiSupport.networkFailure(getId(), "Gemini", failure));
                }
            }
        } finally {
            if (call != null) {
                call.close();
            }
        }
    }

    private void logStream(@NonNull StreamState state,
                           int httpStatus,
                           long startNanos,
                           @NonNull String stage) {
        AiDiagnostics.stream(getId(), stage, httpStatus, elapsedMs(startNanos),
                state.firstEventMs, state.firstTextMs, state.events, state.text.length());
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @NonNull
    private static HttpRequest buildHttpRequest(@NonNull AiRequest request,
                                                @NonNull AiSecret secret,
                                                @NonNull String model) throws JSONException {
        AiPerformanceLevel level = request.getPerformanceLevel();

        JSONArray contents = new JSONArray();
        StringBuilder system = new StringBuilder();
        for (AiMessage message : AiContextRenderer.prependToMessages(
                request.getContext(), request.getMessages())) {
            if (message.getRole() == AiRole.SYSTEM) {
                if (system.length() > 0) {
                    system.append("\n\n");
                }
                system.append(message.getContent());
                continue;
            }
            if (message.getRole() == AiRole.TOOL) {
                throw new IllegalArgumentException(
                        "Gemini tool messages need native tool support");
            }
            JSONObject content = new JSONObject();
            content.put("role", message.getRole() == AiRole.ASSISTANT ? "model" : "user");
            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("text", message.getContent()));
            content.put("parts", parts);
            contents.put(content);
        }
        if (contents.length() == 0) {
            throw new IllegalArgumentException("Gemini requires a user message");
        }

        JSONObject payload = new JSONObject();
        payload.put("contents", contents);
        if (system.length() > 0) {
            JSONObject instruction = new JSONObject();
            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("text", system.toString()));
            instruction.put("parts", parts);
            payload.put("systemInstruction", instruction);
        }

        JSONObject generation = new JSONObject();
        generation.put("maxOutputTokens", maxOutputTokens(request));
        if (request.getTemperature() != null) {
            generation.put("temperature", request.getTemperature());
        }
        Integer thinkingBudget = thinkingBudget(model, level);
        if (thinkingBudget != null) {
            generation.put("thinkingConfig",
                    new JSONObject().put("thinkingBudget", thinkingBudget));
        }
        payload.put("generationConfig", generation);

        return HttpRequest.builder(ENDPOINT_PREFIX + model + ":streamGenerateContent?alt=sse")
                .method("POST")
                .header("x-goog-api-key", secret.expose())
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .connectTimeoutMs(CONNECT_TIMEOUT_MS)
                .readTimeoutMs(readTimeoutMs(level))
                .body(payload.toString())
                .build();
    }

    private static void applyResponse(@NonNull JSONObject json,
                                      @Nullable AiProviderObserver observer,
                                      @NonNull StreamState state) {
        JSONObject error = json.optJSONObject("error");
        if (error != null) {
            String message = error.optString("message", "");
            state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                    message.isEmpty() ? "Gemini reported an error."
                            : "Gemini reported: " + message);
            return;
        }
        JSONObject feedback = json.optJSONObject("promptFeedback");
        if (feedback != null) {
            String blockReason = feedback.optString("blockReason", "");
            if (!blockReason.isEmpty()) {
                state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "Gemini blocked the prompt (" + blockReason + ").");
                return;
            }
        }
        JSONArray candidates = json.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            return;
        }
        JSONObject candidate = candidates.optJSONObject(0);
        if (candidate == null) {
            return;
        }
        String rawFinish = candidate.optString("finishReason", "");
        if (!rawFinish.isEmpty() && !"FINISH_REASON_UNSPECIFIED".equals(rawFinish)) {
            AiFinishReason finish = finishReason(rawFinish);
            if (finish == null) {
                state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "Gemini stopped the response: " + rawFinish);
                return;
            }
            state.finishReason = finish;
            state.finishReasonSeen = true;
        }
        JSONObject content = candidate.optJSONObject("content");
        if (content == null) {
            return;
        }
        JSONArray parts = content.optJSONArray("parts");
        if (parts == null) {
            return;
        }
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part == null || part.optBoolean("thought", false)) {
                continue;
            }
            String text = part.optString("text", "");
            if (text.isEmpty()) {
                continue;
            }
            state.text.append(text);
            if (observer != null) {
                observer.onTextDelta(text);
            }
        }
    }

    @Nullable
    private static StreamState parseCompletion(@NonNull String body) {
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        StreamState state = new StreamState();
        try {
            if (trimmed.charAt(0) == '[') {
                JSONArray array = new JSONArray(trimmed);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject json = array.optJSONObject(i);
                    if (json == null) {
                        continue;
                    }
                    applyResponse(json, null, state);
                    if (state.error != null) {
                        return state;
                    }
                }
            } else {
                applyResponse(new JSONObject(trimmed), null, state);
            }
            return state;
        } catch (JSONException malformed) {
            return null;
        }
    }

    /**
     * Accepts a bare model id or a resource name such as
     * {@code models/gemini-2.5-flash}, and removes an accidentally pasted
     * operation/query suffix. The result is used in the single
     * {@code /models/{id}:streamGenerateContent} path segment.
     */
    @NonNull
    static String safeModelId(@Nullable String modelId) {
        String value = modelId == null ? DEFAULT_MODEL_ID : modelId.trim();
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        int operation = value.indexOf(':');
        if (operation >= 0) {
            value = value.substring(0, operation);
        }
        while (value.startsWith("models/")) {
            value = value.substring("models/".length());
        }
        value = value.trim();
        if (value.isEmpty() || value.length() > 128) {
            throw new IllegalArgumentException("invalid Gemini model id");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!allowed) {
                throw new IllegalArgumentException("invalid Gemini model id");
            }
        }
        return value;
    }

    private static int maxOutputTokens(@NonNull AiRequest request) {
        Integer explicit = request.getMaxTokens();
        return explicit != null
                ? explicit
                : request.getPerformanceLevel().getDefaultMaxOutputTokens();
    }

    static boolean supportsThinking(@NonNull String modelId) {
        return modelId.startsWith("gemini-2.5") || modelId.startsWith("gemini-3");
    }

    /** {@code null} means "omit thinkingConfig and keep the model default". */
    @Nullable
    static Integer thinkingBudget(@NonNull String modelId, @NonNull AiPerformanceLevel level) {
        if (!supportsThinking(modelId)) {
            return null;
        }
        boolean pro = modelId.contains("-pro");
        switch (level) {
            case FAST:
                // Flash accepts 0 (off); Pro documents a 128-token minimum.
                return pro ? 128 : 0;
            case DEEP:
                return 8192;
            case BALANCED:
            default:
                return null;
        }
    }

    static int readTimeoutMs(@NonNull AiPerformanceLevel level) {
        switch (level) {
            case FAST:
                return 30_000;
            case DEEP:
                return 90_000;
            case BALANCED:
            default:
                return 45_000;
        }
    }

    @Nullable
    private static AiFinishReason finishReason(@NonNull String raw) {
        if ("STOP".equals(raw)) {
            return AiFinishReason.STOP;
        }
        if ("MAX_TOKENS".equals(raw)) {
            return AiFinishReason.LENGTH;
        }
        return null;
    }

    @NonNull
    private static AiModel model(@NonNull String id,
                                 @NonNull String displayName,
                                 boolean vision,
                                 boolean reasoning) {
        return new AiModel(id, displayName, AiModelCapabilities.builder()
                .vision(vision)
                .reasoning(reasoning)
                .build());
    }

    private static final class StreamState {
        final StringBuilder text = new StringBuilder();
        AiFinishReason finishReason = AiFinishReason.STOP;
        boolean finishReasonSeen;
        @Nullable
        AiError error;
        int events;
        long firstEventMs = -1;
        long firstTextMs = -1;
    }
}
