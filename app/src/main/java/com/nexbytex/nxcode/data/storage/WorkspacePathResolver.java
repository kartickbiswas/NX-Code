package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Resolves a workspace-relative folder path to its tree URI through the storage
 * abstraction.
 *
 * <p>A child directory's tree URI must come from the provider: SAF document URIs have the
 * form {@code content://<authority>/tree/<treeId>/document/<documentId>}, so appending a
 * folder name to a parent URI produces a URI no provider can resolve (the query fails and
 * the folder appears unreadable). Callers must walk the path with
 * {@link WorkspaceStorage#resolveChildDirectory} instead of concatenating names.
 *
 * <p>Kept free of Android dependencies so the walk is unit testable on the JVM against the
 * fake storage, including document-style child URIs that concatenation can never produce.
 */
public final class WorkspacePathResolver {

    private WorkspacePathResolver() {
    }

    /**
     * Tree URI of the folder at {@code path} (names below the workspace root), or null
     * when the root is empty or any segment does not resolve to an existing directory.
     * An empty path returns the root itself. Resolution queries the provider once per
     * segment, so callers should run it off the main thread.
     */
    @Nullable
    public static String resolve(@NonNull WorkspaceStorage storage,
                                 @NonNull String rootUri,
                                 @NonNull List<String> path) {
        if (rootUri.isEmpty()) {
            return null;
        }
        String uri = rootUri;
        for (String segment : path) {
            String child = storage.resolveChildDirectory(uri, segment);
            if (child == null) {
                return null;
            }
            uri = child;
        }
        return uri;
    }
}
