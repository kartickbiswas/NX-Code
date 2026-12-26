package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Outcome of reading one picked document. Text is present only when the file
 * was read and decoded successfully; every failure has its own status so the
 * UI can explain it precisely instead of calling everything "unsupported".
 *
 * <p>{@link #toString()} never contains the text, so logging a result cannot
 * leak document contents.</p>
 */
public final class DocumentReadResult {

    /** Why a document read did or did not produce text. */
    public enum Status {
        OK,
        EMPTY,
        TOO_LARGE,
        BINARY,
        UNSUPPORTED_ENCODING,
        UNREADABLE,
        NO_PERMISSION,
        MISSING,
        EXCLUDED
    }

    private final Status status;
    @Nullable
    private final String text;

    private DocumentReadResult(@NonNull Status status, @Nullable String text) {
        this.status = status;
        this.text = text;
    }

    @NonNull
    public static DocumentReadResult ok(@NonNull String text) {
        return new DocumentReadResult(Status.OK, text);
    }

    @NonNull
    public static DocumentReadResult empty() {
        return new DocumentReadResult(Status.EMPTY, null);
    }

    @NonNull
    public static DocumentReadResult tooLarge() {
        return new DocumentReadResult(Status.TOO_LARGE, null);
    }

    @NonNull
    public static DocumentReadResult binary() {
        return new DocumentReadResult(Status.BINARY, null);
    }

    @NonNull
    public static DocumentReadResult unsupportedEncoding() {
        return new DocumentReadResult(Status.UNSUPPORTED_ENCODING, null);
    }

    @NonNull
    public static DocumentReadResult unreadable() {
        return new DocumentReadResult(Status.UNREADABLE, null);
    }

    @NonNull
    public static DocumentReadResult noPermission() {
        return new DocumentReadResult(Status.NO_PERMISSION, null);
    }

    @NonNull
    public static DocumentReadResult missing() {
        return new DocumentReadResult(Status.MISSING, null);
    }

    @NonNull
    public static DocumentReadResult excluded() {
        return new DocumentReadResult(Status.EXCLUDED, null);
    }

    @NonNull
    public Status getStatus() {
        return status;
    }

    public boolean isOk() {
        return status == Status.OK;
    }

    /** Decoded text when {@link Status#OK}; {@code null} otherwise. */
    @Nullable
    public String getText() {
        return text;
    }

    /** Summary only — never the content. */
    @NonNull
    @Override
    public String toString() {
        return "DocumentReadResult{status=" + status
                + (text == null ? "" : ", chars=" + text.length()) + "}";
    }
}
