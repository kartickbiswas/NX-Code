package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

/**
 * Narrow, Android-free view of the open editor document, so the AI context
 * layer can read editor state without depending on the editor UI classes.
 * {@code EditorDocument} implements this directly with its existing getters.
 */
public interface EditorDocumentView {

    @NonNull
    String getFileName();

    @NonNull
    String getContent();

    /** True when the in-memory text has unsaved edits. */
    boolean isDirty();
}
