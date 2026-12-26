package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * One terminal session: output scrollback, command history, process state and the
 * workspace-aware working directory it executes in. All mutation is synchronized
 * because output arrives from reader threads while the UI reads snapshots.
 */
public final class TerminalSession {

    public interface Listener {
        void onOutputChanged(@NonNull TerminalSession session);

        void onStateChanged(@NonNull TerminalSession session);
    }

    static final int MAX_LINES = 3000;
    static final int MAX_SCROLLBACK_CHARS = 512 * 1024;
    static final int MAX_HISTORY = 50;

    private final String id;
    private final String name;
    private final String workspaceId;
    private final File workingDirectory;
    private final List<TerminalLine> lines = new ArrayList<>();
    private final Deque<String> history = new ArrayDeque<>();
    private final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    private ProcessState state = ProcessState.IDLE;
    private Integer lastExitCode;

    private int scrollbackChars;

    public TerminalSession(@NonNull String id, @NonNull String name,
                           @NonNull String workspaceId, @NonNull File workingDirectory) {
        this.id = id;
        this.name = name;
        this.workspaceId = workspaceId;
        this.workingDirectory = workingDirectory;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getWorkspaceId() {
        return workspaceId;
    }

    @NonNull
    public File getWorkingDirectory() {
        return workingDirectory;
    }

    @NonNull
    public synchronized ProcessState getState() {
        return state;
    }

    public synchronized boolean isRunning() {
        return state == ProcessState.RUNNING;
    }

    @NonNull
    public synchronized Integer getLastExitCode() {
        return lastExitCode == null ? -1 : lastExitCode;
    }

    public synchronized boolean hasExitCode() {
        return lastExitCode != null;
    }

    /** Attempts to move the session into {@link ProcessState#RUNNING}. */
    public synchronized boolean tryMarkRunning() {
        if (state == ProcessState.RUNNING) {
            return false;
        }
        state = ProcessState.RUNNING;
        lastExitCode = null;
        notifyStateChanged();
        return true;
    }

    public synchronized void markFinished(@NonNull ProcessState finishedState, int exitCode) {
        if (finishedState == ProcessState.RUNNING) {
            throw new IllegalArgumentException("finishedState must not be RUNNING");
        }
        state = finishedState;
        lastExitCode = exitCode;
        notifyStateChanged();
    }

    public void appendLine(@NonNull TerminalLine.Kind kind, @NonNull String text) {
        synchronized (this) {
            lines.add(new TerminalLine(kind, text));
            scrollbackChars += text.length() + 1;
            trimIfNeeded();
        }
        notifyOutputChanged();
    }

    public void appendSystemLine(@NonNull String text) {
        appendLine(TerminalLine.Kind.SYSTEM, text);
    }

    @NonNull
    public synchronized List<TerminalLine> getLinesSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(lines));
    }

    public synchronized int getLineCount() {
        return lines.size();
    }

    public synchronized void clearOutput() {
        lines.clear();
        scrollbackChars = 0;
        notifyOutputChanged();
    }

    public synchronized void addHistory(@NonNull String command) {
        if (command.isEmpty()) {
            return;
        }
        history.addLast(command);
        while (history.size() > MAX_HISTORY) {
            history.removeFirst();
        }
    }

    /** Most recent command first. */
    @NonNull
    public synchronized List<String> getRecentHistory() {
        List<String> result = new ArrayList<>(history.size());
        for (String command : history) {
            result.add(0, command);
        }
        return result;
    }

    public synchronized boolean isHistoryEmpty() {
        return history.isEmpty();
    }

    public void addListener(@NonNull Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    private void trimIfNeeded() {
        boolean trimmed = false;
        while (lines.size() > MAX_LINES) {
            scrollbackChars -= lines.get(0).getText().length() + 1;
            lines.remove(0);
            trimmed = true;
        }
        while (scrollbackChars > MAX_SCROLLBACK_CHARS && lines.size() > 1) {
            scrollbackChars -= lines.get(0).getText().length() + 1;
            lines.remove(0);
            trimmed = true;
        }
        if (trimmed && lines.isEmpty()) {
            scrollbackChars = 0;
        }
    }

    private void notifyOutputChanged() {
        for (Listener listener : listeners) {
            listener.onOutputChanged(this);
        }
    }

    private void notifyStateChanged() {
        for (Listener listener : listeners) {
            listener.onStateChanged(this);
        }
    }
}
