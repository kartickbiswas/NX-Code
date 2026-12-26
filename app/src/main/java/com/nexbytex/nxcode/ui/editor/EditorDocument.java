package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.context.EditorDocumentView;

/**
 * One open file in the editor: its identity in storage, its current text, and whether the
 * text has unsaved edits.
 *
 * <p>Identity is the pair of the parent directory's tree URI and the display name, because
 * that is the only stable handle the storage abstraction exposes for reading and writing a
 * single file. The document URI alone is not enough: SAF writes re-create the document, so
 * a previously resolved URI can go stale across a save.
 *
 * <p>Implements {@link EditorDocumentView} with its existing getters so the AI context
 * layer (Step 9) can read editor state through a narrow, Android-free boundary.
 */
public final class EditorDocument implements EditorDocumentView {

    private final String workspaceId;
    private final String parentTreeUri;
    private final String fileName;

    private String content;
    /** The content as of the last successful load or save; the dirty diff base. */
    private String savedContent;
    private boolean dirty;

    public EditorDocument(@NonNull String workspaceId, @NonNull String parentTreeUri,
                          @NonNull String fileName, @NonNull String content) {
        this.workspaceId = workspaceId;
        this.parentTreeUri = parentTreeUri;
        this.fileName = fileName;
        this.content = content;
        this.savedContent = content;
        this.dirty = false;
    }

    @NonNull
    public String getWorkspaceId() {
        return workspaceId;
    }

    @NonNull
    public String getParentTreeUri() {
        return parentTreeUri;
    }

    @NonNull
    @Override
    public String getFileName() {
        return fileName;
    }

    @NonNull
    @Override
    public String getContent() {
        return content;
    }

    /** The text as of the last load or save; the baseline a draft is restored against. */
    @NonNull
    public String getSavedContent() {
        return savedContent;
    }

    /** True when the text in memory differs from the last load or save. */
    @Override
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Replaces the in-memory text. The document is dirty exactly when the text differs
     * from the last load or save, so typing and then undoing an edit by hand returns the
     * document to clean instead of leaving a phantom unsaved state. Opening a file and
     * highlighting refreshes never route through here, so they cannot mark it dirty.
     */
    public void updateContent(@NonNull String newContent) {
        this.content = newContent;
        this.dirty = !newContent.equals(savedContent);
    }

    /** Marks the document as saved with its current text; storage already confirmed it. */
    public void markSaved() {
        markSaved(content);
    }

    /**
     * Records the text storage actually wrote. If the user kept typing while the write
     * was in flight, the difference from {@code writtenContent} keeps the document dirty —
     * what is on screen is newer than what reached disk.
     */
    public void markSaved(@NonNull String writtenContent) {
        this.savedContent = writtenContent;
        this.dirty = !content.equals(writtenContent);
    }
}
