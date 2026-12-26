package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Result of validating a folder picked in Open Existing Project, before anything is written.
 */
public final class ImportPreview {

    public enum Mode {
        /** The folder is already registered; opening reuses the existing record. */
        ALREADY_REGISTERED,
        /** The folder holds a valid manifest whose workspace is not registered yet. */
        REGISTER,
        /** The folder has no manifest; it will be registered and get one. */
        CREATE,
        /** The manifest matches a registered workspace stored at a different location. */
        RECONNECT
    }

    private final Mode mode;
    private final String folderName;
    private final String folderPath;
    private final String folderType;
    private final String targetRecordId;
    private final WorkspaceManifest manifest;

    private ImportPreview(@NonNull Mode mode, @NonNull String folderName,
                          @NonNull String folderPath, @NonNull String folderType,
                          @Nullable String targetRecordId,
                          @Nullable WorkspaceManifest manifest) {
        this.mode = mode;
        this.folderName = folderName;
        this.folderPath = folderPath;
        this.folderType = folderType;
        this.targetRecordId = targetRecordId;
        this.manifest = manifest;
    }

    @NonNull
    public static ImportPreview of(@NonNull Mode mode, @NonNull String folderName,
                                   @NonNull String folderPath, @NonNull String folderType) {
        return new ImportPreview(mode, folderName, folderPath, folderType, null, null);
    }

    @NonNull
    public static ImportPreview withRecord(@NonNull Mode mode, @NonNull String folderName,
                                           @NonNull String folderPath,
                                           @NonNull String folderType,
                                           @NonNull String recordId) {
        return new ImportPreview(mode, folderName, folderPath, folderType, recordId, null);
    }

    @NonNull
    public static ImportPreview withManifest(@NonNull Mode mode, @NonNull String folderName,
                                             @NonNull String folderPath,
                                             @NonNull String folderType,
                                             @NonNull WorkspaceManifest manifest) {
        return new ImportPreview(mode, folderName, folderPath, folderType, null, manifest);
    }

    @NonNull
    public Mode getMode() {
        return mode;
    }

    @NonNull
    public String getFolderName() {
        return folderName;
    }

    @NonNull
    public String getFolderPath() {
        return folderPath;
    }

    @NonNull
    public String getFolderType() {
        return folderType;
    }

    @Nullable
    public String getTargetRecordId() {
        return targetRecordId;
    }

    @Nullable
    public WorkspaceManifest getManifest() {
        return manifest;
    }
}
