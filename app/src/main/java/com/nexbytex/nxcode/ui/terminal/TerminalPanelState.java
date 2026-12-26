package com.nexbytex.nxcode.ui.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.terminal.PtySession;

import java.util.Collections;
import java.util.List;

/** Immutable snapshot of the terminal panel: session list + active session. */
public final class TerminalPanelState {

    /** One row in the session picker. */
    public static final class SessionRow {
        private final String id;
        private final String title;
        private final PtySession.State state;
        private final int exitCode;
        @Nullable
        private final String errorMessage;
        private final boolean active;

        public SessionRow(@NonNull String id, @NonNull String title,
                          @NonNull PtySession.State state, int exitCode,
                          @Nullable String errorMessage, boolean active) {
            this.id = id;
            this.title = title;
            this.state = state;
            this.exitCode = exitCode;
            this.errorMessage = errorMessage;
            this.active = active;
        }

        @NonNull
        public String getId() {
            return id;
        }

        @NonNull
        public String getTitle() {
            return title;
        }

        @NonNull
        public PtySession.State getState() {
            return state;
        }

        public int getExitCode() {
            return exitCode;
        }

        @Nullable
        public String getErrorMessage() {
            return errorMessage;
        }

        public boolean isActive() {
            return active;
        }
    }

    private static final TerminalPanelState EMPTY =
            new TerminalPanelState(null, Collections.<SessionRow>emptyList());

    @Nullable
    private final String activeSessionId;
    private final List<SessionRow> sessions;

    public TerminalPanelState(@Nullable String activeSessionId,
                              @NonNull List<SessionRow> sessions) {
        this.activeSessionId = activeSessionId;
        this.sessions = Collections.unmodifiableList(sessions);
    }

    @NonNull
    public static TerminalPanelState empty() {
        return EMPTY;
    }

    @Nullable
    public String getActiveSessionId() {
        return activeSessionId;
    }

    @NonNull
    public List<SessionRow> getSessions() {
        return sessions;
    }

    @Nullable
    public SessionRow getActiveSession() {
        for (SessionRow row : sessions) {
            if (row.isActive()) {
                return row;
            }
        }
        return null;
    }
}
