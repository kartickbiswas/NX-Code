package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiToolPermission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A user-facing grant/deny prompt for a tool that needs permissions the
 * current policy has not granted yet. Produced only in response to an explicit
 * user-invoked tool call — the model cannot trigger approvals, because it
 * cannot invoke tools at all (see {@link AgentCapabilities}).
 *
 * <p>{@code toString()} is log-safe: permission ids and the tool's display
 * name only, never arguments or content.</p>
 */
public final class AgentApprovalRequest {

    private final String taskId;
    private final String toolId;
    private final String toolDisplayName;
    private final Set<AiToolPermission> missingPermissions;
    private final String reason;

    public AgentApprovalRequest(@NonNull String taskId,
                                @NonNull String toolId,
                                @NonNull String toolDisplayName,
                                @NonNull Set<AiToolPermission> missingPermissions,
                                @NonNull String reason) {
        this.taskId = Objects.requireNonNull(taskId, "taskId");
        this.toolId = Objects.requireNonNull(toolId, "toolId");
        this.toolDisplayName = Objects.requireNonNull(toolDisplayName, "toolDisplayName");
        this.missingPermissions = Collections.unmodifiableSet(
                new LinkedHashSet<>(Objects.requireNonNull(missingPermissions,
                        "missingPermissions")));
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    @NonNull
    public String getTaskId() {
        return taskId;
    }

    @NonNull
    public String getToolId() {
        return toolId;
    }

    @NonNull
    public String getToolDisplayName() {
        return toolDisplayName;
    }

    /** The exact permissions a grant would add — nothing else. */
    @NonNull
    public Set<AiToolPermission> getMissingPermissions() {
        return missingPermissions;
    }

    @NonNull
    public String getReason() {
        return reason;
    }

    @NonNull
    public List<String> getMissingPermissionIds() {
        List<String> ids = new ArrayList<>();
        for (AiToolPermission permission : missingPermissions) {
            ids.add(permission.getId());
        }
        return Collections.unmodifiableList(ids);
    }

    @NonNull
    @Override
    public String toString() {
        return "AgentApprovalRequest{taskId=" + taskId + ", toolId=" + toolId
                + ", missing=" + getMissingPermissionIds() + "}";
    }
}
