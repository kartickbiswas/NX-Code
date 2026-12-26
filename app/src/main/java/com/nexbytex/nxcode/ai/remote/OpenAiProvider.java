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
 * OpenAI Chat Completions provider over HTTPS with server-sent-event streaming.
 *
 * <p>Performance mapping (documented parameters only):</p>
 * <ul>
 *   <li>Every request sends {@code max_completion_tokens} from the request's
 *       explicit budget or the level's default (512 / 1536 / 4096).</li>
 *   <li>Reasoning models ({@code gpt-5*}, {@code o1*}, {@code o3*},
 *       {@code o4*}) additionally send {@code reasoning_effort}
 *       ({@code low} / {@code medium} / {@code high}); temperature is omitted
 *       because those models reject non-default sampling.</li>
 *   <li>Read timeouts grow with the level (30s / 45s / 90s).</li>
 * </ul>
 *
 * <p>The API key is read from the encrypted credential store at execution time
 * and only ever placed in the {@code Authorization} header.</p>
 */
public final class OpenAiProvider extends AbstractRemoteAiProvider {

    public static final String PROVIDER_ID = "openai";
    private static final String ENDPOINT = "https://api.openai.com/v1/chat/completions";
    private static final String DEFAULT_MODEL_ID = "gpt-4.1-mini";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int MAX_COMPLETION_BODY_CHARS = 4_000_000;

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

    private static final List<AiModel> MODELS = Collections.unmodifiableList(Arrays.asList(
            model("gpt-5", "GPT-5", true, true),
            model("gpt-5-mini", "GPT-5 mini", true, true),
            model("gpt-4.1", "GPT-4.1", true, false),
            model("gpt-4.1-mini", "GPT-4.1 mini", true, false),
            model("gpt-4o", "GPT-4o", true, false),
            model("gpt-4o-mini", "GPT-4o mini", true, false),
            model("o4-mini", "o4-mini", true, true)));

    public OpenAiProvider(@NonNull AiCredentialStore credentialStore,
                          @NonNull HttpTransport transport,
                          @NonNull AiNetworkStatus networkStatus) {
        super(credentialStore, transport, networkStatus);
    }

    @NonNull
    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return "OpenAI";
    }

    @NonNull
    @Override
    public AiProviderCapabilities getCapabilities() {
        return CAPABILITIES;
    }

    @NonNull
    @Override
    public List<AiModel> getModels() {
        return MODELS;
    }

    @NonNull
    @Override
    public String getDefaultModelId() {
        return DEFAULT_MODEL_ID;
    }

    @Override
    public void execute(@NonNull AiRequest request,
                        @NonNull AiProviderObserver observer,
                        @NonNull AiCancellationToken cancellation) {
        AiSecret secret = credential();
        if (secret == null) {
            // "No stored key" must be distinguishable from every later stage.
            // Nothing about the credential itself is recorded.
            AiDiagnostics.failure(getId(), "credential", 0,
                    AiErrorCode.CONFIG_INVALID, null);
            observer.onFailed(missingCredentialError());
            return;
        }
        if (cancellation.isCancelled()) {
            return;
        }

        String modelId = request.getModelId() == null
                ? DEFAULT_MODEL_ID : request.getModelId();
        HttpRequest httpRequest;
        try {
            httpRequest = buildHttpRequest(request, secret, modelId);
        } catch (JSONException | IllegalArgumentException encoding) {
            AiDiagnostics.failure(getId(), "request", 0,
                    AiErrorCode.INVALID_REQUEST, encoding);
            observer.onFailed(AiError.of(AiErrorCode.INVALID_REQUEST,
                    "The request could not be prepared for OpenAI."));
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
                final String body;
                try {
                    body = SseReader.readBody(call, RemoteAiSupport.MAX_ERROR_BODY_CHARS);
                } catch (IOException readFailure) {
                    // The status is already known; report it instead of turning
                    // a server error into a generic connection failure.
                    AiDiagnostics.failure(getId(), "error-body", httpStatus,
                            AiErrorCode.EXECUTION_FAILED, readFailure,
                            elapsedMs(startNanos), -1, 0, 0);
                    observer.onFailed(RemoteAiSupport.streamHttpFailure(getId(),
                            getDisplayName(), httpStatus, null, false, null, retryAfter));
                    return;
                }
                observer.onFailed(RemoteAiSupport.streamHttpFailure(getId(),
                        getDisplayName(), httpStatus, body,
                        RemoteAiSupport.indicatesCredentialRejection(body),
                        null, retryAfter));
                return;
            }

            if (!RemoteAiSupport.isEventStream(call.getHeaderField("Content-Type"))) {
                String body = SseReader.readBody(call, MAX_COMPLETION_BODY_CHARS);
                Completion completion = parseCompletion(body);
                if (completion == null) {
                    AiDiagnostics.stream(getId(), "json", httpStatus,
                            elapsedMs(startNanos), -1, -1, 0, 0);
                    String detail = RemoteAiSupport.serverErrorMessage(body);
                    observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED,
                            detail == null
                                    ? "OpenAI returned an unreadable response."
                                    : "OpenAI reported: " + detail));
                    return;
                }
                AiDiagnostics.stream(getId(), "json", httpStatus,
                        elapsedMs(startNanos), -1, -1, 0, completion.text.length());
                observer.onCompleted(completion.text, completion.finishReason);
                return;
            }

            SseReader.read(call, cancellation, (eventName, data) -> {
                long at = elapsedMs(startNanos);
                state.events++;
                if (state.firstEventMs < 0) {
                    state.firstEventMs = at;
                }
                int before = state.text.length();
                boolean keepReading = consumeEvent(data, observer, state);
                if (state.firstTextMs < 0 && state.text.length() > before) {
                    state.firstTextMs = at;
                }
                return keepReading;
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
            if (state.doneSeen || state.finishReasonSeen) {
                logStream(state, httpStatus, startNanos, "complete");
                observer.onCompleted(state.text.toString(), state.finishReason);
                return;
            }
            logStream(state, httpStatus, startNanos, "truncated");
            observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED,
                    "The OpenAI response ended before it was complete."));
        } catch (IOException failure) {
            if (!cancellation.isCancelled()) {
                if (failure instanceof HttpTransportException) {
                    // Phase-specific: connect vs request vs header wait, so a
                    // header timeout is never reported as a streaming stall.
                    HttpTransportException transportFailure = (HttpTransportException) failure;
                    observer.onFailed(RemoteAiSupport.transportFailure(getId(),
                            getDisplayName(), transportFailure.getStage(),
                            transportFailure.getCauseException(), CONNECT_TIMEOUT_MS,
                            readTimeoutMs(request.getPerformanceLevel())));
                } else if (httpStatus > 0) {
                    // Headers arrived, so this is a body/stream failure with
                    // timing that locates the stall.
                    observer.onFailed(RemoteAiSupport.streamFailure(getId(),
                            getDisplayName(), httpStatus, failure,
                            readTimeoutMs(request.getPerformanceLevel()),
                            elapsedMs(startNanos), state.firstEventMs, state.events,
                            state.text.length()));
                } else {
                    observer.onFailed(RemoteAiSupport.networkFailure(
                            getId(), getDisplayName(), failure));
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
        boolean reasoning = isReasoningModel(model);

        JSONArray messages = new JSONArray();
        for (AiMessage message : AiContextRenderer.prependToMessages(
                request.getContext(), request.getMessages())) {
            JSONObject entry = new JSONObject();
            entry.put("role", roleName(message.getRole()));
            entry.put("content", message.getContent());
            messages.put(entry);
        }

        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("messages", messages);
        payload.put("stream", true);
        payload.put("max_completion_tokens", maxOutputTokens(request));
        if (reasoning) {
            payload.put("reasoning_effort", reasoningEffort(level));
        } else if (request.getTemperature() != null) {
            payload.put("temperature", request.getTemperature());
        }

        return HttpRequest.builder(ENDPOINT)
                .method("POST")
                .header("Authorization", "Bearer " + secret.expose())
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .connectTimeoutMs(CONNECT_TIMEOUT_MS)
                .readTimeoutMs(readTimeoutMs(level))
                .body(payload.toString())
                .build();
    }

    /** @return false when the listener should stop reading */
    private static boolean consumeEvent(@NonNull String data,
                                        @NonNull AiProviderObserver observer,
                                        @NonNull StreamState state) {
        String trimmed = data.trim();
        if ("[DONE]".equals(trimmed)) {
            state.doneSeen = true;
            return false;
        }
        final JSONObject json;
        try {
            json = new JSONObject(trimmed);
        } catch (JSONException malformed) {
            state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                    "OpenAI returned an unreadable stream.");
            return false;
        }
        JSONObject error = json.optJSONObject("error");
        if (error != null) {
            String message = error.optString("message", "");
            state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                    message.isEmpty() ? "OpenAI reported an error."
                            : "OpenAI reported: " + message);
            return false;
        }
        JSONArray choices = json.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            return true;
        }
        JSONObject choice = choices.optJSONObject(0);
        if (choice == null) {
            return true;
        }
        String rawFinish = choice.optString("finish_reason", "");
        if (!rawFinish.isEmpty()) {
            AiFinishReason finish = finishReason(rawFinish);
            if (finish == null) {
                state.error = AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "OpenAI stopped the response: " + rawFinish);
                return false;
            }
            state.finishReason = finish;
            state.finishReasonSeen = true;
        }
        JSONObject delta = choice.optJSONObject("delta");
        if (delta != null) {
            String content = delta.optString("content", "");
            if (!content.isEmpty()) {
                state.text.append(content);
                observer.onTextDelta(content);
            }
        }
        return true;
    }

    @Nullable
    private static Completion parseCompletion(@NonNull String body) {
        try {
            JSONObject json = new JSONObject(body);
            if (json.optJSONObject("error") != null) {
                return null;
            }
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return null;
            }
            JSONObject choice = choices.optJSONObject(0);
            if (choice == null) {
                return null;
            }
            JSONObject message = choice.optJSONObject("message");
            String text = message == null ? "" : message.optString("content", "");
            AiFinishReason finish = finishReason(choice.optString("finish_reason", "stop"));
            if (finish == null) {
                return null;
            }
            return new Completion(text, finish);
        } catch (JSONException malformed) {
            return null;
        }
    }

    @NonNull
    private static String roleName(@NonNull AiRole role) {
        switch (role) {
            case SYSTEM:
                return "system";
            case USER:
                return "user";
            case ASSISTANT:
                return "assistant";
            case TOOL:
            default:
                throw new IllegalArgumentException(
                        "OpenAI tool messages need native tool support");
        }
    }

    private static int maxOutputTokens(@NonNull AiRequest request) {
        Integer explicit = request.getMaxTokens();
        return explicit != null
                ? explicit
                : request.getPerformanceLevel().getDefaultMaxOutputTokens();
    }

    static boolean isReasoningModel(@NonNull String modelId) {
        return modelId.startsWith("gpt-5")
                || modelId.startsWith("o1")
                || modelId.startsWith("o3")
                || modelId.startsWith("o4");
    }

    @NonNull
    static String reasoningEffort(@NonNull AiPerformanceLevel level) {
        switch (level) {
            case FAST:
                return "low";
            case DEEP:
                return "high";
            case BALANCED:
            default:
                return "medium";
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
    private static AiFinishReason finishReason(@Nullable String raw) {
        if (raw == null || raw.isEmpty() || "stop".equals(raw)) {
            return AiFinishReason.STOP;
        }
        if ("length".equals(raw)) {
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
        boolean doneSeen;
        @Nullable
        AiError error;
        int events;
        long firstEventMs = -1;
        long firstTextMs = -1;
    }

    private static final class Completion {
        final String text;
        final AiFinishReason finishReason;

        private Completion(@NonNull String text, @NonNull AiFinishReason finishReason) {
            this.text = text;
            this.finishReason = finishReason;
        }
    }
}
