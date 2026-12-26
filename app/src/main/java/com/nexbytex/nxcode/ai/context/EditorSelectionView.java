package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

/**
 * Narrow, Android-free view of the editor's current text selection.
 * {@code EditorSurfaceView} implements this with a minimal accessor over the
 * platform's TextView selection state.
 */
public interface EditorSelectionView {

    /**
     * The currently selected text, or an empty string when nothing is
     * selected. Must never be {@code null}.
     */
    @NonNull
    String getSelectedText();
}
