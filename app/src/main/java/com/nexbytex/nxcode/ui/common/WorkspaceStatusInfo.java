package com.nexbytex.nxcode.ui.common;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

/**
 * Single source of truth for how a workspace lifecycle status is described and which
 * recovery actions it offers. The mapping returns resource ids instead of resolved strings
 * so it stays free of Android runtime state and can be unit-tested.
 */
public final class WorkspaceStatusInfo {

    public enum Action {
        NONE,
        REPAIR_METADATA,
        RETRY_VERIFICATION,
        LOCATE_FOLDER
    }

    private WorkspaceStatusInfo() {
    }

    @StringRes
    public static int labelRes(@NonNull WorkspaceStatus status) {
        switch (status) {
            case MISSING:
                return R.string.status_missing;
            case UNVERIFIED:
                return R.string.status_unverified;
            case INVALID:
                return R.string.status_invalid;
            case RECOVERABLE:
                return R.string.status_recoverable;
            case OFFLINE:
                return R.string.status_offline;
            case STORAGE_UNAVAILABLE:
                return R.string.status_storage_unavailable;
            case NEEDS_ATTENTION:
                return R.string.status_needs_attention;
            case READY:
            default:
                return R.string.status_ready;
        }
    }

    /** One-line explanation for a non-READY row; 0 means no hint is needed. */
    @StringRes
    public static int hintRes(@NonNull WorkspaceStatus status) {
        switch (status) {
            case MISSING:
                return R.string.recovery_short_missing;
            case UNVERIFIED:
                return R.string.recovery_short_unverified;
            case INVALID:
                return R.string.recovery_short_invalid;
            case RECOVERABLE:
                return R.string.recovery_short_recoverable;
            case OFFLINE:
                return R.string.recovery_short_offline;
            case STORAGE_UNAVAILABLE:
                return R.string.recovery_short_storage_unavailable;
            case NEEDS_ATTENTION:
                return R.string.recovery_short_needs_attention;
            case READY:
            default:
                return 0;
        }
    }

    @StringRes
    public static int messageRes(@NonNull WorkspaceStatus status) {
        switch (status) {
            case MISSING:
                return R.string.recovery_missing_message;
            case RECOVERABLE:
                return R.string.recovery_recoverable_message;
            case OFFLINE:
                return R.string.recovery_offline_message;
            case UNVERIFIED:
                return R.string.recovery_unverified_message;
            case INVALID:
                return R.string.recovery_invalid_message;
            case STORAGE_UNAVAILABLE:
                return R.string.recovery_storage_unavailable_message;
            case NEEDS_ATTENTION:
            case READY:
            default:
                return R.string.recovery_generic_message;
        }
    }

    @ColorRes
    public static int colorRes(@NonNull WorkspaceStatus status) {
        if (status == WorkspaceStatus.READY) {
            return R.color.nx_success;
        }
        if (status == WorkspaceStatus.INVALID) {
            return R.color.nx_error;
        }
        return R.color.nx_warning;
    }

    @StringRes
    public static int actionLabelRes(@NonNull Action action) {
        switch (action) {
            case REPAIR_METADATA:
                return R.string.menu_repair_metadata;
            case RETRY_VERIFICATION:
                return R.string.recovery_retry_action;
            case LOCATE_FOLDER:
                return R.string.menu_locate_folder;
            case NONE:
            default:
                return 0;
        }
    }

    /**
     * The action that fixes the status: reconnect for missing access, verify again for a
     * transient failure, or repair damaged metadata.
     */
    @NonNull
    public static Action primaryAction(@NonNull WorkspaceStatus status) {
        switch (status) {
            case INVALID:
                return Action.REPAIR_METADATA;
            case UNVERIFIED:
                return Action.RETRY_VERIFICATION;
            case MISSING:
            case RECOVERABLE:
            case OFFLINE:
            case STORAGE_UNAVAILABLE:
            case NEEDS_ATTENTION:
                return Action.LOCATE_FOLDER;
            case READY:
            default:
                return Action.NONE;
        }
    }

    @NonNull
    public static Action secondaryAction(@NonNull WorkspaceStatus status) {
        switch (status) {
            case INVALID:
            case UNVERIFIED:
                return Action.LOCATE_FOLDER;
            case MISSING:
            case RECOVERABLE:
            case OFFLINE:
            case STORAGE_UNAVAILABLE:
            case NEEDS_ATTENTION:
                return Action.RETRY_VERIFICATION;
            case READY:
            default:
                return Action.NONE;
        }
    }

    /**
     * File deletion is only safe when the folder is currently reachable. A READY record
     * without a root URI is registry-only and can only be removed from the registry.
     */
    public static boolean canDeleteFiles(@Nullable WorkspaceRecord record) {
        if (record == null || record.getStatus() != WorkspaceStatus.READY) {
            return false;
        }
        String root = record.getRootUri();
        return root != null && !root.isEmpty();
    }
}
