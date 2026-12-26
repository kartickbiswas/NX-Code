package com.nexbytex.nxcode.terminal.pty;

import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Production {@link PtyProcess} backed by the {@code nxpty} native library.
 *
 * <p>The master descriptor is adopted into a {@link ParcelFileDescriptor} so the
 * reader thread and the input writer share one file descriptor that is closed
 * exactly once.</p>
 */
public final class NativePtyProcess implements PtyProcess {

    private static final String DEFAULT_PATH =
            "/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:"
                    + "/system_ext/bin:/system/bin:/system/xbin:/vendor/bin";

    private final ParcelFileDescriptor descriptor;
    private final InputStream input;
    private final FileOutputStream output;
    private final int pid;
    private final int masterFd;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    /** Guards raw master-fd use (resize) against close() - a TOCTOU on a reused fd
     *  could otherwise TIOCSWINSZ another process's descriptor. */
    private final Object fdLock = new Object();
    private volatile boolean alive = true;

    private NativePtyProcess(@NonNull ParcelFileDescriptor descriptor, int pid, int masterFd) {
        this.descriptor = descriptor;
        this.pid = pid;
        this.masterFd = masterFd;
        // Both streams share the descriptor; it is closed exactly once via the
        // ParcelFileDescriptor in close().
        this.input = new FileInputStream(descriptor.getFileDescriptor());
        this.output = new FileOutputStream(descriptor.getFileDescriptor());
    }

    /**
     * Starts the shell inside a new PTY.
     *
     * @param cwd   working directory for the child
     * @param tmpDir scratch directory exposed as TMPDIR (app-private)
     * @throws IOException when the PTY or fork fails
     */
    @NonNull
    public static NativePtyProcess start(@NonNull File cwd, @NonNull File tmpDir,
                                         int rows, int cols) throws IOException {
        PtyNative.ensureLoaded();
        String shell = detectShell();
        List<String> env = new ArrayList<>();
        env.add("PATH=" + DEFAULT_PATH);
        env.add("HOME=" + cwd.getAbsolutePath());
        env.add("TMPDIR=" + tmpDir.getAbsolutePath());
        env.add("PWD=" + cwd.getAbsolutePath());
        env.add("TERM=xterm-256color");
        env.add("COLORTERM=truecolor");
        env.add("ANDROID_ROOT=/system");
        env.add("ANDROID_DATA=/data");
        env.add("EXTERNAL_STORAGE=/storage/emulated/0");
        env.add("SHELL=" + shell);
        // noinspection ResultOfMethodCallIgnored
        tmpDir.mkdirs();

        int[] pidArray = new int[1];
        int masterFd;
        try {
            masterFd = PtyNative.createSubprocess(
                    shell,
                    cwd.getAbsolutePath(),
                    new String[]{shell},
                    env.toArray(new String[0]),
                    pidArray,
                    rows,
                    cols);
        } catch (RuntimeException e) {
            throw new IOException(e.getMessage() == null ? "cannot start shell" : e.getMessage(), e);
        }
        ParcelFileDescriptor pfd = ParcelFileDescriptor.adoptFd(masterFd);
        return new NativePtyProcess(pfd, pidArray[0], masterFd);
    }

    /** Shell binary used for interactive sessions on this device. */
    @NonNull
    public static String detectShell() {
        return new File("/system/bin/sh").exists() ? "/system/bin/sh" : "sh";
    }

    @Override
    public int getPid() {
        return pid;
    }

    @NonNull
    @Override
    public InputStream getInputStream() {
        return input;
    }

    @Override
    public void write(@NonNull byte[] data, int offset, int count) throws IOException {
        if (closed.get() || count <= 0) {
            return;
        }
        try {
            output.write(data, offset, count);
            output.flush();
        } catch (IOException e) {
            // The child exited and the slave side is gone (EIO) - not fatal for a UI.
        }
    }

    @Override
    public void resize(int rows, int cols) {
        synchronized (fdLock) {
            if (!closed.get()) {
                PtyNative.setPtyWindowSize(masterFd, rows, cols);
            }
        }
    }

    @Override
    public int waitFor() throws InterruptedException {
        int exit;
        try {
            exit = PtyNative.waitFor(pid);
        } finally {
            alive = false;
        }
        return exit;
    }

    @Override
    public void sendHangup() {
        signal(OsConstants.SIGHUP);
    }

    @Override
    public void sendKill() {
        signal(OsConstants.SIGKILL);
    }

    private void signal(int sig) {
        try {
            Os.kill(pid, sig);
        } catch (Exception ignored) {
            // Process already reaped.
        }
    }

    @Override
    public boolean isAlive() {
        return alive && !closed.get();
    }

    @Override
    public void close() {
        synchronized (fdLock) {
            if (closed.compareAndSet(false, true)) {
                alive = false;
                try {
                    descriptor.close();
                } catch (IOException ignored) {
                    // Already closed.
                }
            }
        }
    }
}
