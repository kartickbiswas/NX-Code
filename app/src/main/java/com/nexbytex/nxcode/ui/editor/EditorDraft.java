package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;

/**
 * One unsaved editor buffer captured for restart recovery. A draft is a snapshot, not a
 * live view: it keeps the edited text, the baseline it was edited from, and enough
 * identity to rebind a tab after the process dies. Nothing here touches workspace files.
 */
public final class EditorDraft {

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

    public EditorDraft(@NonNull String draftId, boolean fileBacked,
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
        this.selectionStart = Math.max(0, selectionStart);
        this.selectionEnd = Math.max(this.selectionStart, selectionEnd);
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

    public boolean isDirty() {
        return !content.equals(savedContent);
    }

    /** True when this draft belongs to the same stored file as {@code parent}/{@code name}. */
    public boolean matchesFile(@NonNull String parentTreeUri, @NonNull String fileName) {
        return fileBacked
                && this.parentTreeUri.equals(parentTreeUri)
                && this.fileName.equals(fileName);
    }
}
