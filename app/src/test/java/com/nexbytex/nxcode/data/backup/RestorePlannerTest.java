package com.nexbytex.nxcode.data.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class RestorePlannerTest {

    @Test
    public void flagsIdNumberAndRootConflictsIndependently() {
        WorkspaceRecord existing = BackupTestFixtures.record("existing-id", 1, "Existing",
                "content://root/existing");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("existing-id", 9, "Id", "content://root/id")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("number-only", 1, "Number",
                                "content://root/number")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("root-only", 3, "Root",
                                "content://root/existing")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("clean", 4, "Clean",
                                "content://root/clean")));

        RestorePlanner planner = RestorePlanner.plan(manifest, Collections.singletonList(existing));
        List<RestorePlanner.Item> items = planner.getItems();

        assertEquals(4, items.size());

        assertTrue(items.get(0).hasIdConflict());
        assertFalse(items.get(0).hasNumberConflict());
        assertFalse(items.get(0).hasRootConflict());

        assertFalse(items.get(1).hasIdConflict());
        assertTrue(items.get(1).hasNumberConflict());
        assertFalse(items.get(1).hasRootConflict());

        assertFalse(items.get(2).hasIdConflict());
        assertFalse(items.get(2).hasNumberConflict());
        assertTrue(items.get(2).hasRootConflict());

        assertFalse(items.get(3).hasConflict());
    }

    @Test
    public void countsConflictsAndCleanEntries() {
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("a", 1, "A", "content://root/a")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("b", 2, "B", "content://root/b")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("c", 3, "C", "content://root/c")));
        WorkspaceRecord existing = BackupTestFixtures.record("a", 2, "Existing",
                "content://root/c");

        RestorePlanner planner = RestorePlanner.plan(manifest, Collections.singletonList(existing));

        assertEquals(3, planner.getWorkspaceCount());
        assertEquals(3, planner.getConflictCount());
        assertEquals(0, planner.getCleanCount());
    }

    @Test
    public void nullRootNeverConflicts() {
        WorkspaceRecord existing = BackupTestFixtures.record("existing", 1, "Existing", null);
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("backup", 2, "Backup", null)));

        RestorePlanner planner = RestorePlanner.plan(manifest, Collections.singletonList(existing));

        assertFalse(planner.getItems().get(0).hasRootConflict());
        assertEquals(0, planner.getConflictCount());
    }

    @Test
    public void emptyManifestPlansNothing() {
        RestorePlanner planner = RestorePlanner.plan(BackupTestFixtures.manifest(),
                Collections.singletonList(
                        BackupTestFixtures.record("a", 1, "A", "content://root/a")));

        assertTrue(planner.getItems().isEmpty());
        assertEquals(0, planner.getWorkspaceCount());
        assertEquals(0, planner.getConflictCount());
        assertEquals(0, planner.getCleanCount());
    }

    @Test
    public void conflictFlagsAreIndependentAcrossEntryOrder() {
        WorkspaceRecord existing = BackupTestFixtures.record("id", 1, "Existing",
                "content://root/existing");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("id", 1, "All", "content://root/existing")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("fresh", 2, "Fresh", "content://root/fresh")));

        RestorePlanner planner = RestorePlanner.plan(manifest,
                Arrays.asList(existing));

        assertTrue(planner.getItems().get(0).hasIdConflict());
        assertTrue(planner.getItems().get(0).hasNumberConflict());
        assertTrue(planner.getItems().get(0).hasRootConflict());
        assertFalse(planner.getItems().get(1).hasConflict());
    }
}
