package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.TreeState;

/**
 * Pure reconciliation decision: maps verification inputs to the registry status.
 * Kept free of I/O so it is fully unit-testable.
 */
public final class WorkspaceReconciler {

    private WorkspaceReconciler() {
    }

    /**
     * @param hasRootUri          whether the registry record carries a rootUri
     * @param tree                result of checking the root tree
     * @param manifestStatus      parse result of {@code .nxworkspace.json} (ignored unless tree OK)
     * @param manifestIdMatches   whether the manifest id equals the registry id
     * @return the status to persist, or {@code null} when reconciliation should skip the record
     */
    @Nullable
    public static WorkspaceStatus decide(boolean hasRootUri, @NonNull TreeState tree,
                                         @NonNull WorkspaceManifest.Status manifestStatus,
                                         boolean manifestIdMatches) {
        if (!hasRootUri) {
            return null;
        }
        switch (tree) {
            case NO_PERMISSION:
                return WorkspaceStatus.RECOVERABLE;
            case MISSING:
                return WorkspaceStatus.MISSING;
            case ERROR:
                return WorkspaceStatus.UNVERIFIED;
            case OK:
            default:
                break;
        }
        if (manifestStatus != WorkspaceManifest.Status.OK) {
            return WorkspaceStatus.INVALID;
        }
        if (!manifestIdMatches) {
            return WorkspaceStatus.INVALID;
        }
        return WorkspaceStatus.READY;
    }
}
