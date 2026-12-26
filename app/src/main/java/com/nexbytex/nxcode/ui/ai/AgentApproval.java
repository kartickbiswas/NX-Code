package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One pending tool approval shown in the assistant. The token identifies this
 * exact request: a decision for an older token must never resolve a newer one.
 *
 * <p>{@code toString()} is summary-only — arguments and content are never
 * included.</p>
 */
public final class AgentApproval {

    private final long token;
    private final String toolId;
    private final String displayName;
    @Nullable
    private final String target;
    private final List<String> permissionIds;
    private final String reason;
    private final long timestamp;

    public AgentApproval(long token, @NonNull String toolId, @NonNull String displayName,
                         @Nullable String target, @NonNull List<String> permissionIds,
                         @NonNull String reason, long timestamp) {
        this.token = token;
        this.toolId = toolId;
        this.displayName = displayName;
        this.target = target;
        this.permissionIds = Collections.unmodifiableList(new ArrayList<>(permissionIds));
        this.reason = reason;
        this.timestamp = timestamp;
    }

    public long getToken() {
        return token;
    }

    @NonNull
    public String getToolId() {
        return toolId;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    /** Plain workspace file name the tool will read, when the action names one. */
    @Nullable
    public String getTarget() {
        return target;
    }

    @NonNull
    public List<String> getPermissionIds() {
        return permissionIds;
    }

    @NonNull
    public String getReason() {
        return reason;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @NonNull
    @Override
    public String toString() {
        return "AgentApproval{token=" + token + ", tool=" + toolId
                + ", permissions=" + permissionIds.size() + "}";
    }
}
