package com.nexbytex.nxcode.ui.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.backup.BackupManifest;
import com.nexbytex.nxcode.data.backup.BackupWriter;
import com.nexbytex.nxcode.data.backup.RestorePlanner;
import com.nexbytex.nxcode.data.backup.RestoreService;

/**
 * One-shot state for the backup/restore workflow. Every terminal state is explicit so the
 * screen can distinguish a real success from a partial restore or a failed write.
 */
public final class StorageBackupUiState {

    public enum Kind {
        IDLE,
        BACKING_UP,
        READING_BACKUP,
        RESTORING,
        BACKUP_DONE,
        PREVIEW,
        RESTORE_DONE,
        ERROR
    }

    public enum Error {
        BACKUP,
        DOCUMENT_UNREADABLE,
        DOCUMENT_TOO_LARGE,
        INVALID_BACKUP,
        UNSUPPORTED_VERSION,
        RESTORE
    }

    private final Kind kind;
    private final BackupWriter.Result backupResult;
    private final BackupWriter.Status backupFailure;
    private final BackupManifest.Status parseStatus;
    private final BackupManifest manifest;
    private final RestorePlanner plan;
    private final RestoreService.Result restoreResult;
    private final Error error;
    private final int settingsApplied;
    private final boolean settingsRequested;

    private StorageBackupUiState(@NonNull Kind kind,
                                 @Nullable BackupWriter.Result backupResult,
                                 @Nullable BackupWriter.Status backupFailure,
                                 @Nullable BackupManifest.Status parseStatus,
                                 @Nullable BackupManifest manifest,
                                 @Nullable RestorePlanner plan,
                                 @Nullable RestoreService.Result restoreResult,
                                 @Nullable Error error) {
        this(kind, backupResult, backupFailure, parseStatus, manifest, plan, restoreResult,
                error, 0, false);
    }

    private StorageBackupUiState(@NonNull Kind kind,
                                 @Nullable BackupWriter.Result backupResult,
                                 @Nullable BackupWriter.Status backupFailure,
                                 @Nullable BackupManifest.Status parseStatus,
                                 @Nullable BackupManifest manifest,
                                 @Nullable RestorePlanner plan,
                                 @Nullable RestoreService.Result restoreResult,
                                 @Nullable Error error,
                                 int settingsApplied,
                                 boolean settingsRequested) {
        this.kind = kind;
        this.backupResult = backupResult;
        this.backupFailure = backupFailure;
        this.parseStatus = parseStatus;
        this.manifest = manifest;
        this.plan = plan;
        this.restoreResult = restoreResult;
        this.error = error;
        this.settingsApplied = settingsApplied;
        this.settingsRequested = settingsRequested;
    }

    @NonNull
    public static StorageBackupUiState idle() {
        return new StorageBackupUiState(Kind.IDLE, null, null, null, null, null, null, null);
    }

    @NonNull
    public static StorageBackupUiState backingUp() {
        return new StorageBackupUiState(Kind.BACKING_UP, null, null, null, null, null, null,
                null);
    }

    @NonNull
    public static StorageBackupUiState readingBackup() {
        return new StorageBackupUiState(Kind.READING_BACKUP, null, null, null, null, null,
                null, null);
    }

    @NonNull
    public static StorageBackupUiState restoring() {
        return new StorageBackupUiState(Kind.RESTORING, null, null, null, null, null, null,
                null);
    }

    @NonNull
    public static StorageBackupUiState backupDone(@NonNull BackupWriter.Result result,
                                                  @NonNull BackupManifest manifest) {
        return new StorageBackupUiState(Kind.BACKUP_DONE, result, null, null, manifest, null,
                null, null);
    }

    @NonNull
    public static StorageBackupUiState preview(@NonNull BackupManifest manifest,
                                               @NonNull RestorePlanner plan) {
        return new StorageBackupUiState(Kind.PREVIEW, null, null, null, manifest, plan, null,
                null);
    }

    @NonNull
    public static StorageBackupUiState restoreDone(
            @NonNull RestoreService.Result result) {
        return restoreDone(result, 0, false);
    }

    @NonNull
    public static StorageBackupUiState restoreDone(
            @NonNull RestoreService.Result result, int settingsApplied,
            boolean settingsRequested) {
        return new StorageBackupUiState(Kind.RESTORE_DONE, null, null, null, null, null,
                result, null, settingsApplied, settingsRequested);
    }

    @NonNull
    public static StorageBackupUiState backupError(
            @NonNull BackupWriter.Status failure) {
        return new StorageBackupUiState(Kind.ERROR, null, failure, null, null, null, null,
                Error.BACKUP);
    }

    @NonNull
    public static StorageBackupUiState documentError(@NonNull Error error) {
        return new StorageBackupUiState(Kind.ERROR, null, null, null, null, null, null,
                error);
    }

    @NonNull
    public static StorageBackupUiState invalidBackup(@NonNull BackupManifest.Status status) {
        return new StorageBackupUiState(Kind.ERROR, null, null, status, null, null, null,
                status == BackupManifest.Status.UNSUPPORTED_SCHEMA
                        ? Error.UNSUPPORTED_VERSION : Error.INVALID_BACKUP);
    }

    @NonNull
    public static StorageBackupUiState restoreError() {
        return new StorageBackupUiState(Kind.ERROR, null, null, null, null, null, null,
                Error.RESTORE);
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    public boolean isWorking() {
        return kind == Kind.BACKING_UP || kind == Kind.READING_BACKUP
                || kind == Kind.RESTORING;
    }

    @Nullable
    public BackupWriter.Result getBackupResult() {
        return backupResult;
    }

    @Nullable
    public BackupWriter.Status getBackupFailure() {
        return backupFailure;
    }

    @Nullable
    public BackupManifest.Status getParseStatus() {
        return parseStatus;
    }

    @Nullable
    public BackupManifest getManifest() {
        return manifest;
    }

    @Nullable
    public RestorePlanner getPlan() {
        return plan;
    }

    @Nullable
    public RestoreService.Result getRestoreResult() {
        return restoreResult;
    }

    @Nullable
    public Error getError() {
        return error;
    }

    /** Number of app preferences applied after an explicit restore confirmation. */
    public int getSettingsApplied() {
        return settingsApplied;
    }

    /** True when the user asked to restore app settings, even if none changed. */
    public boolean isSettingsRequested() {
        return settingsRequested;
    }
}
