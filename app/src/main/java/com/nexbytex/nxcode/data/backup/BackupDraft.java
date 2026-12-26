package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;

/**
 * Recoverable editor draft captured in a backup. Mirrors the persisted draft snapshot but
 * lives in the data layer so backup/restore does not depend on editor UI classes.
 */
public final class BackupDraft {

    private final String draftId;
    private final boolean fileBacked;
    private final String parentTreeUri;
    private final String fileName;
    private final String displayName;
    private final String content;
    private final String savedContent;
    private final int selectionStart;
    private final int selectionEnd;
    private final long updatedAt;

    public BackupDraft(@NonNull String draftId, boolean fileBacked,
                       @NonNull String parentTreeUri, @NonNull String fileName,
                       @NonNull String displayName, @NonNull String content,
                       @NonNull String savedContent, int selectionStart, int selectionEnd,
                       long updatedAt) {
        this.draftId = draftId;
        this.fileBacked = fileBacked;
        this.parentTreeUri = parentTreeUri;
        this.fileName = fileName;
        this.displayName = displayName;
        this.content = content;
        this.savedContent = savedContent;
        this.selectionStart = selectionStart;
        this.selectionEnd = selectionEnd;
        this.updatedAt = updatedAt;
    }

    @NonNull
    public String getDraftId() {
        return draftId;
    }

    public boolean isFileBacked() {
        return fileBacked;
    }

    @NonNull
    public String getParentTreeUri() {
        return parentTreeUri;
    }

    @NonNull
    public String getFileName() {
        return fileName;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @NonNull
    public String getContent() {
        return content;
    }

    @NonNull
    public String getSavedContent() {
        return savedContent;
    }

    public int getSelectionStart() {
        return selectionStart;
    }

    public int getSelectionEnd() {
        return selectionEnd;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}
