package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ui.ide.IdeSessionViewModel;

import org.junit.Test;

/** Covers which folder a new editor document is created in. */
public class SaveAsDestinationTest {

    private static final String WORKSPACE = "ws-1";
    private static final String ROOT = "content://nx.test/storage";
    private static final String NESTED = "content://nx.test/storage/document/src/document/lib";

    @Test
    public void selectedNestedFolderWinsOverWorkspaceRoot() {
        SaveAsDestination destination = SaveAsDestination.resolve(
                new IdeSessionViewModel.FolderContext(WORKSPACE, NESTED, "src/lib"),
                WORKSPACE,
                ROOT);

        assertTrue(destination.isAvailable());
        assertEquals(NESTED, destination.getParentTreeUri());
        assertEquals("src/lib", destination.getPath());
    }

    @Test
    public void selectedRootFolderIsUsedAsRoot() {
        SaveAsDestination destination = SaveAsDestination.resolve(
                new IdeSessionViewModel.FolderContext(WORKSPACE, ROOT, ""),
                WORKSPACE,
                ROOT);

        assertTrue(destination.isAvailable());
        assertEquals(ROOT, destination.getParentTreeUri());
        assertEquals("", destination.getPath());
    }

    @Test
    public void missingFolderContextFallsBackToWorkspaceRoot() {
        SaveAsDestination destination =
                SaveAsDestination.resolve(null, WORKSPACE, ROOT);

        assertTrue(destination.isAvailable());
        assertEquals(ROOT, destination.getParentTreeUri());
    }

    @Test
    public void folderFromAnotherWorkspaceIsIgnored() {
        SaveAsDestination destination = SaveAsDestination.resolve(
                new IdeSessionViewModel.FolderContext("ws-2", NESTED, "src/lib"),
                WORKSPACE,
                ROOT);

        assertTrue(destination.isAvailable());
        assertEquals(ROOT, destination.getParentTreeUri());
    }

    @Test
    public void unavailableNestedFolderIsRefusedInsteadOfFallingBack() {
        SaveAsDestination destination = SaveAsDestination.resolve(
                new IdeSessionViewModel.FolderContext(WORKSPACE, null, "src/lib"),
                WORKSPACE,
                ROOT);

        assertFalse(destination.isAvailable());
        assertNull(destination.getParentTreeUri());
        assertEquals("src/lib", destination.getPath());
        assertEquals(R.string.editor_save_as_folder_unavailable, destination.getErrorRes());
    }

    @Test
    public void unavailableRootIsReportedAsSaveFailure() {
        SaveAsDestination destination = SaveAsDestination.resolve(
                new IdeSessionViewModel.FolderContext(WORKSPACE, null, ""),
                WORKSPACE,
                ROOT);

        assertFalse(destination.isAvailable());
        assertEquals(R.string.toast_save_failed, destination.getErrorRes());
    }

    @Test
    public void missingRootAndContextIsReportedAsSaveFailure() {
        SaveAsDestination destination =
                SaveAsDestination.resolve(null, WORKSPACE, null);

        assertFalse(destination.isAvailable());
        assertEquals(R.string.toast_save_failed, destination.getErrorRes());
    }
}
