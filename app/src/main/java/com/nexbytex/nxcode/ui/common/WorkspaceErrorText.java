package com.nexbytex.nxcode.ui.common;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;

/** Maps workspace operation failures to approved user-facing message resources. */
public final class WorkspaceErrorText {

    private WorkspaceErrorText() {
    }

    @StringRes
    public static int messageOf(@NonNull WorkspaceError error) {
        switch (error) {
            case NO_STORAGE:
                return R.string.workspace_error_no_storage;
            case PERMISSION_DENIED:
                return R.string.workspace_error_permission;
            case STORAGE_FAILURE:
                return R.string.workspace_error_storage;
            case INVALID_NAME:
                return R.string.workspace_error_name;
            case INVALID_MANIFEST:
                return R.string.workspace_error_manifest;
            case UNSUPPORTED_SCHEMA:
                return R.string.workspace_error_schema;
            case DIFFERENT_WORKSPACE:
                return R.string.workspace_error_other_workspace;
            case UNMARKED_FOLDER:
                return R.string.workspace_error_unmarked_folder;
            case NOT_FOUND:
                return R.string.workspace_error_not_found;
            case UNKNOWN:
            default:
                return R.string.workspace_error_unknown;
        }
    }
}
