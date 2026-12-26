package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;

/**
 * Bounds for one agent session: iterations, tool calls, conversation size and
 * task execution time. Immutable and validated at build time — an invalid
 * bound fails fast instead of shipping an unbounded agent.
 */
public final class AgentConfig {

    public static final int DEFAULT_MAX_ITERATIONS_PER_TASK = 3;
    public static final int DEFAULT_MAX_TOOL_CALLS_PER_TASK = 8;
    public static final int DEFAULT_MAX_CONVERSATION_MESSAGES = 24;
    public static final int DEFAULT_MAX_MESSAGE_CHARS = 4000;
    public static final int DEFAULT_MAX_TOOL_OUTPUT_CHARS = 4000;
    public static final long DEFAULT_TASK_TIMEOUT_MS = 120_000L;

    private final int maxIterationsPerTask;
    private final int maxToolCallsPerTask;
    private final int maxConversationMessages;
    private final int maxMessageChars;
    private final int maxToolOutputChars;
    private final long taskTimeoutMs;

    private AgentConfig(Builder builder) {
        if (builder.maxIterationsPerTask <= 0) {
            throw new IllegalArgumentException("maxIterationsPerTask must be positive");
        }
        if (builder.maxToolCallsPerTask < 0) {
            throw new IllegalArgumentException("maxToolCallsPerTask must not be negative");
        }
        if (builder.maxConversationMessages < 2) {
            throw new IllegalArgumentException("maxConversationMessages must be at least 2");
        }
        if (builder.maxMessageChars < 16) {
            throw new IllegalArgumentException("maxMessageChars must be at least 16");
        }
        if (builder.maxToolOutputChars < 16) {
            throw new IllegalArgumentException("maxToolOutputChars must be at least 16");
        }
        if (builder.taskTimeoutMs < 1000L) {
            throw new IllegalArgumentException("taskTimeoutMs must be at least 1000");
        }
        this.maxIterationsPerTask = builder.maxIterationsPerTask;
        this.maxToolCallsPerTask = builder.maxToolCallsPerTask;
        this.maxConversationMessages = builder.maxConversationMessages;
        this.maxMessageChars = builder.maxMessageChars;
        this.maxToolOutputChars = builder.maxToolOutputChars;
        this.taskTimeoutMs = builder.taskTimeoutMs;
    }

    @NonNull
    public static AgentConfig defaults() {
        return builder().build();
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    public int getMaxIterationsPerTask() {
        return maxIterationsPerTask;
    }

    public int getMaxToolCallsPerTask() {
        return maxToolCallsPerTask;
    }

    public int getMaxConversationMessages() {
        return maxConversationMessages;
    }

    public int getMaxMessageChars() {
        return maxMessageChars;
    }

    public int getMaxToolOutputChars() {
        return maxToolOutputChars;
    }

    public long getTaskTimeoutMs() {
        return taskTimeoutMs;
    }

    @NonNull
    @Override
    public String toString() {
        return "AgentConfig{iterations=" + maxIterationsPerTask
                + ", toolCalls=" + maxToolCallsPerTask
                + ", messages=" + maxConversationMessages
                + ", messageChars=" + maxMessageChars
                + ", toolOutputChars=" + maxToolOutputChars
                + ", timeoutMs=" + taskTimeoutMs + "}";
    }

    /** Fluent builder; see {@code AgentConfig.builder(...)}. */
    public static final class Builder {

        private int maxIterationsPerTask = DEFAULT_MAX_ITERATIONS_PER_TASK;
        private int maxToolCallsPerTask = DEFAULT_MAX_TOOL_CALLS_PER_TASK;
        private int maxConversationMessages = DEFAULT_MAX_CONVERSATION_MESSAGES;
        private int maxMessageChars = DEFAULT_MAX_MESSAGE_CHARS;
        private int maxToolOutputChars = DEFAULT_MAX_TOOL_OUTPUT_CHARS;
        private long taskTimeoutMs = DEFAULT_TASK_TIMEOUT_MS;

        private Builder() {
        }

        @NonNull
        public Builder maxIterationsPerTask(int max) {
            this.maxIterationsPerTask = max;
            return this;
        }

        @NonNull
        public Builder maxToolCallsPerTask(int max) {
            this.maxToolCallsPerTask = max;
            return this;
        }

        @NonNull
        public Builder maxConversationMessages(int max) {
            this.maxConversationMessages = max;
            return this;
        }

        @NonNull
        public Builder maxMessageChars(int max) {
            this.maxMessageChars = max;
            return this;
        }

        @NonNull
        public Builder maxToolOutputChars(int max) {
            this.maxToolOutputChars = max;
            return this;
        }

        @NonNull
        public Builder taskTimeoutMs(long timeoutMs) {
            this.taskTimeoutMs = timeoutMs;
            return this;
        }

        @NonNull
        public AgentConfig build() {
            return new AgentConfig(this);
        }
    }
}
