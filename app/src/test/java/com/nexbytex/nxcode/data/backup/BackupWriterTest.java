package com.nexbytex.nxcode.data.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

public class BackupWriterTest {

    private static final String DESTINATION = FakeWorkspaceStorage.ROOT + "/Backups";

    private FakeWorkspaceStorage storage;
    private BackupWriter writer;
    private BackupManifest manifest;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.addDirectory(DESTINATION);
        storage.grantPermission(DESTINATION);
        writer = new BackupWriter(storage);
        manifest = BackupTestFixtures.manifest(BackupTestFixtures.workspace(
                BackupTestFixtures.record("ws-1", 1, "Site", "r1")));
    }

    @Test
    public void writesReadableBackupIntoPickedFolder() {
        BackupWriter.Result result = writer.write(DESTINATION, manifest);

        assertTrue(result.isOk());
        assertNotNull(storage.fileContent(DESTINATION, result.getFileName()));
        BackupManifest.ParseResult parsed = BackupManifest.parse(
                storage.fileContent(DESTINATION, result.getFileName()));
        assertTrue(parsed.isOk());
        assertEquals(1, parsed.getManifest().getWorkspaceCount());
    }

    @Test
    public void neverOverwritesAnExistingBackup() {
        BackupWriter.Result first = writer.write(DESTINATION, manifest);
        BackupWriter.Result second = writer.write(DESTINATION, manifest);

        assertTrue(first.isOk());
        assertTrue(second.isOk());
        assertNotEquals(first.getFileName(), second.getFileName());
        assertNotNull(storage.fileContent(DESTINATION, first.getFileName()));
        assertNotNull(storage.fileContent(DESTINATION, second.getFileName()));
    }

    @Test
    public void missingDestinationIsReported() {
        storage.removeDirectory(DESTINATION);

        BackupWriter.Result result = writer.write(DESTINATION, manifest);

        assertEquals(BackupWriter.Status.MISSING, result.getStatus());
        assertTrue(result.getFileName().isEmpty());
    }

    @Test
    public void revokedPermissionIsReported() {
        storage.revokePermission(DESTINATION);

        BackupWriter.Result result = writer.write(DESTINATION, manifest);

        assertEquals(BackupWriter.Status.NO_PERMISSION, result.getStatus());
    }

    @Test
    public void failedWriteLeavesNoBackupFile() {
        storage.failWrites = true;

        BackupWriter.Result result = writer.write(DESTINATION, manifest);

        assertEquals(BackupWriter.Status.WRITE_FAILED, result.getStatus());
        for (FakeWorkspaceStorage.Child child : storage.listChildren(DESTINATION)) {
            assertNull(storage.fileContent(DESTINATION, child.getName()));
        }
    }

    @Test
    public void emptyManifestIsStillValid() {
        BackupManifest empty = new BackupManifest("1.0", BackupTestFixtures.NOW,
                Collections.emptyList());

        BackupWriter.Result result = writer.write(DESTINATION, empty);

        assertTrue(result.isOk());
        assertTrue(BackupManifest.parse(
                storage.fileContent(DESTINATION, result.getFileName())).isOk());
    }
}
