package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

/**
 * Pure launch-resume decision. A remembered workspace reopens only while it is still a
 * registered, READY workspace whose folder is accessible; anything else keeps the user on
 * Home so the existing recovery UI can explain the state. A pointer to a record that no
 * longer exists is cleared because there is nothing left to recover.
 */
public final class WorkspaceResumeDecider {

    public enum Action {
        /** Nothing remembered; stay on Home. */
        NONE,
        /** The remembered record is gone; clear the pointer and stay on Home. */
        CLEAR_POINTER,
        /** A record exists but cannot be opened safely right now. */
        STAY_HOME,
        /** Reopen the remembered workspace. */
        RESUME
    }

    private WorkspaceResumeDecider() {
    }

    /**
     * The launch preference is the user's consent to reopen anything at all; without it
     * the stored pointer is neither consulted nor cleared.
     */
    public static boolean shouldCheck(boolean rememberLastWorkspace,
                                      @Nullable String rememberedWorkspaceId) {
        return rememberLastWorkspace
                && rememberedWorkspaceId != null
                && !rememberedWorkspaceId.isEmpty();
    }

    @NonNull
    public static Action decide(@Nullable String rememberedWorkspaceId,
                                @Nullable WorkspaceRecord record,
                                boolean treeAccessible) {
        if (rememberedWorkspaceId == null || rememberedWorkspaceId.isEmpty()) {
            return Action.NONE;
        }
        if (record == null || !rememberedWorkspaceId.equals(record.getId())) {
            return Action.CLEAR_POINTER;
        }
        String root = record.getRootUri();
        if (root == null || root.isEmpty()) {
            return Action.STAY_HOME;
        }
        if (record.getStatus() != WorkspaceStatus.READY) {
            return Action.STAY_HOME;
        }
        return treeAccessible ? Action.RESUME : Action.STAY_HOME;
    }
}
