package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ui.ide.IdeSessionViewModel;

/**
 * Resolves where an untitled editor document should be created. The folder selected in
 * the explorer wins, including nested folders; the workspace root is only a fallback for
 * shells where the explorer has not reported a folder yet. A folder the explorer knows
 * about but cannot resolve is refused instead of silently falling back to the root, so a
 * save never lands somewhere the user did not choose.
 */
final class SaveAsDestination {

    @Nullable
    private final String parentTreeUri;
    private final String path;
    @StringRes
    private final int errorRes;

    private SaveAsDestination(@Nullable String parentTreeUri, @NonNull String path,
                              @StringRes int errorRes) {
        this.parentTreeUri = parentTreeUri;
        this.path = path;
        this.errorRes = errorRes;
    }

    @NonNull
    static SaveAsDestination resolve(@Nullable IdeSessionViewModel.FolderContext folder,
                                     @NonNull String workspaceId,
                                     @Nullable String rootUri) {
        if (folder != null && folder.belongsTo(workspaceId)) {
            if (folder.getFolderUri() == null) {
                // The explorer selected this folder, so falling back to the root would
                // create the file somewhere the user did not ask for.
                return new SaveAsDestination(null, folder.getPath(),
                        folder.getPath().isEmpty()
                                ? R.string.toast_save_failed
                                : R.string.editor_save_as_folder_unavailable);
            }
            return new SaveAsDestination(folder.getFolderUri(), folder.getPath(), 0);
        }
        if (rootUri != null && !rootUri.isEmpty()) {
            return new SaveAsDestination(rootUri, "", 0);
        }
        return new SaveAsDestination(null, "", R.string.toast_save_failed);
    }

    boolean isAvailable() {
        return parentTreeUri != null;
    }

    @Nullable
    String getParentTreeUri() {
        return parentTreeUri;
    }

    /** Path below the workspace root; empty means the root itself. */
    @NonNull
    String getPath() {
        return path;
    }

    @StringRes
    int getErrorRes() {
        return errorRes;
    }
}
