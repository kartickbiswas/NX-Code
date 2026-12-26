package com.nexbytex.nxcode.ui.explorer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

/**
 * Covers create-time validation and storage outcomes for files and folders, including
 * nested destinations and duplicate names that appear after the dialog was opened.
 */
public class WorkspaceEntryCreatorTest {

    private static final String ROOT = FakeWorkspaceStorage.ROOT;

    private FakeWorkspaceStorage storage;

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
    }

    @Test
    public void createFileWritesEmptyFileInRoot() {
        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, ROOT, "notes.js", "");

        assertTrue(result.isCreated());
        assertEquals(WorkspaceEntryCreator.Outcome.CREATED, result.getOutcome());
        assertEquals("", storage.fileContent(ROOT, "notes.js"));
        assertEquals(1, storage.listChildren(ROOT).size());
    }

    @Test
    public void createFileInNestedFolderUsesThatFolderOnly() {
        String src = nestedFolder("src", "lib");

        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, src, "index.js", "console.log(1);");

        assertTrue(result.isCreated());
        assertEquals("console.log(1);", storage.fileContent(src, "index.js"));
        assertFalse(storage.fileExists(ROOT, "index.js"));
    }

    @Test
    public void createFolderInNestedFolderReturnsProviderUri() {
        String src = nestedFolder("src");

        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFolder(storage, src, "components");

        assertTrue(result.isCreated());
        assertNotNull(result.getDirectoryUri());
        assertEquals(result.getDirectoryUri(),
                storage.resolveChildDirectory(src, "components"));
        assertNull(storage.resolveChildDirectory(ROOT, "components"));
    }

    @Test
    public void createFileRejectsDuplicateNameCaseInsensitively() {
        storage.writeFileAtomic(ROOT, "App.js", "original");

        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, ROOT, "app.js", "replacement");

        assertEquals(WorkspaceEntryCreator.Outcome.DUPLICATE, result.getOutcome());
        assertEquals(R.string.explorer_error_name_exists, result.getMessageRes());
        assertTrue(result.isNameProblem());
        // The existing file is untouched and no second document was created.
        assertNull(storage.fileContent(ROOT, "app.js"));
        assertEquals("original", storage.fileContent(ROOT, "App.js"));
        assertEquals(1, storage.listChildren(ROOT).size());
    }

    @Test
    public void createFolderRejectsDuplicateName() {
        storage.addDirectory(ROOT + "/src");

        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFolder(storage, ROOT, "src");

        assertEquals(WorkspaceEntryCreator.Outcome.DUPLICATE, result.getOutcome());
        assertEquals(R.string.explorer_error_name_exists, result.getMessageRes());
        assertEquals(1, storage.listChildren(ROOT).size());
    }

    @Test
    public void createFileRejectsInvalidName() {
        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, ROOT, "bad/name.js", "x");

        assertEquals(WorkspaceEntryCreator.Outcome.INVALID_NAME, result.getOutcome());
        assertEquals(R.string.explorer_error_name_invalid, result.getMessageRes());
        assertTrue(storage.listChildren(ROOT).isEmpty());
    }

    @Test
    public void createFileRejectsProtectedWorkspaceManifest() {
        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(
                        storage, ROOT, ".nxworkspace.json", "{}");

        assertEquals(WorkspaceEntryCreator.Outcome.INVALID_NAME, result.getOutcome());
        assertEquals(R.string.explorer_error_protected, result.getMessageRes());
        assertNull(storage.fileContent(ROOT, ".nxworkspace.json"));
    }

    @Test
    public void createFileReportsStorageFailure() {
        storage.failWrites = true;

        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, ROOT, "notes.js", "x");

        assertEquals(WorkspaceEntryCreator.Outcome.FAILED, result.getOutcome());
        assertEquals(R.string.toast_create_failed, result.getMessageRes());
        assertFalse(storage.fileExists(ROOT, "notes.js"));
    }

    @Test
    public void createRejectsMissingDestinationFolder() {
        WorkspaceEntryCreator.Result result =
                WorkspaceEntryCreator.createFile(storage, "", "notes.js", "x");

        assertEquals(WorkspaceEntryCreator.Outcome.FAILED, result.getOutcome());
        assertEquals(R.string.toast_create_failed, result.getMessageRes());
    }

    /** Creates nested folders with document-style child URIs, like real SAF. */
    private String nestedFolder(String... names) {
        storage.documentStyleChildUris = true;
        String current = ROOT;
        for (String name : names) {
            String created = storage.getOrCreateDirectory(current, name);
            assertNotNull(created);
            current = created;
        }
        return current;
    }
}
