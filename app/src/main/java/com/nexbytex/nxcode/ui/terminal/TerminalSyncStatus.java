package com.nexbytex.nxcode.ui.terminal;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** User-facing state of the workspace-to-terminal file sync. */
public final class TerminalSyncStatus {

    public enum Severity {
        INFO,
        WARNING,
        ERROR
    }

    private final String message;
    private final Severity severity;
    private final List<String> details;

    public TerminalSyncStatus(@NonNull String message, @NonNull Severity severity,
                              @NonNull List<String> details) {
        this.message = message;
        this.severity = severity;
        this.details = Collections.unmodifiableList(new ArrayList<>(details));
    }

    @NonNull
    public String getMessage() {
        return message;
    }

    @NonNull
    public Severity getSeverity() {
        return severity;
    }

    @NonNull
    public List<String> getDetails() {
        return details;
    }
}
