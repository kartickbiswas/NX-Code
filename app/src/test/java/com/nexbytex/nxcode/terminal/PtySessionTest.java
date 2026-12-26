package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.terminal.pty.PtyProcess;
import com.termux.terminal.TerminalEmulator;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * PTY session lifecycle tests with a fake {@link PtyProcess}: output feeds the
 * emulator, input reaches the child, resize/exit/close are observed. No native
 * library is required, so this runs on a plain JVM.
 */
public class PtySessionTest {

    private static final long WAIT_MS = 5000;

    private PtySession session;
    private FakePtyProcess fake;

    @After
    public void tearDown() {
        if (session != null) {
            session.close();
            session = null;
        }
    }

    private PtySession start() {
        try {
            fake = new FakePtyProcess();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        session = new PtySession("pty-t1", "Terminal 1", "ws-1",
                new File("build", "pty-test-ws"), fake, 80, 24, Runnable::run, Runnable::run);
        session.startThreads();
        return session;
    }

    @Test
    public void outputFeedsEmulatorAndNotifiesListener() throws Exception {
        PtySession s = start();
        AtomicInteger screenChanges = new AtomicInteger();
        s.addListener(new RecordingListener() {
            @Override
            public void onScreenChanged(PtySession session) {
                screenChanges.incrementAndGet();
            }
        });
        fake.feed("hello terminal\r\n");
        await(() -> screenText(s).contains("hello terminal"), "emulator text");
        assertTrue(screenChanges.get() > 0);
    }

    /** Regression: emulation must run on the injected executor, never on the reader thread. */
    @Test
    public void emulationRunsOnInjectedExecutorNotReaderThread() throws Exception {
        FakePtyProcess proc = new FakePtyProcess();
        ExecutorService emulation = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "emulation-under-test");
            thread.setDaemon(true);
            return thread;
        });
        AtomicReference<String> dispatchThread = new AtomicReference<>();
        PtySession s = new PtySession("pty-t2", "Terminal 2", "ws-1",
                new File("build", "pty-test-ws"), proc, 80, 24,
                runnable -> emulation.execute(() -> {
                    dispatchThread.set(Thread.currentThread().getName());
                    runnable.run();
                }), Runnable::run);
        s.startThreads();
        try {
            CountDownLatch done = new CountDownLatch(1);
            s.addListener(new RecordingListener() {
                @Override
                public void onScreenChanged(PtySession session) {
                    done.countDown();
                }
            });
            proc.feed("on-executor\r\n");
            assertTrue("screen update", done.await(WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS));
            assertTrue(screenText(s).contains("on-executor"));
            assertEquals("emulation-under-test", dispatchThread.get());
        } finally {
            s.close();
            emulation.shutdownNow();
        }
    }

    @Test
    public void inputReachesChild() {
        PtySession s = start();
        s.writeInput("ls -l".getBytes(StandardCharsets.UTF_8));
        assertEquals("ls -l", fake.writtenText());
        s.writeText("pwd");
        assertEquals("ls -lpwd", fake.writtenText());
    }

    @Test
    public void pasteWritesThroughEmulator() {
        PtySession s = start();
        s.paste("echo pasted");
        assertEquals("echo pasted", fake.writtenText());
    }

    @Test
    public void resizeUpdatesEmulatorAndChild() {
        PtySession s = start();
        AtomicInteger changes = new AtomicInteger();
        s.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(PtySession session) {
                changes.incrementAndGet();
            }
        });
        s.resize(100, 30);
        TerminalEmulator emulator = s.getEmulator();
        assertEquals(100, emulator.mColumns);
        assertEquals(30, emulator.mRows);
        assertEquals(30, fake.lastRows());
        assertEquals(100, fake.lastCols());
        assertEquals(100, s.getColumns());
        assertEquals(30, s.getRows());
        assertTrue(changes.get() > 0);
        // Same size is a no-op.
        int before = changes.get();
        s.resize(100, 30);
        assertEquals(before, changes.get());
    }

    @Test
    public void childExitIsRecorded() throws Exception {
        PtySession s = start();
        AtomicInteger changes = new AtomicInteger();
        s.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(PtySession session) {
                changes.incrementAndGet();
            }
        });
        fake.exit(7);
        await(() -> s.getState() == PtySession.State.EXITED, "exit state");
        // The waiter records the state first and notifies after draining output.
        await(() -> changes.get() > 0, "exit notification");
        assertEquals(7, s.getExitCode());
        assertFalse(s.isRunning());
        assertTrue(changes.get() > 0);
    }

    @Test
    public void stopSendsHangup() {
        PtySession s = start();
        s.stop();
        assertEquals(1, fake.hangups());
        assertTrue(s.isRunning());
    }

    @Test
    public void closeTerminatesAndReleasesProcess() {
        PtySession s = start();
        s.close();
        assertEquals(PtySession.State.CLOSED, s.getState());
        assertTrue(fake.hangups() >= 1);
        assertTrue(fake.closed());
        assertFalse(s.isRunning());
        // Idempotent.
        s.close();
        assertEquals(PtySession.State.CLOSED, s.getState());
    }

    /**
     * Regression: close() must still SIGKILL a child that survived SIGHUP. The
     * delayed kill used to check process.isAlive(), which is already false once
     * the descriptor is closed, so it never fired and the child leaked.
     */
    @Test
    public void closeForceKillsChildThatSurvivesHangup() {
        PtySession s = start();
        s.close();
        assertEquals(PtySession.State.CLOSED, s.getState());
        await(() -> fake.kills() > 0, "force kill of lingering child");
    }

    /**
     * A child that stops reading (full PTY buffer during a large paste) must not
     * block the caller: writeInput queues the bytes and returns immediately, and
     * queued writes still reach the child in their original order.
     */
    @Test
    public void writeInputDoesNotBlockCallerAndPreservesOrder() throws Exception {
        FakePtyProcess proc = new FakePtyProcess();
        CountDownLatch gate = new CountDownLatch(1);
        proc.gateWrites(gate);
        ExecutorService input = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pty-input-under-test");
            thread.setDaemon(true);
            return thread;
        });
        PtySession s = new PtySession("pty-t3", "Terminal 3", "ws-1",
                new File("build", "pty-test-ws"), proc, 80, 24, Runnable::run, input);
        s.startThreads();
        try {
            long startNanos = System.nanoTime();
            s.writeInput("first".getBytes(StandardCharsets.UTF_8));
            s.writeInput("second".getBytes(StandardCharsets.UTF_8));
            long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - startNanos);
            assertTrue("writeInput blocked the caller for " + elapsedMs + "ms", elapsedMs < 1000);
            // The writer is stalled inside the gate, so nothing has been recorded yet.
            assertEquals("", proc.writtenText());
            gate.countDown();
            await(() -> proc.writtenText().equals("firstsecond"), "ordered writes after stall");
        } finally {
            gate.countDown();
            s.close();
            input.shutdownNow();
        }
    }

    @Test
    public void configuredTranscriptRowsAreClamped() {
        PtySession small = new PtySession("pty-s1", "Terminal s1", "ws-1",
                new File("build", "pty-test-ws"), "unused", Runnable::run, -10);
        PtySession large = new PtySession("pty-s2", "Terminal s2", "ws-1",
                new File("build", "pty-test-ws"), "unused", Runnable::run,
                TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MAX + 1);

        assertEquals(TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MIN,
                small.getTranscriptRows());
        assertEquals(TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MAX, large.getTranscriptRows());
    }

    @Test
    public void transcriptCapacityLimitsScrollbackWithoutTouchingOutput() throws Exception {
        FakePtyProcess proc = new FakePtyProcess();
        int capacity = TerminalEmulator.TERMINAL_TRANSCRIPT_ROWS_MIN;
        PtySession s = new PtySession("pty-t4", "Terminal 4", "ws-1",
                new File("build", "pty-test-ws"), proc, 40, 8, Runnable::run, Runnable::run,
                capacity);
        s.startThreads();
        try {
            assertEquals(capacity, s.getTranscriptRows());
            for (int i = 0; i < capacity * 2; i++) {
                proc.feed("scrollback line " + i + "\r\n");
            }
            await(() -> s.getEmulator().getScreen().getTranscriptText()
                    .contains("scrollback line " + (capacity * 2 - 1)), "latest output");
            int retained = s.getEmulator().getScreen().getActiveTranscriptRows();
            assertTrue("retained " + retained, retained > 0 && retained <= capacity);
        } finally {
            s.close();
        }
    }

    @Test
    public void cursorStylePreferenceIsSanitizedAndResetKeepsIt() {
        PtySession s = start();

        s.setCursorStyle(TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE);
        assertEquals(TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE, s.getCursorStyle());

        s.setCursorStyle(99);
        assertEquals(TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE, s.getCursorStyle());

        s.setCursorStyle(TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR);
        s.resetEmulator();
        assertEquals(TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR, s.getCursorStyle());
    }

    @Test
    public void programsCanOverrideCursorStyleUntilReset() throws Exception {
        PtySession s = start();
        s.setCursorStyle(TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR);

        fake.feed("\033[3 q");
        await(() -> s.getCursorStyle() == TerminalEmulator.TERMINAL_CURSOR_STYLE_UNDERLINE,
                "DECSCUSR override");

        s.resetEmulator();
        assertEquals(TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR, s.getCursorStyle());
    }

    @Test
    public void cursorBlinkingFollowsConfiguredVisibility() {
        PtySession s = start();
        TerminalEmulator emulator = s.getEmulator();

        s.setCursorBlinkingEnabled(true);
        s.setCursorBlinkState(false);
        assertFalse(emulator.shouldCursorBeVisible());
        s.setCursorBlinkState(true);
        assertTrue(emulator.shouldCursorBeVisible());

        s.setCursorBlinkingEnabled(false);
        s.setCursorBlinkState(false);
        assertTrue("steady cursor ignores the blink phase", emulator.shouldCursorBeVisible());
    }

    @Test
    public void clearScreenWritesCtrlLAndDropsScrollback() throws Exception {
        PtySession s = start();
        for (int i = 0; i < 40; i++) {
            fake.feed("line " + i + "\r\n");
        }
        await(() -> s.getEmulator().getScreen().getActiveTranscriptRows() > 0,
                "transcript rows");
        s.clearScreen();
        byte[] written = fake.writtenBytes();
        assertEquals(0x0c, written[written.length - 1]);
        assertEquals(0, s.getEmulator().getScreen().getActiveTranscriptRows());
    }

    @Test
    public void titleComesFromShellOsc() throws Exception {
        PtySession s = start();
        assertEquals("Terminal 1", s.getTitle());
        fake.feed("\033]0;my shell\007");
        await(() -> s.getTitle().equals("my shell"), "shell title");
    }

    @Test
    public void failedSessionExposesErrorWithoutProcess() {
        PtySession failed = new PtySession("pty-f", "Terminal f", "ws-1",
                new File("build", "pty-test-ws"), "no native library", Runnable::run);
        failed.startThreads();
        assertEquals(PtySession.State.FAILED, failed.getState());
        assertEquals("no native library", failed.getErrorMessage());
        assertNotNull(failed.getEmulator());
        assertFalse(failed.isRunning());
    }

    @Test
    public void resetClearsScreenWithoutTouchingShell() throws Exception {
        PtySession s = start();
        fake.feed("visible output\r\n");
        await(() -> screenText(s).contains("visible output"), "screen text");
        int before = fake.writtenBytes().length;
        s.resetEmulator();
        assertFalse(screenText(s).contains("visible output"));
        assertEquals(before, fake.writtenBytes().length);
    }

    // -------------------------------------------------------------- helpers

    private static String screenText(PtySession session) {
        return session.getEmulator().getScreen().getTranscriptText();
    }

    private interface Condition {
        boolean ok();
    }

    private static void await(Condition condition, String what) {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (!condition.ok()) {
            if (System.currentTimeMillis() > deadline) {
                fail("timed out waiting for " + what);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
    }

    /** Records listener callbacks without pulling in extra libraries. */
    private abstract static class RecordingListener implements PtySession.Listener {
        @Override
        public void onScreenChanged(PtySession session) {
        }

        @Override
        public void onStateChanged(PtySession session) {
        }

        @Override
        public void onClipboardCopy(PtySession session, String text) {
        }

        @Override
        public void onPasteRequested(PtySession session) {
        }
    }

    /** In-JVM stand-in for the native pseudoterminal. */
    private static final class FakePtyProcess implements PtyProcess {
        private final PipedOutputStream shellOutput = new PipedOutputStream();
        private final PipedInputStream master;
        private final ByteArrayOutputStream written = new ByteArrayOutputStream();
        private final CountDownLatch exited = new CountDownLatch(1);
        private final AtomicInteger hangups = new AtomicInteger();
        private final AtomicInteger kills = new AtomicInteger();
        private volatile int exitCode;
        private volatile int lastRows = -1;
        private volatile int lastCols = -1;
        private volatile boolean closed;
        /** When set, writes block on it - simulates a child that stopped reading. */
        private volatile CountDownLatch writeGate;

        FakePtyProcess() throws IOException {
            master = new PipedInputStream(shellOutput);
        }

        void feed(String text) throws IOException {
            shellOutput.write(text.getBytes(StandardCharsets.UTF_8));
            shellOutput.flush();
        }

        void exit(int code) {
            exitCode = code;
            exited.countDown();
        }

        synchronized String writtenText() {
            return written.toString(StandardCharsets.UTF_8);
        }

        synchronized byte[] writtenBytes() {
            return written.toByteArray();
        }

        int lastRows() {
            return lastRows;
        }

        int lastCols() {
            return lastCols;
        }

        int hangups() {
            return hangups.get();
        }

        int kills() {
            return kills.get();
        }

        void gateWrites(CountDownLatch gate) {
            this.writeGate = gate;
        }

        boolean closed() {
            return closed;
        }

        @Override
        public int getPid() {
            return 4242;
        }

        @Override
        public InputStream getInputStream() {
            return master;
        }

        @Override
        public void write(byte[] data, int offset, int count) {
            CountDownLatch gate = writeGate;
            if (gate != null) {
                try {
                    gate.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            synchronized (this) {
                written.write(data, offset, count);
            }
        }

        @Override
        public void resize(int rows, int cols) {
            lastRows = rows;
            lastCols = cols;
        }

        @Override
        public int waitFor() throws InterruptedException {
            exited.await();
            return exitCode;
        }

        @Override
        public void sendHangup() {
            hangups.incrementAndGet();
        }

        @Override
        public void sendKill() {
            kills.incrementAndGet();
        }

        @Override
        public boolean isAlive() {
            // Mirrors NativePtyProcess: closing the descriptor makes a session look
            // dead even when the child itself is still running.
            return exited.getCount() > 0 && !closed;
        }

        @Override
        public void close() {
            closed = true;
            try {
                shellOutput.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }
}
