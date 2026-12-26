package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Outcome of reading one context source, richer than the plain
 * {@code null} signal of {@code AiContextSource#getContent()}. It separates
 * "nothing to share" from real failures (missing file, revoked SAF permission,
 * unreadable storage, changed document) so the assembly layer can report them
 * structurally without parsing strings or exceptions.
 */
public final class ContextReadResult {

    /** Why a read did or did not produce content. */
    public enum Status {
        OK,
        UNAVAILABLE,
        MISSING,
        NO_PERMISSION,
        UNREADABLE,
        CHANGED,
        EXCLUDED,
        UNSUPPORTED
    }

    private final Status status;
    @Nullable
    private final String content;

    private ContextReadResult(@NonNull Status status, @Nullable String content) {
        this.status = status;
        this.content = content;
    }

    @NonNull
    public static ContextReadResult ok(@NonNull String content) {
        return new ContextReadResult(Status.OK, content);
    }

    @NonNull
    public static ContextReadResult unavailable() {
        return new ContextReadResult(Status.UNAVAILABLE, null);
    }

    @NonNull
    public static ContextReadResult missing() {
        return new ContextReadResult(Status.MISSING, null);
    }

    @NonNull
    public static ContextReadResult noPermission() {
        return new ContextReadResult(Status.NO_PERMISSION, null);
    }

    @NonNull
    public static ContextReadResult unreadable() {
        return new ContextReadResult(Status.UNREADABLE, null);
    }

    @NonNull
    public static ContextReadResult changed() {
        return new ContextReadResult(Status.CHANGED, null);
    }

    @NonNull
    public static ContextReadResult excluded() {
        return new ContextReadResult(Status.EXCLUDED, null);
    }

    /** The file cannot be shared as text (binary, unknown or unsupported type). */
    @NonNull
    public static ContextReadResult unsupported() {
        return new ContextReadResult(Status.UNSUPPORTED, null);
    }

    @NonNull
    public Status getStatus() {
        return status;
    }

    /** Content when {@link Status#OK} (possibly empty); {@code null} otherwise. */
    @Nullable
    public String getContent() {
        return content;
    }

    public boolean isOk() {
        return status == Status.OK;
    }

    /**
     * Summary only — never contains the content, so accidental logging of a
     * result cannot leak file text or selections.
     */
    @NonNull
    @Override
    public String toString() {
        return "ContextReadResult{status=" + status
                + (content == null ? "" : ", contentLength=" + content.length())
                + "}";
    }
}
