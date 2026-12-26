package com.nexbytex.nxcode.data.workspace;

/**
 * User-facing workspace operation failures. Never surfaced as stack traces; each value maps
 * to an approved message resource at the UI boundary.
 */
public enum WorkspaceError {
    /** No storage location has been selected yet. */
    NO_STORAGE,
    /** Persisted SAF permission is missing or was refused. */
    PERMISSION_DENIED,
    /** Folder/file operation failed (provider error, I/O error, folder vanished). */
    STORAGE_FAILURE,
    /** Workspace name is empty or unusable. */
    INVALID_NAME,
    /** {@code .nxworkspace.json} is malformed or misses required fields. */
    INVALID_MANIFEST,
    /** Manifest declares a schemaVersion this build does not understand. */
    UNSUPPORTED_SCHEMA,
    /** The selected folder belongs to a different workspace. */
    DIFFERENT_WORKSPACE,
    /** The selected folder has no workspace metadata and needs explicit confirmation. */
    UNMARKED_FOLDER,
    /** The registry has no record with this id. */
    NOT_FOUND,
    /** Unexpected failure; details are logged, never shown to users. */
    UNKNOWN
}
