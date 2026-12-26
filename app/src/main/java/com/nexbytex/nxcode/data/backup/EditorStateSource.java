package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * Boundary between backup/restore and the app-private editor persistence. Backup capture
 * reads snapshots; restore writes them only when no snapshot exists for the target
 * workspace, so existing drafts are never discarded.
 */
public interface EditorStateSource {

    @NonNull
    BackupEditorState read(@NonNull String workspaceId);

    /** True when a session or draft snapshot file already exists for the workspace. */
    boolean hasExistingState(@NonNull String workspaceId);

    /**
     * Writes a restored snapshot. Never clears existing files; callers must check
     * {@link #hasExistingState(String)} first.
     *
     * @return true when every provided snapshot was written.
     */
    boolean writeState(@NonNull String workspaceId, @NonNull BackupSession session,
                       @NonNull List<BackupDraft> drafts);
}
