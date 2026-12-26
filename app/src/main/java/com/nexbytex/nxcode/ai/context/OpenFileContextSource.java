package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;

import java.util.Objects;

/**
 * Context from the currently open editor file. Constructed with the document
 * view at the moment the user explicitly selects "open file" context.
 *
 * <p>Two modes:</p>
 * <ul>
 *   <li><b>Snapshot</b> ({@code liveContent = false}) — content is captured at
 *       construction and re-verified at assembly time; if the document changed
 *       in between, the stale reference is rejected with
 *       {@link ContextReadResult#changed()} instead of silently sharing text
 *       the user never saw selected.</li>
 *   <li><b>Live</b> ({@code liveContent = true}) — assembly reads the
 *       document's current in-memory text, so unsaved edits made after the
 *       action are exactly what the model receives. Used by the AI assistant,
 *       where the user is sharing "the file as it is now".</li>
 * </ul>
 *
 * <p>Neither mode touches disk: the document view is the editor buffer.</p>
 */
public final class OpenFileContextSource implements AssemblableContextSource {

    private final String workspaceId;
    @Nullable
    private final EditorDocumentView document;
    private final String fileName;
    @Nullable
    private final String snapshot;
    private final boolean dirty;
    @Nullable
    private final String relativePath;
    @Nullable
    private final String language;
    private final boolean liveContent;

    public OpenFileContextSource(@Nullable String workspaceId,
                                 @Nullable EditorDocumentView document) {
        this(workspaceId, document, null, null, false);
    }

    /**
     * @param relativePath workspace-relative path for the label, or
     *                     {@code null} to use the bare file name
     * @param language     display name of the file's language, or {@code null}
     * @param liveContent  read the document's current text at assembly time
     *                     instead of the construction-time snapshot
     */
    public OpenFileContextSource(@Nullable String workspaceId,
                                 @Nullable EditorDocumentView document,
                                 @Nullable String relativePath,
                                 @Nullable String language,
                                 boolean liveContent) {
        this.workspaceId = workspaceId == null ? "" : workspaceId;
        this.document = document;
        if (document == null) {
            this.fileName = "";
            this.snapshot = null;
            this.dirty = false;
        } else {
            this.fileName = Objects.requireNonNull(document.getFileName(), "fileName");
            this.snapshot = document.getContent();
            this.dirty = document.isDirty();
        }
        this.relativePath = relativePath == null || relativePath.trim().isEmpty()
                ? null
                : relativePath.trim();
        this.language = language == null || language.trim().isEmpty()
                ? null
                : language.trim();
        this.liveContent = liveContent;
    }

    @NonNull
    @Override
    public String getId() {
        return fileName.isEmpty() ? "editor.open-file" : "editor.open-file:" + label();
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

    /** Log-safe label: path, language and dirty flag only, never content. */
    @NonNull
    @Override
    public String getDescription() {
        if (fileName.isEmpty()) {
            return "Open file (none)";
        }
        StringBuilder label = new StringBuilder("Open file ").append(label());
        if (language != null) {
            label.append(" (").append(language).append(')');
        }
        if (dirty) {
            label.append(" (edited)");
        }
        return label.toString();
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        if (document == null) {
            return ContextReadResult.unavailable();
        }
        String current = document.getContent();
        if (current == null) {
            return ContextReadResult.unavailable();
        }
        if (liveContent) {
            return ContextReadResult.ok(current);
        }
        if (!current.equals(snapshot)) {
            return ContextReadResult.changed();
        }
        return ContextReadResult.ok(current);
    }

    @NonNull
    private String label() {
        return relativePath == null ? fileName : relativePath;
    }
}
