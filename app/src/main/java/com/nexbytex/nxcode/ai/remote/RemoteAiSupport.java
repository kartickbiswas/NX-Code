package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiErrors;
import com.nexbytex.nxcode.ai.http.HttpTransportException;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.Locale;

/**
 * Shared, provider-neutral helpers for the HTTP-based providers: safe failure
 * mapping, server message extraction and content-type checks.
 *
 * <p>Nothing here includes a URL, header, request body or credential in an
 * error. Server text is sanitized through {@link AiErrors} as a second line of
 * defense.</p>
 */
final class RemoteAiSupport {

    static final int MAX_ERROR_BODY_CHARS = 16_384;
    private static final int MAX_SERVER_MESSAGE_CHARS = 240;
    private static final java.util.regex.Pattern HTTP_DATE =
            java.util.regex.Pattern.compile(
                    "[A-Z][a-z]{2}, \\d{2} [A-Z][a-z]{2} \\d{4} \\d{2}:\\d{2}:\\d{2} GMT");

    private RemoteAiSupport() {
    }

    /** Maps a non-2xx status to an honest, actionable error. */
    @NonNull
    static AiError httpFailure(@NonNull String providerName,
                               int status,
                               @Nullable String serverMessage) {
        return httpFailure(providerName, providerName, status, serverMessage, false);
    }

    /**
     * Maps a non-2xx status, using the response body to tell a rejected
     * credential apart from a malformed request. Google returns HTTP 400 with
     * {@code API_KEY_INVALID} for an invalid key, so the status alone cannot
     * classify it.
     */
    @NonNull
    static AiError httpFailure(@NonNull String providerId,
                               @NonNull String providerName,
                               int status,
                               @Nullable String serverMessage,
                               boolean credentialRejected) {
        return httpFailure(providerId, providerName, status, serverMessage,
                credentialRejected, null);
    }

    /**
     * Maps a non-2xx stream response and records its sanitized structure. The
     * raw body is only parsed here; the response body, headers and credential
     * never reach the diagnostics sink.
     */
    @NonNull
    static AiError streamHttpFailure(@NonNull String providerId,
                                     @NonNull String providerName,
                                     int status,
                                     @Nullable String rawBody,
                                     boolean credentialRejected,
                                     @Nullable String modelId) {
        return streamHttpFailure(providerId, providerName, status, rawBody,
                credentialRejected, modelId, null);
    }

    /**
     * Same as {@link #streamHttpFailure(String, String, int, String, boolean, String)}
     * plus the response's {@code Retry-After}, which is reported (never
     * echoed) so a transient failure is actionable without retrying blindly.
     */
    @NonNull
    static AiError streamHttpFailure(@NonNull String providerId,
                                     @NonNull String providerName,
                                     int status,
                                     @Nullable String rawBody,
                                     boolean credentialRejected,
                                     @Nullable String modelId,
                                     @Nullable String retryAfter) {
        HttpErrorKind kind = HttpErrorKind.UNKNOWN;
        ThrottleKind throttle = ThrottleKind.NONE;
        if (status == 404) {
            kind = classifyHttpError(rawBody);
            AiDiagnostics.httpFailure(providerId, "http", status,
                    kind.name().toLowerCase(Locale.US),
                    apiErrorStatus(rawBody), apiErrorReason(rawBody));
        } else if (status == 429) {
            throttle = classifyThrottle(rawBody);
            AiDiagnostics.httpFailure(providerId, "http", status,
                    throttle == ThrottleKind.QUOTA_EXCEEDED
                            ? "quota_exceeded" : "rate_limited",
                    apiErrorStatus(rawBody), apiErrorReason(rawBody));
        } else if (status == 503) {
            AiDiagnostics.httpFailure(providerId, "http", status,
                    "service_unavailable", apiErrorStatus(rawBody), apiErrorReason(rawBody));
        }
        return mapHttpFailure(providerId, providerName, status, serverErrorMessage(rawBody),
                credentialRejected, modelId, kind, throttle, retryAfter);
    }

    /**
     * Maps a non-2xx stream request. A 404 is reported as a model problem only
     * when the provider body names the model or the request carried one;
     * otherwise it is surfaced as a configuration problem that is not blamed on
     * the user's model unless the endpoint itself is proven wrong.
     */
    @NonNull
    static AiError httpFailure(@NonNull String providerId,
                               @NonNull String providerName,
                               int status,
                               @Nullable String serverMessage,
                               boolean credentialRejected,
                               @Nullable String modelId) {
        return mapHttpFailure(providerId, providerName, status, serverMessage,
                credentialRejected, modelId, classifyHttpError(serverMessage),
                ThrottleKind.NONE, null);
    }

    @NonNull
    private static AiError mapHttpFailure(@NonNull String providerId,
                                          @NonNull String providerName,
                                          int status,
                                          @Nullable String serverMessage,
                                          boolean credentialRejected,
                                          @Nullable String modelId,
                                          @NonNull HttpErrorKind kind,
                                          @NonNull ThrottleKind throttle,
                                          @Nullable String retryAfter) {
        String detail = serverMessage == null ? "" : serverMessage.trim();
        if (detail.length() > MAX_SERVER_MESSAGE_CHARS) {
            detail = detail.substring(0, MAX_SERVER_MESSAGE_CHARS) + "…";
        }
        String suffix = detail.isEmpty() ? "" : ": " + AiErrors.sanitize(detail);
        AiErrorCode code;
        String message;
        if (status == 401 || status == 403) {
            code = AiErrorCode.CONFIG_INVALID;
            message = providerName + " rejected the API key (HTTP " + status
                    + "). Update the key in Settings → AI Assistant.";
        } else if (status == 404) {
            code = AiErrorCode.CONFIG_INVALID;
            String safeModel = modelId == null ? null : AiErrors.sanitize(modelId).trim();
            if (safeModel == null) {
                // Callers that cannot name the model keep the previous shared
                // wording; only providers that report the resolved id get the
                // model-versus-endpoint distinction.
                message = providerName + " could not find the requested model or endpoint"
                        + " (HTTP 404). Choose another model in Settings → AI Assistant.";
            } else if (kind == HttpErrorKind.MODEL_UNAVAILABLE) {
                message = (safeModel.isEmpty()
                        ? providerName + " can no longer use the requested model"
                        : providerName + " can no longer use the selected model \""
                        + safeModel + "\"")
                        + " (HTTP 404): the provider reports that it is no longer available."
                        + " Refresh models in Settings → AI Assistant,"
                        + " then choose a newer model.";
            } else if (kind == HttpErrorKind.MODEL_NOT_FOUND && !safeModel.isEmpty()) {
                message = providerName + " could not find the selected model \"" + safeModel
                        + "\" (HTTP 404). Refresh models in Settings → AI Assistant,"
                        + " then choose a supported model.";
            } else if (kind == HttpErrorKind.MODEL_NOT_FOUND) {
                message = providerName + " could not find the requested model (HTTP 404)."
                        + " Refresh models in Settings → AI Assistant,"
                        + " then choose a supported model.";
            } else if (kind == HttpErrorKind.METHOD_UNSUPPORTED) {
                message = (safeModel.isEmpty()
                        ? providerName + " reported that the selected model"
                        : providerName + " could not use the selected model \""
                        + safeModel + "\"")
                        + " does not support streaming generation (HTTP 404)."
                        + " Refresh models in Settings → AI Assistant,"
                        + " then choose a supported model.";
            } else if (kind == HttpErrorKind.ENDPOINT_NOT_FOUND) {
                message = providerName + " could not find the API endpoint (HTTP 404)."
                        + " This is a configuration problem, not an API key or model problem."
                        + " Refresh models in Settings → AI Assistant and try again;"
                        + " if it still fails, the endpoint configuration is wrong.";
            } else {
                // The response did not prove either side wrong. Say so instead
                // of pointing at the endpoint; the sanitized server text is the
                // only safe detail we can offer.
                String note = detail.isEmpty() ? ""
                        : " The server said: " + AiErrors.sanitize(detail) + ".";
                message = providerName + " returned HTTP 404 for the request, but the"
                        + " response did not identify a missing model or a broken endpoint."
                        + note
                        + " Try again, or choose a different model in Settings → AI Assistant.";
            }
        } else if (status == 429) {
            code = AiErrorCode.EXECUTION_FAILED;
            String wait = retryHint(retryAfter);
            if (throttle == ThrottleKind.QUOTA_EXCEEDED) {
                message = providerName + " quota exceeded (HTTP 429): this API key has used"
                        + " its current allowance. Wait for the quota to reset or check the"
                        + " plan in the provider console." + wait;
            } else {
                message = providerName + " rate limit reached (HTTP 429)."
                        + " Wait a moment and try again." + wait;
            }
        } else if (status >= 500) {
            code = AiErrorCode.EXECUTION_FAILED;
            if (status == 503) {
                message = providerName + " is temporarily unavailable (HTTP 503)."
                        + " This is a transient failure on the provider's side, not an API"
                        + " key or model problem." + retryHint(retryAfter);
            } else {
                message = providerName + " is unavailable right now (HTTP " + status
                        + "). Try again later.";
            }
        } else if ((status == 400 || status == 422) && credentialRejected) {
            code = AiErrorCode.CONFIG_INVALID;
            message = providerName + " rejected the API key (HTTP " + status
                    + "). Update the key in Settings → AI Assistant.";
        } else if (status == 400 || status == 422) {
            code = AiErrorCode.INVALID_REQUEST;
            message = providerName + " rejected the request (HTTP " + status + ")" + suffix;
        } else {
            code = AiErrorCode.EXECUTION_FAILED;
            message = providerName + " returned HTTP " + status + suffix;
        }
        AiDiagnostics.failure(providerId, "http", status, code, null);
        return AiError.of(code, message);
    }

    /**
     * Maps a non-2xx model-list response. A 404 here is about the catalog
     * endpoint itself, never the user's saved model.
     */
    @NonNull
    static AiError modelsFailure(@NonNull String providerId,
                                 @NonNull String providerName,
                                 int status,
                                 @Nullable String serverMessage,
                                 boolean credentialRejected) {
        String detail = serverMessage == null ? "" : serverMessage.trim();
        if (detail.length() > MAX_SERVER_MESSAGE_CHARS) {
            detail = detail.substring(0, MAX_SERVER_MESSAGE_CHARS) + "…";
        }
        String suffix = detail.isEmpty() ? "" : ": " + AiErrors.sanitize(detail);
        AiErrorCode code;
        String message;
        if (status == 401 || status == 403
                || ((status == 400 || status == 422) && credentialRejected)) {
            code = AiErrorCode.CONFIG_INVALID;
            message = providerName + " rejected the API key (HTTP " + status
                    + "). Update the key in Settings → AI Assistant.";
        } else if (status == 404) {
            code = AiErrorCode.CONFIG_INVALID;
            message = providerName + " could not find its models endpoint (HTTP 404)."
                    + " This is an endpoint configuration problem, not a model or API key problem.";
        } else if (status == 429) {
            code = AiErrorCode.EXECUTION_FAILED;
            message = providerName + " rate limit reached while listing models (HTTP 429)."
                    + " Wait a moment and try again.";
        } else if (status >= 500) {
            code = AiErrorCode.EXECUTION_FAILED;
            message = providerName + " could not list models right now (HTTP " + status
                    + "). Try again later.";
        } else {
            code = AiErrorCode.EXECUTION_FAILED;
            message = providerName + " could not list models (HTTP " + status + ")" + suffix;
        }
        AiDiagnostics.failure(providerId, "models", status, code, null);
        return AiError.of(code, message);
    }

    /** Transport failure; the exception detail never contains a credential. */
    @NonNull
    static AiError networkFailure(@NonNull String providerName, @NonNull IOException failure) {
        return networkFailure(providerName, providerName, failure);
    }

    @NonNull
    static AiError networkFailure(@NonNull String providerId,
                                  @NonNull String providerName,
                                  @NonNull IOException failure) {
        AiDiagnostics.failure(providerId, "transport", 0,
                AiErrorCode.EXECUTION_FAILED, failure);
        return AiError.wrap(AiErrorCode.EXECUTION_FAILED,
                "Could not reach " + providerName + ". Check the connection and try again.",
                failure);
    }

    /**
     * Maps a failure inside {@code open()} by the phase that actually failed,
     * so a connection problem is never reported as a streaming stall and vice
     * versa. The exception class is diagnosed; its message never is.
     */
    @NonNull
    static AiError transportFailure(@NonNull String providerId,
                                    @NonNull String providerName,
                                    @NonNull HttpTransportException.Stage stage,
                                    @NonNull IOException cause,
                                    int connectTimeoutMs,
                                    int readTimeoutMs) {
        AiDiagnostics.failure(providerId, stage.name().toLowerCase(Locale.US), 0,
                AiErrorCode.EXECUTION_FAILED, cause);
        boolean timedOut = cause instanceof SocketTimeoutException;
        String message;
        switch (stage) {
            case CONNECT:
                message = timedOut
                        ? "Could not connect to " + providerName + " within "
                        + seconds(connectTimeoutMs) + ". Check the connection and try again."
                        : "Could not connect to " + providerName
                        + ". Check the connection and try again.";
                break;
            case REQUEST:
                message = "The request could not be sent to " + providerName
                        + ". Check the connection and try again.";
                break;
            case HEADERS:
            default:
                message = timedOut
                        ? providerName + " did not start responding within "
                        + seconds(readTimeoutMs) + ". The request may still be running on"
                        + " the server; wait a moment and try again."
                        : providerName + " closed the connection before it started"
                        + " responding. Try again.";
                break;
        }
        return AiError.wrap(AiErrorCode.EXECUTION_FAILED, message, cause);
    }

    /**
     * Maps an I/O failure after response headers arrived. A read timeout here
     * means the stream stalled mid-generation, not that the request failed to
     * connect, so the wording (and the partial answer) must say that.
     */
    @NonNull
    static AiError streamFailure(@NonNull String providerId,
                                 @NonNull String providerName,
                                 int httpStatus,
                                 @NonNull IOException failure,
                                 int readTimeoutMs,
                                 long totalMs,
                                 long firstEventMs,
                                 int events,
                                 int chars) {
        AiDiagnostics.failure(providerId, "stream", httpStatus,
                AiErrorCode.EXECUTION_FAILED, failure,
                totalMs, firstEventMs, events, chars);
        String partial = chars > 0 ? " The partial answer is kept." : "";
        if (failure instanceof SocketTimeoutException) {
            return AiError.wrap(AiErrorCode.EXECUTION_FAILED,
                    providerName + " stopped sending data for " + seconds(readTimeoutMs)
                            + " while generating the answer." + partial + " Try again.",
                    failure);
        }
        return AiError.wrap(AiErrorCode.EXECUTION_FAILED,
                "Could not reach " + providerName + " while reading the response."
                        + partial + " Check the connection and try again.",
                failure);
    }

    /** True when the model list or error body proves a quota (not just rate) limit. */
    @NonNull
    static ThrottleKind classifyThrottle(@Nullable String rawBody) {
        if (rawBody == null || rawBody.trim().isEmpty()) {
            return ThrottleKind.NONE;
        }
        try {
            JSONObject error = new JSONObject(rawBody).optJSONObject("error");
            if (error == null) {
                return ThrottleKind.NONE;
            }
            JSONArray details = error.optJSONArray("details");
            if (details != null) {
                for (int i = 0; i < details.length(); i++) {
                    JSONObject entry = details.optJSONObject(i);
                    if (entry == null) {
                        continue;
                    }
                    String type = entry.optString("@type", "");
                    if (type.endsWith("QuotaFailure")) {
                        return ThrottleKind.QUOTA_EXCEEDED;
                    }
                    String reason = safeEnum(entry.optString("reason", ""));
                    if (reason == null) {
                        continue;
                    }
                    if (reason.contains("QUOTA") || reason.contains("BILLING")) {
                        return ThrottleKind.QUOTA_EXCEEDED;
                    }
                    if (reason.contains("RATE")) {
                        return ThrottleKind.RATE_LIMIT;
                    }
                }
            }
            return ThrottleKind.RATE_LIMIT;
        } catch (JSONException notJson) {
            return ThrottleKind.RATE_LIMIT;
        }
    }

    /**
     * A short, actionable suffix for a {@code Retry-After} value. Only a plain
     * number of seconds or a complete HTTP date is trusted; anything else is
     * ignored rather than echoed into UI.
     */
    @NonNull
    private static String retryHint(@Nullable String retryAfter) {
        if (retryAfter == null) {
            return "";
        }
        String value = retryAfter.trim();
        if (value.isEmpty()) {
            return "";
        }
        if (value.length() <= 5) {
            boolean numeric = true;
            for (int i = 0; i < value.length(); i++) {
                if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                    numeric = false;
                    break;
                }
            }
            if (numeric) {
                return " The server asked to retry after " + value + " seconds.";
            }
        }
        return HTTP_DATE.matcher(value).matches()
                ? " The server asked to wait before retrying."
                : "";
    }

    @NonNull
    private static String seconds(int millis) {
        return (millis / 1000) + " seconds";
    }

    /**
     * True when an error body identifies the credential itself as the problem.
     * Recognises the Google {@code ErrorInfo.reason} codes and OpenAI's
     * {@code invalid_api_key} code; the status alone is not enough because
     * Google reports an invalid key as HTTP 400.
     */
    static boolean indicatesCredentialRejection(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return false;
        }
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            if (error == null) {
                return false;
            }
            if ("UNAUTHENTICATED".equalsIgnoreCase(error.optString("status", ""))
                    || "invalid_api_key".equalsIgnoreCase(error.optString("code", ""))) {
                return true;
            }
            JSONArray details = error.optJSONArray("details");
            if (details != null) {
                for (int i = 0; i < details.length(); i++) {
                    JSONObject entry = details.optJSONObject(i);
                    if (entry != null && isCredentialReason(entry.optString("reason", ""))) {
                        return true;
                    }
                }
            }
            String message = error.optString("message", "").toLowerCase(Locale.US);
            return message.contains("api key not valid")
                    || message.contains("api key expired")
                    || message.contains("invalid api key")
                    || message.contains("incorrect api key");
        } catch (JSONException notJson) {
            return false;
        }
    }

    private static boolean isCredentialReason(@NonNull String reason) {
        switch (reason) {
            case "API_KEY_INVALID":
            case "API_KEY_EXPIRED":
            case "API_KEY_SERVICE_BLOCKED":
            case "CONSUMER_SUSPENDED":
            case "UNAUTHENTICATED":
                return true;
            default:
                return false;
        }
    }

    /** Extracts {@code error.message} from a typical API error body, or null. */
    @Nullable
    static String serverErrorMessage(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            String message = error == null ? "" : error.optString("message", "");
            if (message.isEmpty()) {
                message = json.optString("message", "");
            }
            message = message.trim();
            return message.isEmpty() ? null : message;
        } catch (JSONException notJson) {
            return null;
        }
    }

    /** Sanitized category of a 404 response, derived from the body only. */
    enum HttpErrorKind {
        MODEL_NOT_FOUND,
        MODEL_UNAVAILABLE,
        METHOD_UNSUPPORTED,
        ENDPOINT_NOT_FOUND,
        UNKNOWN
    }

    /**
     * Why a 429 was returned. A quota failure says the key's allowance is
     * exhausted; a rate failure says requests are arriving too quickly. Both
     * are reported, but only a body with quota evidence is called a quota.
     */
    enum ThrottleKind {
        NONE,
        RATE_LIMIT,
        QUOTA_EXCEEDED
    }

    /**
     * Classifies a 404 body (or an already-extracted message) into the failure
     * the provider actually described. Anything unrecognised stays
     * {@link HttpErrorKind#UNKNOWN} so no side is blamed without evidence.
     */
    @NonNull
    static HttpErrorKind classifyHttpError(@Nullable String raw) {
        String message = serverErrorMessage(raw);
        if (message == null) {
            message = raw == null ? "" : raw.trim();
        }
        if (message.isEmpty()) {
            return HttpErrorKind.UNKNOWN;
        }
        String lower = message.toLowerCase(Locale.US);
        // Endpoint signatures are checked first: a missing URL also contains
        // "models/… not found", which must not be read as a missing model.
        if (lower.contains("method not found")
                || lower.contains("not found on this server")
                || (lower.contains("url") && lower.contains("not found"))) {
            return HttpErrorKind.ENDPOINT_NOT_FOUND;
        }
        // A retired model is still a model problem, but the id is valid and
        // the fix is to pick a newer one, not to re-check the endpoint.
        if (lower.contains("no longer available")
                || lower.contains("not available to new users")
                || lower.contains("no longer supported")
                || lower.contains("has been retired")
                || lower.contains("is retired")
                || lower.contains("has been shut down")
                || lower.contains("has been discontinued")) {
            return HttpErrorKind.MODEL_UNAVAILABLE;
        }
        if (lower.contains("is not found for api version")
                || lower.contains("model not found")
                || (lower.contains("models/") && lower.contains("is not found"))) {
            return HttpErrorKind.MODEL_NOT_FOUND;
        }
        if (lower.contains("not supported for streamgeneratecontent")
                || lower.contains("not supported for generatecontent")
                || (lower.contains("model")
                && (lower.contains("not supported") || lower.contains("does not support")))) {
            return HttpErrorKind.METHOD_UNSUPPORTED;
        }
        return HttpErrorKind.UNKNOWN;
    }

    /**
     * True when a provider body explicitly identifies a missing model, for
     * example Google's "… is not found for API version v1beta, or is not
     * supported for generateContent. Call ListModels …".
     */
    static boolean indicatesModelNotFound(@Nullable String raw) {
        return classifyHttpError(raw) == HttpErrorKind.MODEL_NOT_FOUND;
    }

    /**
     * The provider's enum-like {@code error.status} (for example
     * {@code NOT_FOUND}), or null. Only a plain enum token is accepted.
     */
    @Nullable
    static String apiErrorStatus(@Nullable String body) {
        return safeEnum(errorField(body, "status"));
    }

    /**
     * The first enum-like {@code error.details[].reason} (for example
     * {@code API_KEY_INVALID}), or null.
     */
    @Nullable
    static String apiErrorReason(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            JSONArray details = error == null ? null : error.optJSONArray("details");
            if (details == null) {
                return null;
            }
            for (int i = 0; i < details.length(); i++) {
                JSONObject entry = details.optJSONObject(i);
                String reason = entry == null ? null : safeEnum(entry.optString("reason", ""));
                if (reason != null) {
                    return reason;
                }
            }
            return null;
        } catch (JSONException notJson) {
            return null;
        }
    }

    @Nullable
    private static String errorField(@Nullable String body, @NonNull String name) {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            return error == null ? null : error.optString(name, "");
        } catch (JSONException notJson) {
            return null;
        }
    }

    /** Keeps only short upper-case enum tokens so no free text can leak. */
    @Nullable
    private static String safeEnum(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String token = value.trim();
        if (token.isEmpty() || token.length() > 48) {
            return null;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean allowed = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
            if (!allowed) {
                return null;
            }
        }
        return token;
    }

    /** Host of an outbound URL, or null when it cannot be parsed. */
    @Nullable
    static String safeHost(@NonNull String url) {
        try {
            return new URL(url).getHost();
        } catch (MalformedURLException malformed) {
            return null;
        }
    }

    /** Path of an outbound URL without query or fragment, or null. */
    @Nullable
    static String safePath(@NonNull String url) {
        try {
            return new URL(url).getPath();
        } catch (MalformedURLException malformed) {
            return null;
        }
    }

    static boolean isEventStream(@Nullable String contentType) {
        return contentType != null
                && contentType.toLowerCase(Locale.US).contains("text/event-stream");
    }
}
