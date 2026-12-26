package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Permission-controlled request to run one command in a workspace - the shape
 * the future AI Agent will use. Prepared now (fields, scoping, timeout,
 * permission source) but not wired to any AI implementation.
 */
public final class CommandRequest {

    /** Default wall-clock limit for a single command. */
    public static final long DEFAULT_TIMEOUT_MILLIS = 60_000L;
    /** {@code 0} disables the timeout. */
    public static final long NO_TIMEOUT = 0L;

    private final String workspaceId;
    private final String command;
    @Nullable
    private final File workingDirectory;
    private final Map<String, String> environment;
    private final long timeoutMillis;
    private final CommandSource source;

    private CommandRequest(Builder builder) {
        this.workspaceId = builder.workspaceId;
        this.command = builder.command;
        this.workingDirectory = builder.workingDirectory;
        this.environment = Collections.unmodifiableMap(new LinkedHashMap<>(builder.environment));
        this.timeoutMillis = builder.timeoutMillis;
        this.source = builder.source;
    }

    @NonNull
    public static Builder builder(@NonNull String workspaceId, @NonNull String command) {
        return new Builder(workspaceId, command);
    }

    @NonNull
    public String getWorkspaceId() {
        return workspaceId;
    }

    @NonNull
    public String getCommand() {
        return command;
    }

    /** Explicit working directory; must live inside the workspace directory. */
    @Nullable
    public File getWorkingDirectory() {
        return workingDirectory;
    }

    /** Extra environment entries applied on top of the shell environment. */
    @NonNull
    public Map<String, String> getEnvironment() {
        return environment;
    }

    public long getTimeoutMillis() {
        return timeoutMillis;
    }

    /** Who is asking - used by the permission policy. */
    @NonNull
    public CommandSource getSource() {
        return source;
    }

    public static final class Builder {
        private final String workspaceId;
        private final String command;
        @Nullable
        private File workingDirectory;
        private final Map<String, String> environment = new LinkedHashMap<>();
        private long timeoutMillis = DEFAULT_TIMEOUT_MILLIS;
        private CommandSource source = CommandSource.USER;

        private Builder(@NonNull String workspaceId, @NonNull String command) {
            this.workspaceId = workspaceId;
            this.command = command;
        }

        @NonNull
        public Builder workingDirectory(@Nullable File directory) {
            this.workingDirectory = directory;
            return this;
        }

        @NonNull
        public Builder putEnvironment(@NonNull String key, @NonNull String value) {
            this.environment.put(key, value);
            return this;
        }

        @NonNull
        public Builder timeoutMillis(long timeoutMillis) {
            if (timeoutMillis < 0) {
                throw new IllegalArgumentException("timeout must be >= 0");
            }
            this.timeoutMillis = timeoutMillis;
            return this;
        }

        @NonNull
        public Builder source(@NonNull CommandSource source) {
            this.source = source;
            return this;
        }

        @NonNull
        public CommandRequest build() {
            return new CommandRequest(this);
        }
    }
}
