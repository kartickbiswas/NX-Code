package com.nexbytex.nxcode.data.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Storage abstraction used by the workspace backend. All methods take document-tree URIs as
 * plain strings so the workspace logic stays testable on the JVM; only the SAF implementation
 * parses them into {@link android.net.Uri}s.
 *
 * <p>Implementations must never expose raw filesystem paths as the primary abstraction.
 */
public interface WorkspaceStorage {

    /** Checks existence + access for a tree URI without throwing. */
    @NonNull
    TreeState checkTree(@NonNull String treeUri);

    /** Takes read/write persistable permission for the tree. Returns true on success. */
    boolean takePersistablePermission(@NonNull String treeUri);

    /** Whether read+write persistable permission is currently held. */
    boolean hasPersistablePermission(@NonNull String treeUri);

    /** Releases a previously persisted permission (used when the storage root changes). */
    void releasePersistablePermission(@NonNull String treeUri);

    /** Human-readable location label for a tree URI (path-style, e.g. {@code Download/MyApp}). */
    @NonNull
    String describeTree(@NonNull String treeUri);

    /** Returns the child directory with exactly this name, creating it when absent. */
    @Nullable
    String getOrCreateDirectory(@NonNull String parentTreeUri, @NonNull String name);

    /** Returns a new child directory with a unique name derived from {@code desiredName}. */
    @Nullable
    String createUniqueDirectory(@NonNull String parentTreeUri, @NonNull String desiredName);

    /** Deletes a directory tree. Best effort; returns true when the directory is gone. */
    boolean deleteDirectory(@NonNull String treeUri);

    /** Reads a UTF-8 text file, or null when missing/unreadable. */
    @Nullable
    String readFile(@NonNull String treeUri, @NonNull String fileName);

    /**
     * Reads a file's raw bytes, or null when missing/unreadable. Used where UTF-8 text
     * decoding would corrupt content (for example preview image assets).
     */
    @Nullable
    byte[] readFileBytes(@NonNull String parentTreeUri, @NonNull String fileName);

    /**
     * Resolves the tree URI of an existing child directory, or null when it does not
     * exist. Read-only counterpart of {@link #getOrCreateDirectory}, so callers can walk
     * nested paths without creating anything.
     */
    @Nullable
    String resolveChildDirectory(@NonNull String parentTreeUri, @NonNull String name);

    /**
     * Writes a UTF-8 text file as safely as SAF allows: an existing file is written in
     * place (never deleted first, so a failed write leaves the previous content intact)
     * and a missing one is created directly under its final name (providers may normalize
     * display names, so no temp-swap). The result is verified by read-back; a file
     * created by this call and found mismatched is cleaned up. Returns true only when
     * the final file holds the content.
     */
    boolean writeFileAtomic(@NonNull String treeUri, @NonNull String fileName,
                            @NonNull String content);

    /**
     * Writes raw bytes to a file, creating it when absent and replacing the content when
     * present. Used by the terminal workspace mirror for binary files, where UTF-8 text
     * writes would corrupt bytes. Implementations that only support text may keep the
     * default (false); callers must surface that as an explicit unsupported operation.
     */
    default boolean writeFileBytes(@NonNull String treeUri, @NonNull String fileName,
                                   @NonNull byte[] bytes) {
        return false;
    }

    boolean fileExists(@NonNull String treeUri, @NonNull String fileName);

    boolean deleteFile(@NonNull String treeUri, @NonNull String fileName);

    /**
     * Lists the direct children of a directory. Order is implementation-defined; callers
     * sort for display. Returns an empty list for unreadable or missing directories.
     */
    @NonNull
    List<Child> listChildren(@NonNull String treeUri);

    /** A direct child of a directory: a file or a sub-directory. */
    final class Child {
        private final String name;
        private final boolean directory;
        private final String parentTreeUri;

        public Child(@NonNull String name, boolean directory) {
            this(name, directory, null);
        }

        public Child(@NonNull String name, boolean directory, @Nullable String parentTreeUri) {
            this.name = name;
            this.directory = directory;
            this.parentTreeUri = parentTreeUri;
        }

        @NonNull
        public String getName() {
            return name;
        }

        public boolean isDirectory() {
            return directory;
        }

        /**
         * Tree URI of the directory this child lives in, or null when the listing did not
         * record it. Callers that need to read or write the child out of context (for
         * example the editor) require this; callers operating on the current listing do not.
         */
        @Nullable
        public String getParentTreeUri() {
            return parentTreeUri;
        }
    }
}
