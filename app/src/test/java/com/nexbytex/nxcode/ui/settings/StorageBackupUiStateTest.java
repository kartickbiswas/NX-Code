package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.backup.BackupManifest;
import com.nexbytex.nxcode.data.backup.BackupWriter;
import com.nexbytex.nxcode.data.backup.RestoreService;

import org.junit.Test;

public class StorageBackupUiStateTest {

    @Test
    public void workingKindsExposeProgressOnly() {
        assertTrue(StorageBackupUiState.backingUp().isWorking());
        assertTrue(StorageBackupUiState.readingBackup().isWorking());
        assertTrue(StorageBackupUiState.restoring().isWorking());
        assertFalse(StorageBackupUiState.idle().isWorking());
        assertEquals(StorageBackupUiState.Kind.BACKING_UP,
                StorageBackupUiState.backingUp().getKind());
    }

    @Test
    public void backupFailureKeepsWriterStatus() {
        StorageBackupUiState state =
                StorageBackupUiState.backupError(BackupWriter.Status.NO_PERMISSION);

        assertEquals(StorageBackupUiState.Kind.ERROR, state.getKind());
        assertEquals(StorageBackupUiState.Error.BACKUP, state.getError());
        assertSame(BackupWriter.Status.NO_PERMISSION, state.getBackupFailure());
        assertFalse(state.isWorking());
        assertNull(state.getManifest());
    }

    @Test
    public void newerSchemaMapsToVersionError() {
        StorageBackupUiState state = StorageBackupUiState.invalidBackup(
                BackupManifest.Status.UNSUPPORTED_SCHEMA);

        assertEquals(StorageBackupUiState.Error.UNSUPPORTED_VERSION, state.getError());
        assertEquals(BackupManifest.Status.UNSUPPORTED_SCHEMA, state.getParseStatus());
    }

    @Test
    public void malformedAndInvalidBackupsMapToInvalidFileError() {
        assertEquals(StorageBackupUiState.Error.INVALID_BACKUP,
                StorageBackupUiState.invalidBackup(BackupManifest.Status.MALFORMED).getError());
        assertEquals(StorageBackupUiState.Error.INVALID_BACKUP,
                StorageBackupUiState.invalidBackup(
                        BackupManifest.Status.INVALID_FIELDS).getError());
    }

    @Test
    public void restoreDoneReportsSettingsOutcome() {
        RestoreService.Result result = new RestoreService.Result();

        StorageBackupUiState withSettings =
                StorageBackupUiState.restoreDone(result, 4, true);
        StorageBackupUiState withoutSettings = StorageBackupUiState.restoreDone(result);

        assertEquals(StorageBackupUiState.Kind.RESTORE_DONE, withSettings.getKind());
        assertEquals(4, withSettings.getSettingsApplied());
        assertTrue(withSettings.isSettingsRequested());
        assertEquals(0, withoutSettings.getSettingsApplied());
        assertFalse(withoutSettings.isSettingsRequested());
    }

    @Test
    public void documentAndRestoreErrorsAreDistinct() {
        assertEquals(StorageBackupUiState.Error.DOCUMENT_UNREADABLE,
                StorageBackupUiState.documentError(
                        StorageBackupUiState.Error.DOCUMENT_UNREADABLE).getError());
        assertEquals(StorageBackupUiState.Error.DOCUMENT_TOO_LARGE,
                StorageBackupUiState.documentError(
                        StorageBackupUiState.Error.DOCUMENT_TOO_LARGE).getError());
        assertEquals(StorageBackupUiState.Error.RESTORE,
                StorageBackupUiState.restoreError().getError());
    }
}
