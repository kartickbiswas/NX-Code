package com.nexbytex.nxcode.ui.terminal;

import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.terminal.PtySession;
import com.nexbytex.nxcode.terminal.TerminalService;
import com.nexbytex.nxcode.terminal.TerminalWorkspaceSync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bridges the application-scoped {@link TerminalService} to the interactive
 * terminal panel. The PTY session outlives the panel (service is app-scoped),
 * so switching tools or rotating keeps the shell running - the view model only
 * re-publishes state and re-binds listeners.
 */
public final class TerminalViewModel extends AndroidViewModel {

    /** Notified when the active emulator buffer changes (background thread). */
    public interface ScreenCallback {
        void onScreenChanged();
    }

    private final TerminalService service;
    private final AppSettings settings;
    private final MutableLiveData<TerminalPanelState> state =
            new MutableLiveData<>(TerminalPanelState.empty());
    private final MutableLiveData<TerminalSyncStatus> syncStatus = new MutableLiveData<>();

    private String workspaceId = "";
    private boolean initialized;
    private boolean sessionPending;
    private boolean cleared;
    private int workspaceGeneration;
    private int pendingSyncs;
    private int lastColumns = PtySession.DEFAULT_COLUMNS;
    private int lastRows = PtySession.DEFAULT_ROWS;
    @Nullable
    private ScreenCallback screenCallback;

    private final TerminalService.Listener listener = new TerminalService.Listener() {
        @Override
        public void onSessionsChanged() {
            publish();
        }

        @Override
        public void onOutputChanged(@NonNull String sessionId) {
            if (sessionId.equals(currentActiveId())) {
                ScreenCallback callback = screenCallback;
                if (callback != null) {
                    callback.onScreenChanged();
                }
            }
        }

        @Override
        public void onStateChanged(@NonNull String sessionId) {
            publish();
        }

        @Override
        public void onClipboardCopy(@NonNull String sessionId, @NonNull String text) {
            if (sessionId.equals(currentActiveId())) {
                copyToClipboard(text);
            }
        }

        @Override
        public void onPasteRequested(@NonNull String sessionId) {
            if (sessionId.equals(currentActiveId())) {
                pasteFromClipboard();
            }
        }
    };

    public TerminalViewModel(@NonNull Application application) {
        super(application);
        service = ((NxCodeApplication) application).getTerminalService();
        settings = AppSettings.persisted(application);
    }

    /**
     * Binds this view model to a workspace, creating the first interactive
     * session when none exists. Safe to call repeatedly (rotation, reattach).
     */
    public void initialize(@Nullable String workspaceIdOrNull, int columns, int rows) {
        if (columns > 0 && rows > 0) {
            lastColumns = columns;
            lastRows = rows;
        }
        String requested = workspaceIdOrNull == null ? "" : workspaceIdOrNull;
        if (!initialized) {
            initialized = true;
            workspaceId = requested;
            service.addListener(listener);
        } else if (!workspaceId.equals(requested)) {
            String previous = workspaceId;
            workspaceId = requested;
            workspaceGeneration++;
            sessionPending = false;
            if (!previous.isEmpty()) {
                // Flush terminal edits of the workspace we are leaving.
                service.syncWorkspaceAsync(previous);
            }
        }
        launchOrRefreshSession();
        publish();
    }

    /** Creates the first session only after the project mirror has been prepared. */
    private void launchOrRefreshSession() {
        PtySession active = service.resolveActivePtySession(workspaceId);
        if (active != null) {
            active.resize(lastColumns, lastRows);
            // The panel is being reattached (tool switch/rotation): pick up editor edits.
            requestSync(false, false);
            return;
        }
        if (sessionPending) {
            return;
        }
        sessionPending = true;
        requestSync(true, false);
    }

    private void requestSync(boolean createSessionAfter, boolean announceWhenUnchanged) {
        if (cleared) {
            return;
        }
        int generation = workspaceGeneration;
        String syncedWorkspace = workspaceId;
        pendingSyncs++;
        publishSync(new TerminalSyncStatus(text(R.string.terminal_sync_in_progress),
                TerminalSyncStatus.Severity.INFO, Collections.<String>emptyList()));
        service.syncWorkspaceAsync(workspaceId, result ->
                onSyncResult(result, syncedWorkspace, generation,
                        createSessionAfter, announceWhenUnchanged));
    }

    private void onSyncResult(@NonNull TerminalWorkspaceSync.Result result,
                              @NonNull String syncedWorkspace, int generation,
                              boolean createSessionAfter, boolean announceWhenUnchanged) {
        if (cleared) {
            return;
        }
        pendingSyncs = Math.max(0, pendingSyncs - 1);
        if (generation != workspaceGeneration || !workspaceId.equals(syncedWorkspace)) {
            if (pendingSyncs == 0) {
                publishSync(null);
            }
            return;
        }
        if (createSessionAfter) {
            sessionPending = false;
            PtySession active = service.resolveActivePtySession(workspaceId);
            if (active == null) {
                active = createSession();
            } else {
                active.resize(lastColumns, lastRows);
            }
            publish();
        }
        if (pendingSyncs > 0) {
            return;
        }
        publishSync(describe(result, announceWhenUnchanged));
    }

    private void publishSync(@Nullable TerminalSyncStatus status) {
        syncStatus.setValue(status);
    }

    @NonNull
    public LiveData<TerminalPanelState> getState() {
        return state;
    }

    /** Current workspace sync state; {@code null} hides the status strip. */
    @NonNull
    public LiveData<TerminalSyncStatus> getSyncStatus() {
        return syncStatus;
    }

    public void setScreenCallback(@Nullable ScreenCallback callback) {
        this.screenCallback = callback;
    }

    /** The view binds the renderer to this session; {@code null} before init. */
    @Nullable
    public PtySession getActiveSession() {
        return initialized ? service.resolveActivePtySession(workspaceId) : null;
    }

    /** Reports the panel size so newly created sessions start with it. */
    public void onViewSizeChanged(int columns, int rows) {
        if (columns <= 0 || rows <= 0) {
            return;
        }
        lastColumns = columns;
        lastRows = rows;
        PtySession active = getActiveSession();
        if (active != null) {
            active.resize(columns, rows);
        }
    }

    public void newSession() {
        if (service.resolveActivePtySession(workspaceId) == null) {
            launchOrRefreshSession();
        } else {
            createSession();
        }
        publish();
    }

    /** Creates a session with the persisted scrollback capacity and cursor defaults. */
    @NonNull
    private PtySession createSession() {
        PtySession session = service.createPtySession(workspaceId, lastColumns, lastRows,
                settings.terminalScrollbackRows());
        session.setCursorStyle(settings.terminalCursorStyle());
        session.setCursorBlinkingEnabled(settings.terminalCursorBlink());
        return session;
    }

    /** Explicit "Sync project files" action from the terminal menu. */
    public void syncNow() {
        if (cleared) {
            return;
        }
        boolean needsSession = service.resolveActivePtySession(workspaceId) == null;
        requestSync(needsSession, true);
    }

    /**
     * Flushes edits when the terminal panel is hidden (tool switch) instead of
     * destroyed. Only a live shell can have written to the mirror since the last run.
     */
    public void syncOnHidden() {
        if (!cleared && initialized && !workspaceId.isEmpty()
                && !service.getPtySessions(workspaceId).isEmpty()) {
            requestSync(false, false);
        }
    }

    public void selectSession(@NonNull String sessionId) {
        service.setActivePtySession(sessionId);
        publish();
    }

    public void closeSession(@NonNull String sessionId) {
        service.closePtySession(sessionId);
        publish();
    }

    public void closeActiveSession() {
        PtySession active = getActiveSession();
        if (active != null) {
            service.closePtySession(active.getId());
        }
        publish();
    }

    public void stopActiveSession() {
        PtySession active = getActiveSession();
        if (active != null) {
            service.stopPtySession(active.getId());
        }
    }

    public void clearActiveScreen() {
        PtySession active = getActiveSession();
        if (active != null) {
            service.clearPtyScreen(active.getId());
        }
    }

    public void resetActiveEmulator() {
        PtySession active = getActiveSession();
        if (active != null) {
            service.resetPtyEmulator(active.getId());
        }
    }


    /** Pastes clipboard text through the emulator (bracketed paste aware). */
    public void paste(@NonNull String text) {
        PtySession active = getActiveSession();
        if (active != null) {
            active.paste(text);
        }
    }

    private void copyToClipboard(@NonNull String text) {
        Context context = getApplication();
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("terminal", text));
        }
    }

    private void pasteFromClipboard() {
        Context context = getApplication();
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(context);
        if (text != null && text.length() > 0) {
            paste(text.toString());
        }
    }

    @Nullable
    private String currentActiveId() {
        PtySession active = getActiveSession();
        return active == null ? null : active.getId();
    }

    @Nullable
    private TerminalSyncStatus describe(@NonNull TerminalWorkspaceSync.Result result,
                                         boolean announceWhenUnchanged) {
        String message;
        TerminalSyncStatus.Severity severity;
        switch (result.getStatus()) {
            case NO_WORKSPACE:
                message = text(R.string.terminal_sync_no_workspace);
                severity = TerminalSyncStatus.Severity.WARNING;
                break;
            case STORAGE_MISSING:
                message = text(R.string.terminal_sync_storage_missing);
                severity = TerminalSyncStatus.Severity.ERROR;
                break;
            case STORAGE_PERMISSION:
                message = text(R.string.terminal_sync_storage_permission);
                severity = TerminalSyncStatus.Severity.ERROR;
                break;
            case STORAGE_ERROR:
                message = text(R.string.terminal_sync_provider_error);
                severity = TerminalSyncStatus.Severity.ERROR;
                break;
            case FAILED:
                message = text(R.string.terminal_sync_failed,
                        result.getError() == null
                                ? text(R.string.terminal_sync_unknown_error)
                                : result.getError());
                severity = TerminalSyncStatus.Severity.ERROR;
                break;
            case CONFLICTS:
                message = pluralText(R.plurals.terminal_sync_conflicts,
                        result.getConflicts(), result.getConflicts());
                severity = TerminalSyncStatus.Severity.WARNING;
                break;
            case NOT_CONFIGURED:
                return null;
            case SYNCED:
            default:
                if (result.changedCount() > 0) {
                    message = text(R.string.terminal_sync_complete,
                            result.getPulled(), result.getPushed(),
                            result.getDeletedFromMirror()
                                    + result.getDeletedFromWorkspace());
                    severity = TerminalSyncStatus.Severity.INFO;
                } else if (announceWhenUnchanged) {
                    message = text(R.string.terminal_sync_up_to_date);
                    severity = TerminalSyncStatus.Severity.INFO;
                } else {
                    return null;
                }
                break;
        }
        if (result.isScanIncomplete()) {
            message = message + " " + text(R.string.terminal_sync_scan_incomplete);
            if (severity == TerminalSyncStatus.Severity.INFO) {
                severity = TerminalSyncStatus.Severity.WARNING;
            }
        }
        if (result.getSkipped() > 0) {
            message = message + " " + pluralText(R.plurals.terminal_sync_skipped,
                    result.getSkipped(), result.getSkipped());
            if (severity == TerminalSyncStatus.Severity.INFO) {
                severity = TerminalSyncStatus.Severity.WARNING;
            }
        }
        if (result.getRecovered() > 0) {
            message = message + " " + pluralText(R.plurals.terminal_sync_recovered,
                    result.getRecovered(), result.getRecovered());
        }
        return new TerminalSyncStatus(message, severity, result.getProblems());
    }

    @NonNull
    private String text(int resourceId, Object... arguments) {
        return getApplication().getString(resourceId, arguments);
    }

    @NonNull
    private String pluralText(int resourceId, int quantity, Object... arguments) {
        return getApplication().getResources()
                .getQuantityString(resourceId, quantity, arguments);
    }

    private void publish() {
        PtySession active = initialized ? service.resolveActivePtySession(workspaceId) : null;
        List<PtySession> sessions = initialized
                ? service.getPtySessions(workspaceId)
                : Collections.<PtySession>emptyList();
        List<TerminalPanelState.SessionRow> rows = new ArrayList<>(sessions.size());
        for (PtySession session : sessions) {
            rows.add(new TerminalPanelState.SessionRow(
                    session.getId(),
                    session.getTitle(),
                    session.getState(),
                    session.getExitCode(),
                    session.getErrorMessage(),
                    active != null && session.getId().equals(active.getId())));
        }
        state.postValue(new TerminalPanelState(
                active == null ? null : active.getId(), rows));
    }

    @Override
    protected void onCleared() {
        cleared = true;
        if (initialized) {
            service.removeListener(listener);
            if (!workspaceId.isEmpty() && !service.getPtySessions(workspaceId).isEmpty()) {
                // Leaving the terminal tool/IDE must not strand mirror-only edits.
                service.syncWorkspaceAsync(workspaceId);
            }
        }
        screenCallback = null;
    }
}
