package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Storage operations needed by the file explorer beyond {@link WorkspaceStorage}'s original
 * surface. Implemented by {@link SafWorkspaceStorage} for the app and by the JVM fakes in
 * tests. Implementations must never throw; failures are reported through return values so
 * the explorer can surface them instead of silently claiming success.
 */
public interface WorkspaceFileOps {

    /**
     * Renames a document (file or directory) inside {@code parentTreeUri}. Returns the
     * renamed document's tree URI, or null on failure (missing source, name collision,
     * missing permission, provider refusal).
     */
    @Nullable
    String renameDocument(@NonNull String parentTreeUri, @NonNull String currentName,
                          @NonNull String newName);

    /**
     * Copies a direct child of {@code sourceParentUri} into {@code targetParentUri}. When a
     * document with the same name exists at the destination, implementations must not
     * silently overwrite it; they fail and return null. Copying a folder into itself or one
     * of its own descendants is likewise refused (returning null), because providers cannot
     * copy a tree into its own subtree. Returns the copy's tree URI.
     */
    @Nullable
    String copyChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                     @NonNull String targetParentUri);

    /**
     * Moves a direct child of {@code sourceParentUri} into {@code targetParentUri} by
     * rename. Returns the moved document's tree URI, or null on failure (including name
     * collisions at the destination and attempts to move a folder into itself or one of
     * its own descendants, which implementations must refuse).
     */
    @Nullable
    String moveChild(@NonNull String sourceParentUri, @NonNull String sourceName,
                     @NonNull String targetParentUri);

    /**
     * Reads the byte size of a direct child file, or -1 when unknown/unavailable.
     */
    long fileSizeBytes(@NonNull String parentTreeUri, @NonNull String fileName);
}
