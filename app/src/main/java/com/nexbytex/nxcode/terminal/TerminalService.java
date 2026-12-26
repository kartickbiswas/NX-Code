package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.terminal.pty.NativePtyProcess;
import com.nexbytex.nxcode.terminal.pty.PtyProcess;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Owns terminal sessions and real process execution. This is the single entry
 * point for running shell commands: the UI and (eventually) the AI agent both go
 * through {@link #execute(String, String, CommandSource)} so process control,
 * permissions and session bookkeeping stay in one place.
 *
 * <p>Android notes: subprocesses share the app UID and can only access app-private
 * storage (scoped storage). There is no desktop-style root shell; commands are
 * whatever the system shell provides ({@code sh} + toybox applets).</p>
 */
public final class TerminalService {

    public interface Listener {
        void onSessionsChanged();

        void onOutputChanged(@NonNull String sessionId);

        void onStateChanged(@NonNull String sessionId);

        /** OSC 52 clipboard write coming from an interactive session. */
        default void onClipboardCopy(@NonNull String sessionId, @NonNull String text) {
        }

        /** An interactive session asked the UI to paste clipboard text. */
        default void onPasteRequested(@NonNull String sessionId) {
        }
    }

    /** Completion callback for workspace mirror syncs, delivered on the emulator executor. */
    public interface WorkspaceSyncCallback {
        void onComplete(@NonNull TerminalWorkspaceSync.Result result);
    }

    private final Object lock = new Object();
    private final File baseDir;
    private final LocalShellExecutor shellExecutor;
    private final TerminalPermissionPolicy policy;
    private final TerminalTextProvider texts;
    private final ExecutorService commandPool;
    private final ScheduledExecutorService processControlPool;
    /** Runs PTY emulation on a single thread (main thread in the app). */
    private final Executor emulatorDispatch;
    /** Optional SAF mirror bridge; null keeps the terminal purely app-private (tests). */
    @Nullable
    private final TerminalWorkspaceSync workspaceSync;

    private volatile boolean shuttingDown;

    private final List<TerminalSession> sessions = new ArrayList<>();
    private final List<PtySession> ptySessions = new ArrayList<>();
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final java.util.Map<String, Process> runningProcesses = new HashSetMap();
    private final Set<String> interruptFlags = new HashSet<>();

    private int nextSessionSequence = 1;
    private int nextSessionNumber = 1;
    private String activeSessionId;
    private String activePtySessionId;

    private final TerminalSession.Listener relayListener = new TerminalSession.Listener() {
        @Override
        public void onOutputChanged(@NonNull TerminalSession session) {
            notifyOutputChanged(session.getId());
        }

        @Override
        public void onStateChanged(@NonNull TerminalSession session) {
            notifyStateChanged(session.getId());
        }
    };

    private final PtySession.Listener ptyRelay = new PtySession.Listener() {
        @Override
        public void onScreenChanged(@NonNull PtySession session) {
            notifyOutputChanged(session.getId());
        }

        @Override
        public void onStateChanged(@NonNull PtySession session) {
            notifyStateChanged(session.getId());
        }

        @Override
        public void onClipboardCopy(@NonNull PtySession session, @NonNull String text) {
            String sessionId = session.getId();
            for (Listener listener : listeners) {
                listener.onClipboardCopy(sessionId, text);
            }
        }

        @Override
        public void onPasteRequested(@NonNull PtySession session) {
            String sessionId = session.getId();
            for (Listener listener : listeners) {
                listener.onPasteRequested(sessionId);
            }
        }
    };

    public TerminalService(@NonNull File baseDir, @NonNull LocalShellExecutor shellExecutor,
                           @NonNull TerminalPermissionPolicy policy,
                           @NonNull TerminalTextProvider texts,
                           @NonNull Executor emulatorDispatch) {
        this(baseDir, shellExecutor, policy, texts, emulatorDispatch, null);
    }

    public TerminalService(@NonNull File baseDir, @NonNull LocalShellExecutor shellExecutor,
                           @NonNull TerminalPermissionPolicy policy,
                           @NonNull TerminalTextProvider texts,
                           @NonNull Executor emulatorDispatch,
                           @Nullable TerminalWorkspaceSync workspaceSync) {
        this.baseDir = baseDir;
        this.shellExecutor = shellExecutor;
        this.policy = policy;
        this.texts = texts;
        this.emulatorDispatch = emulatorDispatch;
        this.workspaceSync = workspaceSync;
        this.commandPool = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "nx-terminal-command");
            thread.setDaemon(true);
            return thread;
        });
        this.processControlPool = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nx-terminal-control");
            thread.setDaemon(true);
            return thread;
        });
    }

    @NonNull
    public TerminalSession createSession(@NonNull String workspaceId) {
        TerminalSession session;
        synchronized (lock) {
            String id = "term-" + nextSessionSequence++;
            String name = "Terminal " + nextSessionNumber++;
            File cwd = workspaceDirectory(workspaceId);
            session = new TerminalSession(id, name, workspaceId, cwd);
            sessions.add(session);
            activeSessionId = id;
        }
        session.addListener(relayListener);
        session.appendSystemLine(texts.bannerTitle);
        session.appendSystemLine(String.format(texts.cwdLineFormat,
                session.getWorkingDirectory().getAbsolutePath()));
        notifySessionsChanged();
        return session;
    }

    @NonNull
    public List<TerminalSession> getSessions(@NonNull String workspaceId) {
        synchronized (lock) {
            List<TerminalSession> result = new ArrayList<>();
            for (TerminalSession session : sessions) {
                if (session.getWorkspaceId().equals(workspaceId)) {
                    result.add(session);
                }
            }
            return result;
        }
    }

    /**
     * Returns the active session for the workspace, falling back to the first
     * session of that workspace (and making it active). Returns {@code null} when
     * the workspace has no sessions.
     */
    @Nullable
    public TerminalSession resolveActiveSession(@NonNull String workspaceId) {
        synchronized (lock) {
            TerminalSession active = findById(activeSessionId);
            if (active != null && active.getWorkspaceId().equals(workspaceId)) {
                return active;
            }
            for (TerminalSession session : sessions) {
                if (session.getWorkspaceId().equals(workspaceId)) {
                    activeSessionId = session.getId();
                    return session;
                }
            }
            return null;
        }
    }

    public void setActiveSession(@NonNull String sessionId) {
        synchronized (lock) {
            if (findById(sessionId) != null) {
                activeSessionId = sessionId;
            }
        }
    }

    public void closeSession(@NonNull String sessionId) {
        Process process;
        synchronized (lock) {
            TerminalSession session = findById(sessionId);
            if (session == null) {
                return;
            }
            sessions.remove(session);
            interruptFlags.remove(sessionId);
            process = runningProcesses.remove(sessionId);
            if (sessionId.equals(activeSessionId)) {
                activeSessionId = null;
            }
        }
        destroyQuietly(process);
        notifySessionsChanged();
    }

    public void closeAllSessions() {
        List<TerminalSession> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(sessions);
        }
        for (TerminalSession session : snapshot) {
            closeSession(session.getId());
        }
    }

    // ------------------------------------------------------- interactive (PTY)

    /**
     * Starts an interactive shell session attached to a real pseudoterminal in
     * the workspace directory. On failure a session in {@link PtySession.State#FAILED}
     * state is returned so the UI can explain what went wrong instead of crashing.
     */
    @NonNull
    public PtySession createPtySession(@NonNull String workspaceId, int columns, int rows) {
        return createPtySession(workspaceId, columns, rows, PtySession.TRANSCRIPT_ROWS);
    }

    /**
     * @param transcriptRows scrollback capacity for the new session. Existing sessions
     *                       are never re-created or trimmed by a preference change.
     */
    @NonNull
    public PtySession createPtySession(@NonNull String workspaceId, int columns, int rows,
                                       int transcriptRows) {
        String id;
        String name;
        File cwd;
        synchronized (lock) {
            id = "pty-" + nextSessionSequence++;
            name = "Terminal " + nextSessionNumber++;
            cwd = workspaceDirectory(workspaceId);
            activePtySessionId = id;
        }
        PtySession session;
        PtyProcess process;
        try {
            process = NativePtyProcess.start(cwd, new File(baseDir, "tmp"), rows, columns);
        } catch (IOException | UnsatisfiedLinkError | SecurityException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            session = new PtySession(id, name, workspaceId, cwd,
                    String.format(texts.shellStartFailedFormat, reason), emulatorDispatch,
                    transcriptRows);
            synchronized (lock) {
                ptySessions.add(session);
            }
            notifySessionsChanged();
            return session;
        }
        session = new PtySession(id, name, workspaceId, cwd, process, columns, rows,
                emulatorDispatch, null, transcriptRows);
        session.addListener(ptyRelay);
        synchronized (lock) {
            ptySessions.add(session);
        }
        session.startThreads();
        notifySessionsChanged();
        return session;
    }

    @NonNull
    public List<PtySession> getPtySessions(@NonNull String workspaceId) {
        synchronized (lock) {
            List<PtySession> result = new ArrayList<>();
            for (PtySession session : ptySessions) {
                if (session.getWorkspaceId().equals(workspaceId)) {
                    result.add(session);
                }
            }
            return result;
        }
    }

    /** All interactive sessions (any workspace) - used by shutdown and tests. */
    @NonNull
    public List<PtySession> getAllPtySessions() {
        synchronized (lock) {
            return new ArrayList<>(ptySessions);
        }
    }

    @Nullable
    public PtySession getPtySession(@NonNull String sessionId) {
        synchronized (lock) {
            for (PtySession session : ptySessions) {
                if (session.getId().equals(sessionId)) {
                    return session;
                }
            }
            return null;
        }
    }

    /**
     * Active interactive session for the workspace, falling back to the first
     * session of that workspace (and making it active). Never returns a session
     * that belongs to a different workspace.
     */
    @Nullable
    public PtySession resolveActivePtySession(@NonNull String workspaceId) {
        synchronized (lock) {
            PtySession active = findPtyById(activePtySessionId);
            if (active != null && active.getWorkspaceId().equals(workspaceId)) {
                return active;
            }
            for (PtySession session : ptySessions) {
                if (session.getWorkspaceId().equals(workspaceId)) {
                    activePtySessionId = session.getId();
                    return session;
                }
            }
            return null;
        }
    }

    public void setActivePtySession(@NonNull String sessionId) {
        synchronized (lock) {
            if (findPtyById(sessionId) != null) {
                activePtySessionId = sessionId;
            }
        }
    }

    /** Sends raw bytes to the interactive shell's stdin. */
    public boolean writePtyInput(@NonNull String sessionId, @NonNull byte[] data,
                                 int offset, int count) {
        PtySession session = getPtySession(sessionId);
        if (session == null) {
            return false;
        }
        session.writeInput(data, offset, count);
        return true;
    }

    /** Resizes emulator + child PTY (window size / keyboard visibility). */
    public boolean resizePtySession(@NonNull String sessionId, int columns, int rows) {
        PtySession session = getPtySession(sessionId);
        if (session == null) {
            return false;
        }
        session.resize(columns, rows);
        return true;
    }

    /** Clears scrollback and repaints; the shell keeps running. */
    public boolean clearPtyScreen(@NonNull String sessionId) {
        PtySession session = getPtySession(sessionId);
        if (session == null) {
            return false;
        }
        session.clearScreen();
        return true;
    }

    /** Resets emulator state (modes, cursor, screen) without restarting the shell. */
    public boolean resetPtyEmulator(@NonNull String sessionId) {
        PtySession session = getPtySession(sessionId);
        if (session == null) {
            return false;
        }
        session.resetEmulator();
        return true;
    }

    /** Hangs up the interactive shell (SIGHUP); exit is recorded asynchronously. */
    @NonNull
    public ExecutionResult stopPtySession(@NonNull String sessionId) {
        PtySession session = getPtySession(sessionId);
        if (session == null) {
            return ExecutionResult.REJECTED_NO_SESSION;
        }
        if (!session.isRunning()) {
            return ExecutionResult.REJECTED_NOT_RUNNING;
        }
        session.stop();
        return ExecutionResult.STOP_REQUESTED;
    }

    /** Stops the shell, releases the PTY and forgets the session. */
    public void closePtySession(@NonNull String sessionId) {
        PtySession session;
        String workspaceId;
        boolean syncNeeded;
        synchronized (lock) {
            session = findPtyById(sessionId);
            if (session == null) {
                return;
            }
            ptySessions.remove(session);
            workspaceId = session.getWorkspaceId();
            syncNeeded = !hasPtySessionsLocked(workspaceId);
            if (sessionId.equals(activePtySessionId)) {
                activePtySessionId = null;
            }
        }
        session.removeListener(ptyRelay);
        session.close();
        notifySessionsChanged();
        if (syncNeeded && !shuttingDown) {
            // Last shell for this workspace: flush terminal edits back to SAF.
            syncWorkspaceAsync(workspaceId);
        }
    }

    public void closeAllPtySessions() {
        List<PtySession> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(ptySessions);
        }
        for (PtySession session : snapshot) {
            closePtySession(session.getId());
        }
    }

    /**
     * Synchronizes the terminal's real working directory with the SAF workspace.
     * The sync reads and writes files on a background thread; the optional callback
     * is delivered on the emulator executor (the main thread in the app).
     */
    public void syncWorkspaceAsync(@NonNull String workspaceId) {
        syncWorkspaceAsync(workspaceId, null);
    }

    /** @see #syncWorkspaceAsync(String) */
    public void syncWorkspaceAsync(@NonNull String workspaceId,
                                   @Nullable WorkspaceSyncCallback callback) {
        TerminalWorkspaceSync sync = workspaceSync;
        if (sync == null || shuttingDown) {
            if (callback != null) {
                callback.onComplete(TerminalWorkspaceSync.Result.notConfigured());
            }
            return;
        }
        sync.synchronizeAsync(workspaceId, result -> {
            if (callback == null) {
                return;
            }
            try {
                emulatorDispatch.execute(() -> callback.onComplete(result));
            } catch (RuntimeException ignored) {
                // Executor unavailable (shutdown); the result no longer has a UI.
            }
        });
    }

    @NonNull
    public ExecutionResult execute(@NonNull String sessionId, @Nullable String command,
                                   @NonNull CommandSource source) {
        TerminalSession session;
        String trimmed = command == null ? "" : command.trim();
        synchronized (lock) {
            session = findById(sessionId);
        }
        if (session == null) {
            return ExecutionResult.REJECTED_NO_SESSION;
        }
        if (trimmed.isEmpty()) {
            return ExecutionResult.REJECTED_EMPTY;
        }
        String denial = policy.denyReason(trimmed, source);
        if (denial != null) {
            session.appendSystemLine(String.format(texts.blockedMessageFormat, denial));
            return ExecutionResult.REJECTED_POLICY;
        }
        if (!session.tryMarkRunning()) {
            session.appendSystemLine(texts.alreadyRunningMessage);
            return ExecutionResult.REJECTED_ALREADY_RUNNING;
        }
        session.appendLine(TerminalLine.Kind.COMMAND, "$ " + trimmed);
        session.addHistory(trimmed);
        String id = session.getId();
        commandPool.execute(() -> runCommand(id, trimmed));
        return ExecutionResult.STARTED;
    }

    // ------------------------------------------------------- Agent command API

    /** Cap for captured stdout/stderr so a chatty command cannot exhaust memory. */
    private static final int MAX_CAPTURE_BYTES = 256 * 1024;

    /**
     * Runs one command inside a workspace and captures status, exit code and
     * output. Blocking - call from a background thread, or use
     * {@link #executeCommandAsync(CommandRequest)}.
     *
     * <p>This is the prepared entry point for the future AI Agent: workspace
     * scope, permission policy, environment and timeout are enforced here.</p>
     */
    @NonNull
    public CommandResult executeCommand(@NonNull CommandRequest request) {
        String command = request.getCommand() == null ? "" : request.getCommand().trim();
        if (command.isEmpty()) {
            return CommandResult.invalidRequest();
        }
        String denial = policy.denyReason(command, request.getSource());
        if (denial != null) {
            return CommandResult.policyDenied(denial);
        }
        File workspaceDir = TerminalWorkspacePaths.mirrorDirectory(
                baseDir, request.getWorkspaceId());
        File cwd = request.getWorkingDirectory() != null
                ? request.getWorkingDirectory()
                : workspaceDir;
        if (!isWithinDirectory(workspaceDir, cwd)) {
            return CommandResult.invalidScope(
                    "working directory must be inside the workspace");
        }
        if (!cwd.isDirectory() && !cwd.mkdirs()) {
            return CommandResult.startFailed(
                    "working directory unavailable: " + cwd.getAbsolutePath());
        }
        Process process;
        try {
            process = shellExecutor.launch(cwd, command, request.getEnvironment());
        } catch (IOException e) {
            String message = e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage();
            return CommandResult.startFailed(message);
        }
        Future<String> outFuture = submitCapture(process.getInputStream());
        Future<String> errFuture = submitCapture(process.getErrorStream());
        if (outFuture == null || errFuture == null) {
            process.destroy();
            return CommandResult.cancelled("", "");
        }
        long timeout = request.getTimeoutMillis();
        try {
            boolean finished;
            if (timeout > 0) {
                finished = process.waitFor(timeout, TimeUnit.MILLISECONDS);
            } else {
                process.waitFor();
                finished = true;
            }
            if (!finished) {
                process.destroy();
                process.destroyForcibly();
                return CommandResult.timedOut(awaitCapture(outFuture), awaitCapture(errFuture));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
            process.destroyForcibly();
            return CommandResult.cancelled(awaitCapture(outFuture), awaitCapture(errFuture));
        }
        int exitCode = process.exitValue();
        return CommandResult.completed(exitCode, awaitCapture(outFuture), awaitCapture(errFuture));
    }

    /** Runs {@link #executeCommand(CommandRequest)} on the command pool. */
    @NonNull
    public Future<CommandResult> executeCommandAsync(@NonNull CommandRequest request) {
        return commandPool.submit(() -> executeCommand(request));
    }

    @Nullable
    private Future<String> submitCapture(@NonNull InputStream stream) {
        try {
            return commandPool.submit(() -> readCapped(stream));
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    @NonNull
    private String awaitCapture(@NonNull Future<String> future) {
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            return "";
        }
    }

    @NonNull
    private static String readCapped(@NonNull InputStream stream) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        try {
            int read;
            while ((read = stream.read(chunk)) != -1) {
                int allowed = Math.min(read, MAX_CAPTURE_BYTES - buffer.size());
                if (allowed > 0) {
                    buffer.write(chunk, 0, allowed);
                }
                // Keep draining beyond the cap so the child never blocks on a full pipe.
            }
        } catch (IOException ignored) {
            // Stream closed when the process ends.
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static boolean isWithinDirectory(@NonNull File dir, @NonNull File candidate) {
        try {
            String parent = dir.getCanonicalPath();
            String child = candidate.getCanonicalPath();
            return child.equals(parent) || child.startsWith(parent + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    @NonNull
    public ExecutionResult stop(@NonNull String sessionId) {
        TerminalSession session;
        Process process;
        synchronized (lock) {
            session = findById(sessionId);
            if (session == null) {
                return ExecutionResult.REJECTED_NO_SESSION;
            }
            if (!session.isRunning()) {
                return ExecutionResult.REJECTED_NOT_RUNNING;
            }
            interruptFlags.add(sessionId);
            process = runningProcesses.get(sessionId);
        }
        if (process != null) {
            process.destroy();
            scheduleForcibleDestroy(process);
        }
        return ExecutionResult.STOP_REQUESTED;
    }

    public void clearOutput(@NonNull String sessionId) {
        TerminalSession session;
        synchronized (lock) {
            session = findById(sessionId);
        }
        if (session != null) {
            session.clearOutput();
        }
    }

    public void addListener(@NonNull Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public void shutdown() {
        shuttingDown = true;
        closeAllPtySessions();
        closeAllSessions();
        if (workspaceSync != null) {
            workspaceSync.shutdown();
        }
        commandPool.shutdownNow();
        processControlPool.shutdownNow();
    }

    private void runCommand(@NonNull String sessionId, @NonNull String command) {
        TerminalSession session;
        synchronized (lock) {
            session = findById(sessionId);
        }
        if (session == null) {
            return;
        }
        File cwd = session.getWorkingDirectory();
        if (!cwd.isDirectory() && !cwd.mkdirs()) {
            session.appendSystemLine(String.format(texts.startFailedFormat,
                    "working directory unavailable: " + cwd.getAbsolutePath()));
            session.markFinished(ProcessState.FAILED, -1);
            return;
        }
        Process process;
        try {
            process = shellExecutor.launch(cwd, command);
        } catch (IOException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            session.appendSystemLine(String.format(texts.startFailedFormat, message));
            session.markFinished(ProcessState.FAILED, -1);
            return;
        }

        boolean stopRequested;
        synchronized (lock) {
            runningProcesses.put(sessionId, process);
            stopRequested = interruptFlags.contains(sessionId);
        }
        if (stopRequested) {
            process.destroy();
        }

        Future<?> stdoutFuture = null;
        Future<?> stderrFuture = null;
        try {
            stdoutFuture = commandPool.submit(
                    () -> pump(process.getInputStream(), TerminalLine.Kind.STDOUT, session));
            stderrFuture = commandPool.submit(
                    () -> pump(process.getErrorStream(), TerminalLine.Kind.STDERR, session));
        } catch (RejectedExecutionException rejected) {
            process.destroy();
            awaitQuietly(stdoutFuture);
            awaitQuietly(stderrFuture);
            session.markFinished(ProcessState.INTERRUPTED, -1);
            return;
        }

        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            exitCode = -1;
        }
        boolean interrupted;
        synchronized (lock) {
            interrupted = interruptFlags.remove(sessionId);
            runningProcesses.remove(sessionId);
        }
        awaitQuietly(stdoutFuture);
        awaitQuietly(stderrFuture);

        if (interrupted) {
            session.appendSystemLine(texts.interruptedMarker);
            session.markFinished(ProcessState.INTERRUPTED, exitCode);
        } else if (exitCode == 0) {
            session.markFinished(ProcessState.COMPLETED, 0);
        } else {
            session.appendSystemLine(String.format(texts.exitCodeFormat, exitCode));
            session.markFinished(ProcessState.FAILED, exitCode);
        }
    }

    private void pump(@NonNull java.io.InputStream stream,
                      @NonNull TerminalLine.Kind kind,
                      @NonNull TerminalSession session) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                session.appendLine(kind, line);
            }
        } catch (IOException ignored) {
            // Stream closed when the process ends or is destroyed.
        }
    }

    private void awaitQuietly(@Nullable Future<?> future) {
        if (future == null) {
            return;
        }
        try {
            future.get(3, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Reader may be interrupted when the process is force-killed.
        }
    }

    private void scheduleForcibleDestroy(@NonNull Process process) {
        try {
            processControlPool.schedule(() -> {
                try {
                    if (process.isAlive()) {
                        process.destroyForcibly();
                    }
                } catch (Throwable ignored) {
                    // Best effort.
                }
            }, 2, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
            // Pool may be shutting down.
        }
    }

    private void destroyQuietly(@Nullable Process process) {
        if (process == null) {
            return;
        }
        process.destroy();
        scheduleForcibleDestroy(process);
    }

    @Nullable
    private TerminalSession findById(@Nullable String sessionId) {
        if (sessionId == null) {
            return null;
        }
        for (TerminalSession session : sessions) {
            if (session.getId().equals(sessionId)) {
                return session;
            }
        }
        return null;
    }

    @Nullable
    private PtySession findPtyById(@Nullable String sessionId) {
        if (sessionId == null) {
            return null;
        }
        for (PtySession session : ptySessions) {
            if (session.getId().equals(sessionId)) {
                return session;
            }
        }
        return null;
    }

    private void notifySessionsChanged() {
        for (Listener listener : listeners) {
            listener.onSessionsChanged();
        }
    }

    private void notifyOutputChanged(@NonNull String sessionId) {
        for (Listener listener : listeners) {
            listener.onOutputChanged(sessionId);
        }
    }

    private void notifyStateChanged(@NonNull String sessionId) {
        for (Listener listener : listeners) {
            listener.onStateChanged(sessionId);
        }
    }

    @NonNull
    private File workspaceDirectory(@NonNull String workspaceId) {
        File directory = TerminalWorkspacePaths.mirrorDirectory(baseDir, workspaceId);
        // noinspection ResultOfMethodCallIgnored
        directory.mkdirs();
        return directory;
    }

    private boolean hasPtySessionsLocked(@NonNull String workspaceId) {
        for (PtySession session : ptySessions) {
            if (session.getWorkspaceId().equals(workspaceId)) {
                return true;
            }
        }
        return false;
    }

    /** Small typed map alias to keep the field declaration readable. */
    private static final class HashSetMap extends java.util.HashMap<String, Process> {
    }
}
