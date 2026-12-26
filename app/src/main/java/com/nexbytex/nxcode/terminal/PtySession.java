package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.terminal.pty.PtyProcess;
import com.termux.terminal.ByteQueue;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import com.termux.terminal.TerminalSessionClient;


import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;


import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One interactive, PTY-backed terminal session: a real shell attached to a
 * pseudoterminal, feeding a {@link TerminalEmulator} that the UI renders as a
 * full screen grid (not a list of lines).
 *
 * <p>Threading mirrors upstream Termux: all terminal emulation runs on a single
 * executor (the main thread in the app, injected so tests can run directly).
 * The reader thread never touches the emulator - it stages PTY output into a
 * bounded {@link ByteQueue} and schedules a drain, which keeps emulation and
 * resizing serialized and gives backpressure when output floods in. A waiter
 * thread reaps the child; its callbacks may arrive on background threads.</p>
 */
public final class PtySession {

    public enum State {
        RUNNING,
        EXITED,
        FAILED,
        CLOSED
    }

    public interface Listener {
        /** Emulator buffer changed (new output) - redraw the screen. */
        void onScreenChanged(@NonNull PtySession session);

        /** State, exit code, title or size changed. */
        void onStateChanged(@NonNull PtySession session);

        /** OSC 52 clipboard write from the shell. */
        void onClipboardCopy(@NonNull PtySession session, @NonNull String text);

        /** Shell asked for a paste (e.g. mouse reporting). */
        void onPasteRequested(@NonNull PtySession session);
    }

    /** Default transcript (scrollback) rows kept above the screen. */
    public static final int TRANSCRIPT_ROWS = 5000;
    public static final int DEFAULT_COLUMNS = 80;
    public static final int DEFAULT_ROWS = 24;

    private final Object lock = new Object();
    private final String id;
    private final String name;
    private final String workspaceId;
    private final File workingDirectory;
    private final PtyProcess process;
    private final TerminalEmulator emulator;
    private final int transcriptRows;
    /** Cursor preference served to the emulator on reset and explicit updates. */
    private volatile int cursorStyle = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE;
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final AtomicBoolean readerFinished = new AtomicBoolean(false);
    /** PTY output staged by the reader thread, drained on the emulation executor. */
    private final ByteQueue outputQueue = new ByteQueue(64 * 1024);
    /** Runs emulator work on one thread; main thread in the app, direct in tests. */
    private final Executor emulatorExecutor;
    /** Executes PTY writes so a stalled child can never block the caller (UI) thread. */
    private final Executor inputExecutor;
    /** True when this session created {@link #inputExecutor} and must shut it down. */
    private final boolean ownsInputExecutor;
    /** Set once the waiter thread has reaped the child, so force-kill never targets a recycled pid. */
    private final AtomicBoolean childReaped = new AtomicBoolean(false);
    private final byte[] drainBuffer = new byte[8192];

    private Thread readerThread;
    private Thread waiterThread;

    private State state = State.RUNNING;
    private int exitCode;
    private String errorMessage;
    private String title;
    private int columns;
    private int rows;

    public PtySession(@NonNull String id, @NonNull String name, @NonNull String workspaceId,
                      @NonNull File workingDirectory, @NonNull PtyProcess process,
                      int columns, int rows, @NonNull Executor emulatorExecutor) {
        this(id, name, workspaceId, workingDirectory, process, columns, rows, emulatorExecutor,
                null);
    }

    /**
     * @param inputExecutor runs PTY writes off the caller's thread. {@code null} creates a
     *                      dedicated writer thread owned by this session (production), so a
     *                      large paste into a stalled child can never block the UI thread.
     *                      Tests inject a direct executor to keep writes synchronous.
     */
    public PtySession(@NonNull String id, @NonNull String name, @NonNull String workspaceId,
                      @NonNull File workingDirectory, @NonNull PtyProcess process,
                      int columns, int rows, @NonNull Executor emulatorExecutor,
                      @Nullable Executor inputExecutor) {
        this(id, name, workspaceId, workingDirectory, process, columns, rows, emulatorExecutor,
                inputExecutor, TRANSCRIPT_ROWS);
    }

    /**
     * @param transcriptRows scrollback rows for this session; fixed when the emulator is
     *                       built, so a changed preference only affects new sessions.
     */
    public PtySession(@NonNull String id, @NonNull String name, @NonNull String workspaceId,
                      @NonNull File workingDirectory, @NonNull PtyProcess process,
                      int columns, int rows, @NonNull Executor emulatorExecutor,
                      @Nullable Executor inputExecutor, int transcriptRows) {
        this.id = id;
        this.name = name;
        this.workspaceId = workspaceId;
        this.workingDirectory = workingDirectory;
        this.process = process;
        this.columns = columns;
        this.rows = rows;
        this.title = name;
        this.emulatorExecutor = emulatorExecutor;
        this.transcriptRows = sanitizeTranscriptRows(transcriptRows);
        if (inputExecutor != null) {
            this.inputExecutor = inputExecutor;
            this.ownsInputExecutor = false;
        } else if (process != null) {
            this.inputExecutor = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nx-pty-input-" + id);
                thread.setDaemon(true);
                return thread;
            });
            this.ownsInputExecutor = true;
        } else {
            // Failed session without a process - writeInput never reaches an executor.
            this.inputExecutor = Runnable::run;
            this.ownsInputExecutor = false;
        }
        this.emulator = new TerminalEmulator(
                new SessionOutput(), columns, rows, this.transcriptRows, new SessionClient());
    }

    /** Marks a session that could not start, before any PTY exists. */
    public PtySession(@NonNull String id, @NonNull String name, @NonNull String workspaceId,
                      @NonNull File workingDirectory, @NonNull String startError,
                      @NonNull Executor emulatorExecutor) {
        this(id, name, workspaceId, workingDirectory, startError, emulatorExecutor,
                TRANSCRIPT_ROWS);
    }

    /** @see #PtySession(String, String, String, File, PtyProcess, int, int, Executor, Executor, int) */
    public PtySession(@NonNull String id, @NonNull String name, @NonNull String workspaceId,
                      @NonNull File workingDirectory, @NonNull String startError,
                      @NonNull Executor emulatorExecutor, int transcriptRows) {
        this.id = id;
        this.name = name;
        this.workspaceId = workspaceId;
        this.workingDirectory = workingDirectory;
        this.process = null;
        this.columns = DEFAULT_COLUMNS;
        this.rows = DEFAULT_ROWS;
        this.title = name;
        this.emulatorExecutor = emulatorExecutor;
        this.transcriptRows = sanitizeTranscriptRows(transcriptRows);
        this.inputExecutor = Runnable::run;
        this.ownsInputExecutor = false;
        this.emulator = new TerminalEmulator(
                new SessionOutput(), DEFAULT_COLUMNS, DEFAULT_ROWS, this.transcriptRows,
                new SessionClient());
        this.state = State.FAILED;
        this.errorMessage = startError;
    }

    private static int sanitizeTranscriptRows(int rows) {
        // The emulator silently falls back to its own default below its minimum, which
        // would make getTranscriptRows() lie about the real capacity.
        return Math.max(TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MIN,
                Math.min(rows, TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MAX));
    }

    public void startThreads() {
        if (process == null) {
            return;
        }
        readerThread = new Thread(this::readLoop, "nx-pty-reader-" + id);
        readerThread.setDaemon(true);
        waiterThread = new Thread(this::waitForChild, "nx-pty-waiter-" + id);
        waiterThread.setDaemon(true);
        readerThread.start();
        waiterThread.start();
    }

    // ---------------------------------------------------------------- identity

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
    public TerminalEmulator getEmulator() {
        return emulator;
    }

    @NonNull
    public String getTitle() {
        String shellTitle = emulator.getTitle();
        return shellTitle == null || shellTitle.isEmpty() ? title : shellTitle;
    }

    @NonNull
    public synchronized State getState() {
        return state;
    }

    public synchronized int getExitCode() {
        return exitCode;
    }

    @Nullable
    public synchronized String getErrorMessage() {
        return errorMessage;
    }

    public int getColumns() {
        synchronized (lock) {
            return columns;
        }
    }

    public int getRows() {
        synchronized (lock) {
            return rows;
        }
    }

    /** Scrollback capacity chosen when this session was created. */
    public int getTranscriptRows() {
        return transcriptRows;
    }

    public boolean isRunning() {
        return getState() == State.RUNNING;
    }

    // ------------------------------------------------------------------ display

    public int getCursorStyle() {
        return emulator.getCursorStyle();
    }

    /**
     * Applies the user's default cursor shape. The emulator asks this session for the
     * style on reset; programs may still override it with DECSCUSR while they run.
     */
    public void setCursorStyle(int style) {
        cursorStyle = style == TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE
                || style == TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR
                ? style : TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE;
        emulatorExecutor.execute(() -> {
            emulator.setCursorStyle();
            notifyScreenChanged();
        });
    }

    public void setCursorBlinkingEnabled(boolean enabled) {
        emulatorExecutor.execute(() -> {
            emulator.setCursorBlinkingEnabled(enabled);
            emulator.setCursorBlinkState(true);
            notifyScreenChanged();
        });
    }

    public void setCursorBlinkState(boolean visible) {
        emulatorExecutor.execute(() -> {
            emulator.setCursorBlinkState(visible);
            notifyScreenChanged();
        });
    }

    // ------------------------------------------------------------------- input

    /**
     * Sends raw bytes to the shell's stdin. Never blocks the caller: writes run on
     * the input executor so a full PTY buffer (large paste into a stalled child)
     * cannot freeze the UI thread. The single-threaded queue preserves byte order.
     */
    public void writeInput(@NonNull byte[] data, int offset, int count) {
        if (process == null || count <= 0) {
            return;
        }
        // Copy the range: the caller may reuse its buffer once we return.
        final byte[] payload = Arrays.copyOfRange(data, offset, offset + count);
        try {
            inputExecutor.execute(() -> {
                try {
                    process.write(payload, 0, payload.length);
                } catch (IOException ignored) {
                    // Child side closed - state change arrives via the waiter thread.
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Session closed while input was in flight - drop it.
        }
    }

    public void writeInput(@NonNull byte[] data) {
        writeInput(data, 0, data.length);
    }

    /** Sends a UTF-8 string to the shell's stdin. */
    public void writeText(@NonNull String text) {
        writeInput(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Applies a new window size to both the emulator and the child PTY. Runs on the
     * emulator executor so a resize from any thread cannot race output draining.
     */
    public void resize(int newColumns, int newRows) {
        boolean changed;
        synchronized (lock) {
            changed = newColumns != columns || newRows != rows;
            columns = newColumns;
            rows = newRows;
        }
        if (!changed || newColumns <= 0 || newRows <= 0) {
            return;
        }
        emulatorExecutor.execute(() -> {
            emulator.resize(newColumns, newRows);
            if (process != null) {
                process.resize(newRows, newColumns);
            }
            notifyStateChanged();
        });
    }

    // --------------------------------------------------------------- emulator

    /** Clears scrollback and sends Ctrl+L so the shell repaints (shell stays alive). */
    public void clearScreen() {
        emulatorExecutor.execute(() -> {
            emulator.getScreen().clearTranscript();
            writeInput(KeySequences.ctrl('l'));
            notifyScreenChanged();
        });
    }

    /**
     * Resets emulator state (cursor, modes, colors, screen, scrollback)
     * without touching the shell.
     */
    public void resetEmulator() {
        emulatorExecutor.execute(() -> {
            emulator.reset();
            emulator.getScreen().clearTranscript();
            byte[] clearScreen = "\033[H\033[2J".getBytes(StandardCharsets.UTF_8);
            emulator.append(clearScreen, clearScreen.length);
            notifyScreenChanged();
            notifyStateChanged();
        });
    }

    /** Pastes text through the emulator (honours bracketed paste mode). */
    public void paste(@NonNull String text) {
        emulatorExecutor.execute(() -> emulator.paste(text));
    }

    @NonNull
    public String getSelectedText(int x1, int y1, int x2, int y2) {
        return emulator.getSelectedText(x1, y1, x2, y2);
    }

    // ---------------------------------------------------------------- lifecycle

    /** Sends SIGHUP; the waiter thread records the exit. */
    public void stop() {
        if (process != null && process.isAlive()) {
            process.sendHangup();
        }
    }

    /**
     * Terminates the child and releases the PTY. Idempotent. The session enters
     * CLOSED (or keeps EXITED when the shell already finished).
     */
    public void close() {
        if (process != null) {
            if (process.isAlive()) {
                process.sendHangup();
            }
            // Ensure the master fd is released even if the child lingers.
            scheduleForceKill();
        }
        synchronized (this) {
            if (state == State.RUNNING) {
                state = State.CLOSED;
            } else if (state == State.EXITED) {
                // keep exit code visible
            }
        }
        readerFinished.set(true);
        if (process != null) {
            process.close();
        }
        // Drain whatever output is still staged, then end the queue for good.
        outputQueue.close();
        emulatorExecutor.execute(this::drainOutput);
        if (ownsInputExecutor) {
            ((ExecutorService) inputExecutor).shutdown();
        }
        notifyStateChanged();
    }

    private void scheduleForceKill() {
        Thread killer = new Thread(() -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            // Gating this on process.isAlive() made the kill unreachable: close() has
            // already run by now and isAlive() is false once the master fd is closed,
            // so a child that ignored SIGHUP leaked. Gate on reaping instead - an
            // unreaped child gets SIGKILL, a reaped pid is never signalled (it may
            // already have been recycled by the system).
            if (!childReaped.get()) {
                process.sendKill();
            }
        }, "nx-pty-kill-" + id);
        killer.setDaemon(true);
        killer.start();
    }

    /** Marks a failed startup (no process attached). */
    synchronized void markFailed(@NonNull String message) {
        state = State.FAILED;
        errorMessage = message;
    }

    // ---------------------------------------------------------------- listeners

    public void addListener(@NonNull Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    private void notifyScreenChanged() {
        for (Listener listener : listeners) {
            listener.onScreenChanged(this);
        }
    }

    private void notifyStateChanged() {
        for (Listener listener : listeners) {
            listener.onStateChanged(this);
        }
    }

    // ------------------------------------------------------------------ threads

    private void readLoop() {
        byte[] buffer = new byte[8192];
        try {
            InputStream stream = process.getInputStream();
            int read;
            while (!readerFinished.get() && (read = stream.read(buffer)) != -1) {
                if (read > 0) {
                    // Stage output and drain on the emulation executor; the reader
                    // thread must never touch the emulator (upstream Termux rule).
                    if (!outputQueue.write(buffer, 0, read)) {
                        break;
                    }
                    emulatorExecutor.execute(this::drainOutput);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // EIO after child exit or closed descriptor - normal termination.
        } finally {
            readerFinished.set(true);
        }
    }

    /** Appends all staged PTY output to the emulator. Runs on {@link #emulatorExecutor}. */
    private void drainOutput() {
        try {
            int read;
            boolean any = false;
            while ((read = outputQueue.read(drainBuffer, false)) > 0) {
                emulator.append(drainBuffer, read);
                any = true;
            }
            if (any) {
                notifyScreenChanged();
            }
        } catch (RuntimeException ignored) {
            // Emulator glitch on malformed output - keep the session alive.
        }
    }

    private void waitForChild() {
        int code;
        boolean reaped = true;
        try {
            code = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            code = -1;
            reaped = false;
        }
        if (reaped) {
            childReaped.set(true);
        }
        synchronized (this) {
            if (state == State.RUNNING) {
                state = State.EXITED;
                exitCode = code;
            }
        }
        // Let the reader drain trailing output to EOF before releasing the master fd.
        // A fixed short sleep could drop output that arrived slowly after exit; a join
        // returns as soon as the reader sees EOF and only bounds the rare case of a
        // surviving grandchild holding the slave side open.
        Thread reader = readerThread;
        if (reader != null) {
            try {
                reader.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        readerFinished.set(true);
        if (process != null) {
            process.close();
        }
        notifyStateChanged();
    }

    // ------------------------------------------------- terminal output plumbing

    /** Bytes the emulator wants to send to the shell (user input, responses). */
    private final class SessionOutput extends TerminalOutput {
        @Override
        public void write(byte[] data, int offset, int count) {
            PtySession.this.writeInput(data, offset, count);
        }

        @Override
        public void titleChanged(String oldTitle, String newTitle) {
            notifyStateChanged();
        }

        @Override
        public void onCopyTextToClipboard(String text) {
            for (Listener listener : listeners) {
                listener.onClipboardCopy(PtySession.this, text);
            }
        }

        @Override
        public void onPasteTextFromClipboard() {
            for (Listener listener : listeners) {
                listener.onPasteRequested(PtySession.this);
            }
        }

        @Override
        public void onBell() {
            // Visual/audible bell is a no-op for now; hook for settings later.
        }

        @Override
        public void onColorsChanged() {
            notifyScreenChanged();
        }
    }

    /** Emulator -> session callbacks (cursor style + redraw hints). */
    private final class SessionClient implements TerminalSessionClient {
        @Override
        public void onTextChanged(Object changedSession) {
            notifyScreenChanged();
        }

        @Override
        public void onTitleChanged(Object changedSession) {
            notifyStateChanged();
        }

        @Override
        public void onSessionFinished(Object finishedSession) {
            notifyStateChanged();
        }

        @Override
        public void onCopyTextToClipboard(Object session, String text) {
            for (Listener listener : listeners) {
                listener.onClipboardCopy(PtySession.this, text);
            }
        }

        @Override
        public void onPasteTextFromClipboard(Object session) {
            for (Listener listener : listeners) {
                listener.onPasteRequested(PtySession.this);
            }
        }

        @Override
        public void onBell(Object session) {
            // no-op
        }

        @Override
        public void onColorsChanged(Object session) {
            notifyScreenChanged();
        }

        @Override
        public void onTerminalCursorStateChange(boolean state) {
            notifyScreenChanged();
        }

        @Override
        public Integer getTerminalCursorStyle() {
            return cursorStyle;
        }

        @Override
        public void logError(String tag, String message) {
        }

        @Override
        public void logWarn(String tag, String message) {
        }

        @Override
        public void logInfo(String tag, String message) {
        }

        @Override
        public void logDebug(String tag, String message) {
        }

        @Override
        public void logVerbose(String tag, String message) {
        }

        @Override
        public void logStackTraceWithMessage(String tag, String message, Exception e) {
        }

        @Override
        public void logStackTrace(String tag, Exception e) {
        }
    }
}
