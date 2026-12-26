package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Failure raised by the explicit model import flow. The {@link Reason} is the
 * UI-facing contract; messages are static templates written by this package
 * and never include file names, paths or provider exception text.
 */
public final class LocalModelImportException extends Exception {

    /** Stable import failure classification. */
    public enum Reason {
        /** The picked document is not a supported {@code .litertlm} file. */
        UNSUPPORTED_FORMAT,
        /** The picked document is empty. */
        EMPTY_FILE,
        /** The document could not be opened, read or copied. */
        READ_FAILED,
        /** A storage operation failed (no space, rename/delete failure). */
        STORAGE,
        /** The copied bytes failed size/digest verification. */
        CORRUPT,
        /** The local model manager is no longer available (app shutting down). */
        UNAVAILABLE,
        /** An unexpected failure; no partial model is installed. */
        UNKNOWN
    }

    private final Reason reason;

    public LocalModelImportException(@NonNull Reason reason) {
        this(reason, staticMessage(reason), null);
    }

    public LocalModelImportException(@NonNull Reason reason,
                                     @NonNull String message,
                                     @Nullable Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    @NonNull
    public Reason getReason() {
        return reason;
    }

    @NonNull
    private static String staticMessage(@NonNull Reason reason) {
        switch (reason) {
            case UNSUPPORTED_FORMAT:
                return "Only .litertlm model files are supported";
            case EMPTY_FILE:
                return "The selected model file is empty";
            case READ_FAILED:
                return "The selected model file could not be read";
            case STORAGE:
                return "Not enough storage to import the model";
            case CORRUPT:
                return "The imported file failed size or SHA-256 verification";
            case UNAVAILABLE:
                return "The local model manager is not available";
            case UNKNOWN:
            default:
                return "The model could not be imported";
        }
    }
}
