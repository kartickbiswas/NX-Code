package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;

/**
 * One completed tool invocation shown in the assistant: the real, capped output
 * or the structured failure message. Nothing is synthesized.
 */
public final class AgentToolRun {

    private final String toolId;
    private final String label;
    private final String output;
    private final boolean success;
    private final long timestamp;

    public AgentToolRun(@NonNull String toolId, @NonNull String label,
                        @NonNull String output, boolean success, long timestamp) {
        this.toolId = toolId;
        this.label = label;
        this.output = output;
        this.success = success;
        this.timestamp = timestamp;
    }

    @NonNull
    public String getToolId() {
        return toolId;
    }

    @NonNull
    public String getLabel() {
        return label;
    }

    @NonNull
    public String getOutput() {
        return output;
    }

    public boolean isSuccess() {
        return success;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @NonNull
    @Override
    public String toString() {
        return "AgentToolRun{tool=" + toolId + ", success=" + success
                + ", chars=" + output.length() + "}";
    }
}
