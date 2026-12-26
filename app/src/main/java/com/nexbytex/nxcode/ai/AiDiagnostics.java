package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Secret-free request diagnostics. Only the provider id, operation stage, HTTP
 * status, error category and exception class are recorded; prompts, response
 * bodies, headers and credential material are never accepted here.
 *
 * <p>The sink is installed by the application. JVM tests run with the default
 * no-op sink and can install a capturing one.</p>
 */
public final class AiDiagnostics {

    /** Receives one already-sanitized diagnostic line. */
    public interface Sink {
        void write(@NonNull String line);
    }

    private static final Sink NO_OP = line -> {
    };
    private static volatile Sink sink = NO_OP;
    private static final int MAX_FIELD_CHARS = 160;
    private static final int MAX_HEADER_CHARS = 64;
    private static final java.util.regex.Pattern HTTP_DATE = java.util.regex.Pattern.compile(
            "[A-Z][a-z]{2}, \\d{2} [A-Z][a-z]{2} \\d{4} \\d{2}:\\d{2}:\\d{2} GMT");

    private AiDiagnostics() {
    }

    public static void setSink(@Nullable Sink value) {
        sink = value == null ? NO_OP : value;
    }

    /**
     * Records one failure.
     *
     * @param providerId provider id such as {@code "gemini"}
     * @param stage      where it failed: {@code "request"}, {@code "http"},
     *                   {@code "transport"} or {@code "execute"}
     * @param httpStatus HTTP status when one was received, otherwise {@code 0}
     * @param cause      failure cause; only its class name is recorded
     */
    public static void failure(@NonNull String providerId,
                               @NonNull String stage,
                               int httpStatus,
                               @NonNull AiErrorCode code,
                               @Nullable Throwable cause) {
        failure(providerId, stage, httpStatus, code, cause, -1, -1, -1, -1);
    }

    /**
     * Records a failure together with timing so a stall can be located: the
     * stage says whether it happened before headers, during the stream or while
     * reading an error body.
     */
    public static void failure(@NonNull String providerId,
                               @NonNull String stage,
                               int httpStatus,
                               @NonNull AiErrorCode code,
                               @Nullable Throwable cause,
                               long totalMs,
                               long firstEventMs,
                               int events,
                               int chars) {
        StringBuilder line = new StringBuilder(128)
                .append("ai-failure provider=").append(field(providerId))
                .append(" stage=").append(field(stage))
                .append(" code=").append(code.name());
        if (httpStatus > 0) {
            line.append(" http=").append(httpStatus);
        }
        if (cause != null) {
            line.append(" exception=").append(cause.getClass().getSimpleName());
        }
        appendTiming(line, totalMs, firstEventMs, -1, events, chars);
        sink.write(line.toString());
    }

    /**
     * Records the sanitized target of one outbound request. Only the provider,
     * method, validated model id, host and path are recorded — never the query,
     * headers or credential.
     */
    public static void request(@NonNull String providerId,
                               @NonNull String method,
                               @NonNull String modelId,
                               @Nullable String host,
                               @Nullable String path) {
        StringBuilder line = new StringBuilder(160)
                .append("ai-request provider=").append(field(providerId))
                .append(" method=").append(field(method))
                .append(" model=").append(field(modelId));
        if (host != null && !host.isEmpty()) {
            line.append(" host=").append(field(host));
        }
        if (path != null && !path.isEmpty()) {
            line.append(" path=").append(field(path));
        }
        sink.write(line.toString());
    }

    /**
     * Records the sanitized shape of a non-2xx response so a 404 can be
     * diagnosed without logging the body. {@code classification} is a local
     * category, {@code apiStatus}/{@code apiReason} are enum-like provider
     * fields such as {@code NOT_FOUND} or {@code MODEL_NOT_FOUND}.
     */
    public static void httpFailure(@NonNull String providerId,
                                   @NonNull String stage,
                                   int httpStatus,
                                   @NonNull String classification,
                                   @Nullable String apiStatus,
                                   @Nullable String apiReason) {
        StringBuilder line = new StringBuilder(128)
                .append("ai-http provider=").append(field(providerId))
                .append(" stage=").append(field(stage))
                .append(" http=").append(httpStatus)
                .append(" classification=").append(field(classification));
        if (apiStatus != null && !apiStatus.isEmpty()) {
            line.append(" api_status=").append(field(apiStatus));
        }
        if (apiReason != null && !apiReason.isEmpty()) {
            line.append(" api_reason=").append(field(apiReason));
        }
        sink.write(line.toString());
    }

    /**
     * Records that response headers arrived, with how long they took and the
     * server's {@code Retry-After} when present. The header value is reduced to
     * a short token so no arbitrary server text can reach the sink.
     */
    public static void response(@NonNull String providerId,
                                int httpStatus,
                                long headersMs,
                                @Nullable String retryAfter) {
        StringBuilder line = new StringBuilder(96)
                .append("ai-response provider=").append(field(providerId))
                .append(" http=").append(httpStatus);
        if (headersMs >= 0) {
            line.append(" headers_ms=").append(headersMs);
        }
        String hint = header(retryAfter);
        if (hint != null) {
            line.append(" retry_after=").append(hint);
        }
        sink.write(line.toString());
    }

    /**
     * Records the shape of a stream read: when the first event and first text
     * arrived, how many events/characters were received and whether it ended
     * naturally, failed or was cancelled. Counts locate a stall without logging
     * any received text.
     */
    public static void stream(@NonNull String providerId,
                              @NonNull String stage,
                              int httpStatus,
                              long totalMs,
                              long firstEventMs,
                              long firstTextMs,
                              int events,
                              int chars) {
        StringBuilder line = new StringBuilder(128)
                .append("ai-stream provider=").append(field(providerId))
                .append(" stage=").append(field(stage));
        if (httpStatus > 0) {
            line.append(" http=").append(httpStatus);
        }
        appendTiming(line, totalMs, firstEventMs, firstTextMs, events, chars);
        sink.write(line.toString());
    }

    private static void appendTiming(@NonNull StringBuilder line,
                                     long totalMs,
                                     long firstEventMs,
                                     long firstTextMs,
                                     int events,
                                     int chars) {
        if (totalMs >= 0) {
            line.append(" total_ms=").append(totalMs);
        }
        if (firstEventMs >= 0) {
            line.append(" first_event_ms=").append(firstEventMs);
        }
        if (firstTextMs >= 0) {
            line.append(" first_text_ms=").append(firstTextMs);
        }
        if (events >= 0) {
            line.append(" events=").append(events);
        }
        if (chars >= 0) {
            line.append(" chars=").append(chars);
        }
    }

    /**
     * One {@code Retry-After} token: a small number of seconds or a complete
     * HTTP date, otherwise {@code null}. Nothing else from a response header is
     * accepted, so a hostile value cannot smuggle text into diagnostics.
     */
    @Nullable
    private static String header(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_HEADER_CHARS) {
            return null;
        }
        if (isSeconds(trimmed)) {
            return trimmed;
        }
        return HTTP_DATE.matcher(trimmed).matches() ? trimmed : null;
    }

    private static boolean isSeconds(@NonNull String value) {
        if (value.length() > 5) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /** One line-safe, length-capped token: no newlines, no control characters. */
    @NonNull
    private static String field(@NonNull String value) {
        StringBuilder safe = new StringBuilder(Math.min(value.length(), MAX_FIELD_CHARS));
        for (int i = 0; i < value.length() && safe.length() < MAX_FIELD_CHARS; i++) {
            char c = value.charAt(i);
            safe.append(c < 0x20 || c == 0x7F ? '_' : c);
        }
        return safe.toString();
    }
}
