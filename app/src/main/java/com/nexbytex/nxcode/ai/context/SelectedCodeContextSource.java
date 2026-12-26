package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;

import java.util.Objects;

/**
 * Context from an explicit editor selection. The selection text is captured at
 * construction — the moment the user chose to share it — so later selection or
 * buffer changes cannot alter what ends up in the request, and the full file is
 * never substituted when the selection is empty.
 */
public final class SelectedCodeContextSource implements AssemblableContextSource {

    private final String workspaceId;
    private final String fileName;
    @Nullable
    private final String relativePath;
    @Nullable
    private final String language;
    @Nullable
    private final String selectedText;

    public SelectedCodeContextSource(@Nullable String workspaceId,
                                     @Nullable EditorSelectionView selectionView,
                                     @NonNull String fileName) {
        this(workspaceId, selectionView, fileName, null, null);
    }

    /**
     * @param relativePath workspace-relative path for the label, or
     *                     {@code null} to use the bare file name
     * @param language     display name of the file's language, or {@code null}
     */
    public SelectedCodeContextSource(@Nullable String workspaceId,
                                     @Nullable EditorSelectionView selectionView,
                                     @NonNull String fileName,
                                     @Nullable String relativePath,
                                     @Nullable String language) {
        this.workspaceId = workspaceId == null ? "" : workspaceId;
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.relativePath = relativePath == null || relativePath.trim().isEmpty()
                ? null
                : relativePath.trim();
        this.language = language == null || language.trim().isEmpty()
                ? null
                : language.trim();
        String captured = selectionView == null
                ? null
                : selectionView.getSelectedText();
        this.selectedText = captured == null || captured.trim().isEmpty() ? null : captured;
    }

    @NonNull
    @Override
    public String getId() {
        return "editor.selection:" + label();
    }

    @NonNull
    @Override
    public AiContextKind getKind() {
        return AiContextKind.EDITOR;
    }

    @Nullable
    @Override
    public String getWorkspaceId() {
        return workspaceId.isEmpty() ? null : workspaceId;
    }

    /** Log-safe label: path and language only, never the selected text. */
    @NonNull
    @Override
    public String getDescription() {
        String base = "Selection in " + label();
        return language == null ? base : base + " (" + language + ")";
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        if (selectedText == null) {
            return ContextReadResult.unavailable();
        }
        return ContextReadResult.ok(selectedText);
    }

    @NonNull
    private String label() {
        return relativePath == null ? fileName : relativePath;
    }
}
