package com.nexbytex.nxcode.ui.run;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

/**
 * The runnable outcome for the current editor context: either a preview-able target with
 * the entry file to open, or an explicit reason Run cannot proceed.
 *
 * <p>Only {@link Kind#WEBSITE} and {@link Kind#HTML_FILE} are runnable; every other kind
 * carries the user-facing message that explains why, so the UI never presents an
 * unsupported project type as runnable.
 */
public final class RunTarget {

    /** What Run can do for the active project + file. */
    public enum Kind {
        /** Website project: preview the site entry point from the workspace root. */
        WEBSITE,
        /** A single local HTML file previewable in place (blank/unknown projects). */
        HTML_FILE,
        /** Node.js project — no Node.js runtime exists on this device. */
        UNSUPPORTED_NODEJS,
        /** Python project — no Python runtime exists on this device. */
        UNSUPPORTED_PYTHON,
        /** Android project — no build/install pipeline exists. */
        UNSUPPORTED_ANDROID,
        /** Nothing to run for this workspace and file. */
        NO_TARGET
    }

    private final Kind kind;
    @StringRes
    private final int messageRes;
    @Nullable
    private final String entryPath;

    private RunTarget(@NonNull Kind kind, @StringRes int messageRes,
                      @Nullable String entryPath) {
        this.kind = kind;
        this.messageRes = messageRes;
        this.entryPath = entryPath;
    }

    /** A runnable target. {@code entryPath} is {@code null} when discovery is deferred. */
    @NonNull
    public static RunTarget runnable(@NonNull Kind kind, @Nullable String entryPath) {
        return new RunTarget(kind, 0, entryPath);
    }

    /** A context Run cannot execute, with the message explaining it. */
    @NonNull
    public static RunTarget unrunnable(@NonNull Kind kind, @StringRes int messageRes) {
        return new RunTarget(kind, messageRes, null);
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    /** Why Run is unavailable, or 0 for a runnable target. */
    @StringRes
    public int getMessageRes() {
        return messageRes;
    }

    /** Entry file for {@link Kind#WEBSITE} (configured, discovery later) or {@link Kind#HTML_FILE}. */
    @Nullable
    public String getEntryPath() {
        return entryPath;
    }

    /** True when a genuine supported action exists for this context. */
    public boolean isRunnable() {
        return kind == Kind.WEBSITE || kind == Kind.HTML_FILE;
    }
}
