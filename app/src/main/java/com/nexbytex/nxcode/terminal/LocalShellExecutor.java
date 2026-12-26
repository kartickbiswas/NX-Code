package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Launches real local processes. On Android the system shell is
 * {@code /system/bin/sh} (mksh + toybox applets). On desktop JVMs (unit tests) it
 * falls back to {@code sh} or {@code cmd.exe} so the same pipeline is testable.
 */
public final class LocalShellExecutor {

    private final List<String> shellPrefix;

    public LocalShellExecutor() {
        this(detectShell());
    }

    public LocalShellExecutor(@NonNull List<String> shellPrefix) {
        if (shellPrefix.isEmpty()) {
            throw new IllegalArgumentException("shellPrefix must not be empty");
        }
        this.shellPrefix = new ArrayList<>(shellPrefix);
    }

    @NonNull
    public Process launch(@NonNull File workingDirectory, @NonNull String command)
            throws IOException {
        return launch(workingDirectory, command, java.util.Collections.emptyMap());
    }

    /**
     * Launches the command with extra environment entries applied on top of the
     * inherited environment (used by the Agent command API).
     */
    @NonNull
    public Process launch(@NonNull File workingDirectory, @NonNull String command,
                          @NonNull Map<String, String> extraEnvironment) throws IOException {
        List<String> commandLine = new ArrayList<>(shellPrefix);
        commandLine.add(command);
        ProcessBuilder builder = new ProcessBuilder(commandLine);
        builder.directory(workingDirectory);
        builder.redirectErrorStream(false);
        if (!extraEnvironment.isEmpty()) {
            builder.environment().putAll(extraEnvironment);
        }
        return builder.start();
    }

    @NonNull
    public List<String> getShellPrefix() {
        return new ArrayList<>(shellPrefix);
    }

    @NonNull
    private static List<String> detectShell() {
        List<String> prefix = new ArrayList<>(2);
        if (new File("/system/bin/sh").exists()) {
            prefix.add("/system/bin/sh");
            prefix.add("-c");
            return prefix;
        }
        String osName = System.getProperty("os.name", "");
        if (osName.toLowerCase(java.util.Locale.ROOT).contains("win")) {
            String comSpec = System.getenv("ComSpec");
            prefix.add(comSpec == null || comSpec.isEmpty() ? "cmd.exe" : comSpec);
            prefix.add("/c");
            return prefix;
        }
        prefix.add("sh");
        prefix.add("-c");
        return prefix;
    }
}
