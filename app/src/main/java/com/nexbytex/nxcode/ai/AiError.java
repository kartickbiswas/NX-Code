package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * A structured, secret-safe failure. Messages and details pass through
 * {@link AiErrors#sanitize(String)} at construction, so a provider exception
 * that accidentally embeds an API key cannot leak it through errors, events or
 * logs. {@code toString()} only prints the code and the sanitized message.
 */
public final class AiError {

    private final AiErrorCode code;
    private final String message;
    @Nullable
    private final String detail;

    private AiError(@NonNull AiErrorCode code,
                    @Nullable String message,
                    @Nullable String detail) {
        this.code = Objects.requireNonNull(code, "code");
        this.message = AiErrors.sanitize(message);
        this.detail = detail == null ? null : AiErrors.sanitize(detail);
    }

    @NonNull
    public static AiError of(@NonNull AiErrorCode code, @Nullable String message) {
        return new AiError(code, message, null);
    }

    /** Wraps a throwable; the detail carries its class and sanitized message. */
    @NonNull
    public static AiError wrap(@NonNull AiErrorCode code,
                               @Nullable String message,
                               @Nullable Throwable throwable) {
        String detail = null;
        if (throwable != null) {
            detail = throwable.getClass().getName()
                    + (throwable.getMessage() == null ? "" : ": " + throwable.getMessage());
        }
        return new AiError(code, message, detail);
    }

    @NonNull
    public AiErrorCode getCode() {
        return code;
    }

    /** Sanitized, human-readable message; safe to show and to log. */
    @NonNull
    public String getMessage() {
        return message;
    }

    /** Sanitized developer-facing specifics; {@code null} when none. */
    @Nullable
    public String getDetail() {
        return detail;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiError{code=" + code + ", message=" + message + "}";
    }
}
