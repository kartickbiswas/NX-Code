package com.nexbytex.nxcode.ai.agent.tools;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiTool;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Read-only tool returning minimal workspace metadata: the workspace id and
 * the current tree-access state. Requires
 * {@link AiToolPermission#WORKSPACE_READ}.
 *
 * <p>Deliberately exposes nothing else — no paths, no {@code content://} URIs,
 * no child listings — so model output driven by this tool cannot leak the
 * user's storage layout.</p>
 */
public final class WorkspaceInfoTool implements AiTool {

    public static final String ID = "agent.workspace_info";

    private static final String DISPLAY_NAME = "Workspace info";

    @Nullable
    private final WorkspaceStorage storage;
    @NonNull
    private final String workspaceId;
    @Nullable
    private final String parentTreeUri;

    public WorkspaceInfoTool(@Nullable WorkspaceStorage storage,
                             @NonNull String workspaceId,
                             @Nullable String parentTreeUri) {
        if (workspaceId == null) {
            throw new IllegalArgumentException("workspaceId must not be null");
        }
        this.storage = storage;
        this.workspaceId = workspaceId;
        this.parentTreeUri = parentTreeUri;
    }

    @NonNull
    @Override
    public String getId() {
        return ID;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return DISPLAY_NAME;
    }

    @NonNull
    @Override
    public Set<AiToolPermission> getRequiredPermissions() {
        return Collections.unmodifiableSet(EnumSet.of(AiToolPermission.WORKSPACE_READ));
    }

    @Override
    public boolean isAvailable() {
        return storage != null && parentTreeUri != null && !parentTreeUri.trim().isEmpty();
    }

    @NonNull
    @Override
    public AiToolResult execute(@NonNull AiToolInvocation invocation) {
        WorkspaceStorage current = storage;
        String tree = parentTreeUri;
        if (current == null || tree == null || tree.trim().isEmpty()) {
            return AiToolResult.failure(
                    AiError.of(AiErrorCode.TOOL_UNAVAILABLE, "No workspace is open"));
        }
        TreeState state = current.checkTree(tree);
        // Id + access state only: never paths, URIs or listings.
        String output = "workspace=" + workspaceId + "\ntree=" + state.name();
        return AiToolResult.success(output);
    }
}
