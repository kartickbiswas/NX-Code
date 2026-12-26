package com.nexbytex.nxcode.ui.ide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import org.junit.Rule;
import org.junit.Test;

/** Covers the shell state shared by the Files and Editor panels. */
public class IdeSessionViewModelTest {

    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    private static final String WORKSPACE = "ws-1";
    private static final String FOLDER = "content://nx.test/storage/src/lib";

    @Test
    public void folderContextStartsUnknown() {
        IdeSessionViewModel viewModel = new IdeSessionViewModel();

        assertNull(viewModel.getFolderContext().getValue());
        assertNull(viewModel.getFileChangeEvent().getValue());
    }

    @Test
    public void publishesNestedFolderAndItsWorkspace() {
        IdeSessionViewModel viewModel = new IdeSessionViewModel();

        viewModel.setFolderContext(
                new IdeSessionViewModel.FolderContext(WORKSPACE, FOLDER, "src/lib"));

        IdeSessionViewModel.FolderContext context = viewModel.getFolderContext().getValue();
        assertEquals(WORKSPACE, context.getWorkspaceId());
        assertEquals(FOLDER, context.getFolderUri());
        assertEquals("src/lib", context.getPath());
        assertTrue(context.isAvailable());
        assertTrue(context.belongsTo(WORKSPACE));
        assertFalse(context.belongsTo("ws-2"));
    }

    @Test
    public void unavailableFolderKeepsItsPathAndNullUri() {
        IdeSessionViewModel viewModel = new IdeSessionViewModel();

        viewModel.setFolderContext(
                new IdeSessionViewModel.FolderContext(WORKSPACE, null, "src/lib"));

        IdeSessionViewModel.FolderContext context = viewModel.getFolderContext().getValue();
        assertNull(context.getFolderUri());
        assertEquals("src/lib", context.getPath());
        assertFalse(context.isAvailable());
    }

    @Test
    public void clearingFolderContextMakesItUnknownAgain() {
        IdeSessionViewModel viewModel = new IdeSessionViewModel();
        viewModel.setFolderContext(
                new IdeSessionViewModel.FolderContext(WORKSPACE, FOLDER, "src/lib"));

        viewModel.setFolderContext(null);

        assertNull(viewModel.getFolderContext().getValue());
    }

    @Test
    public void fileChangeIsOneShotAndMatchesExactWorkspaceAndFolder() {
        IdeSessionViewModel viewModel = new IdeSessionViewModel();

        viewModel.notifyFileChanged(WORKSPACE, FOLDER, "index.js");

        IdeSessionViewModel.FileChange change = viewModel.getFileChangeEvent().getValue();
        assertEquals(WORKSPACE, change.getWorkspaceId());
        assertEquals(FOLDER, change.getParentTreeUri());
        assertEquals("index.js", change.getFileName());
        assertTrue(change.targets(WORKSPACE, FOLDER));
        assertFalse(change.targets("ws-2", FOLDER));
        assertFalse(change.targets(WORKSPACE, FOLDER + "-other"));

        viewModel.clearFileChangeEvent();
        assertNull(viewModel.getFileChangeEvent().getValue());
    }
}
