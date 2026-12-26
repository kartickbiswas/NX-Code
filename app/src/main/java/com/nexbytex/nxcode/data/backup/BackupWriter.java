package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

/**
 * Writes a backup file into a user-selected SAF folder. Reuses
 * {@link WorkspaceStorage#writeFileAtomic(String, String, String)}, which writes in place
 * when possible, verifies by read-back, and removes a newly created file when the write
 * cannot be verified. Existing backups are never overwritten: a numbered name is chosen.
 */
public final class BackupWriter {

    private static final int MAX_NAME_ATTEMPTS = 50;

    public enum Status {
        OK,
        MISSING,
        NO_PERMISSION,
        UNAVAILABLE,
        WRITE_FAILED
    }

    public static final class Result {
        private final Status status;
        private final String fileName;

        private Result(@NonNull Status status, @NonNull String fileName) {
            this.status = status;
            this.fileName = fileName;
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        /** Empty unless {@link #getStatus()} is {@link Status#OK}. */
        @NonNull
        public String getFileName() {
            return fileName;
        }

        public boolean isOk() {
            return status == Status.OK;
        }
    }

    private final WorkspaceStorage storage;

    public BackupWriter(@NonNull WorkspaceStorage storage) {
        this.storage = storage;
    }

    @NonNull
    public Result write(@NonNull String destinationTreeUri, @NonNull BackupManifest manifest) {
        TreeState tree = storage.checkTree(destinationTreeUri);
        switch (tree) {
            case MISSING:
                return new Result(Status.MISSING, "");
            case NO_PERMISSION:
                return new Result(Status.NO_PERMISSION, "");
            case ERROR:
                return new Result(Status.UNAVAILABLE, "");
            case OK:
            default:
                break;
        }
        String fileName = uniqueName(destinationTreeUri, manifest.suggestedFileName());
        if (fileName == null) {
            return new Result(Status.WRITE_FAILED, "");
        }
        if (!storage.writeFileAtomic(destinationTreeUri, fileName, manifest.toJson())) {
            return new Result(Status.WRITE_FAILED, "");
        }
        return new Result(Status.OK, fileName);
    }

    @Nullable
    private String uniqueName(@NonNull String treeUri, @NonNull String baseName) {
        String candidate = baseName;
        for (int attempt = 0; attempt < MAX_NAME_ATTEMPTS; attempt++) {
            if (!storage.fileExists(treeUri, candidate)) {
                return candidate;
            }
            candidate = numberedName(baseName, attempt + 2);
        }
        return null;
    }

    @NonNull
    private static String numberedName(@NonNull String baseName, int suffix) {
        int dot = baseName.lastIndexOf('.');
        if (dot <= 0) {
            return baseName + "-" + suffix;
        }
        return baseName.substring(0, dot) + "-" + suffix + baseName.substring(dot);
    }
}
