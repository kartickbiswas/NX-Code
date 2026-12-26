package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.Objects;

/**
 * Context from a workspace file named by its workspace-relative path, resolved
 * lazily against the workspace root at read time.
 *
 * <p>Used by the "include project files" preference, where the stored value is
 * a portable relative path rather than a device-bound tree URI. Directory
 * resolution therefore happens inside {@link #readContent()}, which the
 * assembler runs on its background thread — the main thread never touches SAF.
 *
 * <p>The read itself is delegated to {@link WorkspaceFileContextSource}, so the
 * permission check, sensitive-name refusal, binary sniffing and size limits are
 * exactly the ones the explicit picker already applies.</p>
 */
public final class ProjectPathContextSource implements AssemblableContextSource {

    /** Guards against a damaged preference producing an unbounded walk. */
    private static final int MAX_DEPTH = 12;

    private final String workspaceId;
    private final WorkspaceStorage storage;
    private final String rootTreeUri;
    private final String relativePath;

    public ProjectPathContextSource(@NonNull String workspaceId,
                                    @NonNull WorkspaceStorage storage,
                                    @NonNull String rootTreeUri,
                                    @NonNull String relativePath) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.rootTreeUri = Objects.requireNonNull(rootTreeUri, "rootTreeUri");
        this.relativePath = AiAutoContext.sanitizePath(relativePath);
    }

    @NonNull
    @Override
    public String getId() {
        // Same id as the picker's source, so the two paths de-duplicate.
        return "workspace.file:" + relativePath;
    }

    @NonNull
    @Override
    public AiContextKind getKind() {
        return AiContextKind.WORKSPACE;
    }

    @NonNull
    @Override
    public String getWorkspaceId() {
        return workspaceId;
    }

    /** Log-safe label: relative path only, never content or URIs. */
    @NonNull
    @Override
    public String getDescription() {
        return "Workspace file " + relativePath;
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        if (relativePath.isEmpty()) {
            return ContextReadResult.unavailable();
        }
        String[] segments = relativePath.split("/");
        if (segments.length == 0 || segments.length > MAX_DEPTH) {
            return ContextReadResult.unavailable();
        }
        String fileName = segments[segments.length - 1];
        if (SensitiveFileNames.isSensitive(fileName)) {
            return ContextReadResult.excluded();
        }
        if (!AiContextFileTypes.isSupported(fileName)) {
            return ContextReadResult.unsupported();
        }
        String tree = rootTreeUri;
        for (int i = 0; i < segments.length - 1; i++) {
            String child = storage.resolveChildDirectory(tree, segments[i]);
            if (child == null) {
                return ContextReadResult.missing();
            }
            tree = child;
        }
        WorkspaceFileContextSource delegate = new WorkspaceFileContextSource(
                workspaceId, storage, tree, fileName, relativePath, true);
        return delegate.readContent();
    }
}
