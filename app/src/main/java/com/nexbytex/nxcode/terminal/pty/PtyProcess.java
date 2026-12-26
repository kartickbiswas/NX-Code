package com.nexbytex.nxcode.terminal.pty;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.io.InputStream;

/**
 * A running pseudoterminal subprocess: bytes written to it reach the child's
 * stdin, bytes read from {@link #getInputStream()} come from its stdout/stderr
 * merged by the kernel line discipline. Implemented by {@link NativePtyProcess}
 * on device and by fakes in unit tests.
 */
public interface PtyProcess {

    /** Child process id (used for signal delivery). */
    int getPid();

    /** Master-side input stream (child stdout/stderr). Blocks until data or EOF. */
    @NonNull
    InputStream getInputStream();

    /** Writes to the child's stdin. EPIPE/EIO after child death are swallowed. */
    void write(@NonNull byte[] data, int offset, int count) throws IOException;

    /** Propagates a new window size to the child (TIOCSWINSZ + SIGWINCH). */
    void resize(int rows, int cols);

    /**
     * Blocks until the child exits.
     *
     * @return exit code, or {@code -signal} when killed by a signal
     */
    int waitFor() throws InterruptedException;

    /** Sends SIGHUP (hangup) to the child. */
    void sendHangup();

    /** Sends SIGKILL to the child. */
    void sendKill();

    /** True while the child has not exited yet. */
    boolean isAlive();

    /** Releases the master descriptor (idempotent; does not kill the child). */
    void close();
}
