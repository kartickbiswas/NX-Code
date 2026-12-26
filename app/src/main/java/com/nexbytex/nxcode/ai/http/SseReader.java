package com.nexbytex.nxcode.ai.http;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;

import java.io.IOException;

/**
 * Minimal Server-Sent Events reader: splits {@code event:} / {@code data:}
 * fields, joins multi-line data with newlines and dispatches one event per
 * blank line. Comment lines ({@code :}) are ignored, per the SSE specification.
 *
 * <p>Cancellation is polled between lines. A read that is already blocked in
 * the underlying transport stays blocked until the read timeout fires; that is
 * the transport's documented bound, not an unbounded wait.</p>
 */
public final class SseReader {

    /** Receives one complete SSE event. */
    public interface EventListener {
        /**
         * Handles one event.
         *
         * @return {@code false} to stop reading immediately (for example after
         *         a protocol terminator or a parse error)
         */
        boolean onEvent(@Nullable String eventName, @NonNull String data);
    }

    private SseReader() {
    }

    /**
     * Reads the stream to its end.
     *
     * @return {@code true} when the stream ended naturally, {@code false} when
     *         the read stopped early because of cancellation or because the
     *         listener asked to stop
     */
    public static boolean read(@NonNull HttpCall call,
                               @NonNull AiCancellationToken token,
                               @NonNull EventListener listener) throws IOException {
        String eventName = null;
        StringBuilder data = new StringBuilder();
        boolean hasData = false;

        while (!token.isCancelled()) {
            String line = call.readLine();
            if (line == null) {
                if (hasData && !listener.onEvent(eventName, data.toString())) {
                    return false;
                }
                return !token.isCancelled();
            }
            if (line.isEmpty()) {
                if (hasData && !listener.onEvent(eventName, data.toString())) {
                    return false;
                }
                eventName = null;
                data.setLength(0);
                hasData = false;
                continue;
            }
            if (line.charAt(0) == ':') {
                continue;
            }
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            if ("event".equals(field)) {
                eventName = value;
            } else if ("data".equals(field)) {
                if (hasData) {
                    data.append('\n');
                }
                data.append(value);
                hasData = true;
            }
        }
        return false;
    }

    /**
     * Reads the whole body as text, capped so a large or hostile error page
     * cannot exhaust memory. Only used for non-streamed bodies.
     */
    @NonNull
    public static String readBody(@NonNull HttpCall call, int maxChars) throws IOException {
        if (maxChars < 1) {
            throw new IllegalArgumentException("maxChars must be positive");
        }
        StringBuilder body = new StringBuilder();
        String line;
        while ((line = call.readLine()) != null) {
            if (body.length() > 0) {
                if (body.length() >= maxChars) {
                    break;
                }
                body.append('\n');
            }
            int remaining = maxChars - body.length();
            if (line.length() > remaining) {
                body.append(line, 0, remaining);
                break;
            }
            body.append(line);
        }
        return body.toString();
    }
}
