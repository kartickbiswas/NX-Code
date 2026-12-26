package com.nexbytex.nxcode.terminal.pty;

/**
 * JNI bindings for the {@code nxpty} native library: creates and controls a real
 * pseudoterminal subprocess (fork/setsid/TIOCSCTTY/exec), so programs inside the
 * session behave exactly as in a terminal (prompt, colors, line editing, SIGWINCH).
 *
 * <p>Native implementation lives in {@code app/src/main/cpp/nxpty.c} and is ported
 * from the Termux terminal-emulator JNI layer (Apache License 2.0).</p>
 */
public final class PtyNative {

    private static volatile boolean loaded;

    private PtyNative() {
    }

    /**
     * Loads {@code nxpty} on first use. Deliberately not a static initializer:
     * a failure there would surface as {@link ExceptionInInitializerError} /
     * {@link NoClassDefFoundError} instead of the plain
     * {@link UnsatisfiedLinkError} callers handle.
     */
    public static synchronized void ensureLoaded() {
        if (!loaded) {
            System.loadLibrary("nxpty");
            loaded = true;
        }
    }

    /**
     * Opens {@code /dev/ptmx}, forks a child that attaches the slave side as its
     * controlling terminal (stdin/stdout/stderr) and execs {@code cmd}.
     *
     * @return the master file descriptor to read output from and write input to
     * @throws RuntimeException if the PTY or fork fails
     */
    public static native int createSubprocess(String cmd, String cwd, String[] args,
                                              String[] envVars, int[] processId,
                                              int rows, int columns);

    /** Propagates a terminal resize to the child ({@code TIOCSWINSZ} + {@code SIGWINCH}). */
    public static native void setPtyWindowSize(int fd, int rows, int cols);

    /** Ensures UTF-8 input mode on the master side. */
    public static native void setPtyUTF8Mode(int fd);

    /**
     * Waits for the child process to finish.
     *
     * @return exit code if the process exited, or {@code -signal} if it was killed
     */
    public static native int waitFor(int processId);

    /** Closes a file descriptor through {@code close(2)}. */
    public static native void close(int fileDescriptor);
}
