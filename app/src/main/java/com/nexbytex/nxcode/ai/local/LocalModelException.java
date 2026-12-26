package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Structured failure raised by the local model store or the inference
 * runtime adapter. The {@link Reason} lets the provider map the failure onto
 * the right structured AI error without parsing message text.
 *
 * <p>Messages are static, human-readable templates written by this package
 * only — they never embed prompt text, generated content or credentials.
 * At inference time the provider surfaces the message verbatim (safe by
 * construction); at load time it may additionally attach the cause chain,
 * where no prompt exists yet.</p>
 */
public class LocalModelException extends RuntimeException {

    /** Stable failure classification. */
    public enum Reason {
        /** The model file is absent from the store. */
        MISSING,
        /** The file exists but its size or digest does not match the descriptor. */
        CORRUPT,
        /** The model format or file is not supported by the active runtime. */
        INCOMPATIBLE,
        /** A storage operation failed (no space, rename/delete failure). */
        STORAGE,
        /** The device does not have enough memory for the operation. */
        MEMORY,
        /** The inference runtime failed while loading or generating. */
        RUNTIME
    }

    private final Reason reason;

    public LocalModelException(@NonNull Reason reason, @NonNull String message) {
        this(reason, message, null);
    }

    public LocalModelException(@NonNull Reason reason,
                               @NonNull String message,
                               @Nullable Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    @NonNull
    public Reason getReason() {
        return reason;
    }
}
