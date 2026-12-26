package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolResult;

import java.util.Objects;

/**
 * One lifecycle event delivered to an {@link AgentListener}. Immutable;
 * {@code toString()} prints only the kind and task id — never text deltas,
 * tool output or errors, so accidental logging of updates cannot leak model
 * output or file content.
 */
public final class AgentUpdate {

    /** Event discriminator. */
    public enum Kind {
        /** The task's state changed; {@link #getAgentState()} carries the new state. */
        STATE_CHANGED,
        /** A fragment of streamed assistant text; {@link #getText()} carries it. */
        TEXT_DELTA,
        /** A user-invoked tool call finished; {@link #getToolResult()} carries the outcome. */
        TOOL_RESULT,
        /** The session awaits the user's grant/deny decision; see {@link #getApprovalRequest()}. */
        APPROVAL_REQUEST
    }

    private final Kind kind;
    private final String taskId;
    @Nullable
    private final AgentState state;
    @Nullable
    private final String text;
    @Nullable
    private final AiToolInvocation invocation;
    @Nullable
    private final AiToolResult toolResult;
    @Nullable
    private final AgentApprovalRequest approvalRequest;

    private AgentUpdate(Kind kind, String taskId,
                        @Nullable AgentState state,
                        @Nullable String text,
                        @Nullable AiToolInvocation invocation,
                        @Nullable AiToolResult toolResult,
                        @Nullable AgentApprovalRequest approvalRequest) {
        this.kind = kind;
        this.taskId = taskId;
        this.state = state;
        this.text = text;
        this.invocation = invocation;
        this.toolResult = toolResult;
        this.approvalRequest = approvalRequest;
    }

    @NonNull
    public static AgentUpdate stateChanged(@NonNull String taskId, @NonNull AgentState state) {
        return new AgentUpdate(Kind.STATE_CHANGED, taskId,
                Objects.requireNonNull(state, "state"), null, null, null, null);
    }

    @NonNull
    public static AgentUpdate textDelta(@NonNull String taskId, @NonNull String text) {
        return new AgentUpdate(Kind.TEXT_DELTA, taskId, null,
                Objects.requireNonNull(text, "text"), null, null, null);
    }

    @NonNull
    public static AgentUpdate toolResult(@NonNull String taskId,
                                         @NonNull AiToolInvocation invocation,
                                         @NonNull AiToolResult result) {
        return new AgentUpdate(Kind.TOOL_RESULT, taskId, null, null,
                Objects.requireNonNull(invocation, "invocation"),
                Objects.requireNonNull(result, "result"), null);
    }

    @NonNull
    public static AgentUpdate approvalRequested(@NonNull String taskId,
                                                @NonNull AgentApprovalRequest request) {
        return new AgentUpdate(Kind.APPROVAL_REQUEST, taskId, null, null, null, null,
                Objects.requireNonNull(request, "request"));
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    @NonNull
    public String getTaskId() {
        return taskId;
    }

    @Nullable
    public AgentState getAgentState() {
        return state;
    }

    @Nullable
    public String getText() {
        return text;
    }

    @Nullable
    public AiToolInvocation getInvocation() {
        return invocation;
    }

    @Nullable
    public AiToolResult getToolResult() {
        return toolResult;
    }

    @Nullable
    public AgentApprovalRequest getApprovalRequest() {
        return approvalRequest;
    }

    /** Kind + task id only — never text, output or errors. */
    @NonNull
    @Override
    public String toString() {
        return "AgentUpdate{kind=" + kind + ", taskId=" + taskId + "}";
    }
}
