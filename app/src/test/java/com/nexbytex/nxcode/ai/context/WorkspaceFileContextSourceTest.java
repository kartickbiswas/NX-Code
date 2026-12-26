package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.Test;

/**
 * Workspace-file context: SAF permission gating, missing/unreadable mapping,
 * sensitive-file exclusion before any storage touch, and the no-scan promise
 * (the fake storage fails loudly on any unexpected call).
 */
public class WorkspaceFileContextSourceTest {

    private final ContextTestFakes.FakeWorkspaceStorage storage =
            new ContextTestFakes.FakeWorkspaceStorage();

    private WorkspaceFileContextSource source(String fileName) {
        return new WorkspaceFileContextSource("ws-1", storage, ContextTestFakes.TREE, fileName);
    }

    @Test
    public void readsExplicitlyNamedFileWhenTreeIsOk() {
        storage.files.put("README.md", "# Project");

        ContextReadResult result = source("README.md").readContent();

        assertTrue(result.isOk());
        assertEquals("# Project", result.getContent());
        assertEquals(1, storage.checkTreeCalls.size());
        assertEquals(1, storage.readFileCalls.size());
    }

    @Test
    public void missingTreeMapsToMissingAndNeverReads() {
        storage.treeState = TreeState.MISSING;

        ContextReadResult result = source("README.md").readContent();

        assertEquals(ContextReadResult.Status.MISSING, result.getStatus());
        assertTrue(storage.readFileCalls.isEmpty());
    }

    @Test
    public void revokedPermissionMapsToNoPermissionAndNeverReads() {
        storage.treeState = TreeState.NO_PERMISSION;

        ContextReadResult result = source("README.md").readContent();

        assertEquals(ContextReadResult.Status.NO_PERMISSION, result.getStatus());
        assertTrue(storage.readFileCalls.isEmpty());
    }

    @Test
    public void treeErrorMapsToUnreadable() {
        storage.treeState = TreeState.ERROR;

        ContextReadResult result = source("README.md").readContent();

        assertEquals(ContextReadResult.Status.UNREADABLE, result.getStatus());
        assertTrue(storage.readFileCalls.isEmpty());
    }

    @Test
    public void deletedFileAfterOkTreeMapsToMissing() {
        storage.treeState = TreeState.OK;
        // File never lands in the map: readFile returns null (missing).

        ContextReadResult result = source("gone.txt").readContent();

        assertEquals(ContextReadResult.Status.MISSING, result.getStatus());
    }

    @Test
    public void sensitiveFilesAreExcludedBeforeStorageIsTouched() {
        String[] sensitive = {".env", ".env.local", "server.keystore", "id_rsa",
                "backup.pem", "secrets.p12", "wallet.kdbx"};
        for (String fileName : sensitive) {
            ContextReadResult result = source(fileName).readContent();
            assertEquals("expected EXCLUDED for " + fileName,
                    ContextReadResult.Status.EXCLUDED, result.getStatus());
        }

        assertTrue("no checkTree for sensitive files", storage.checkTreeCalls.isEmpty());
        assertTrue("no readFile for sensitive files", storage.readFileCalls.isEmpty());
    }

    @Test
    public void normalSourceFilesAreNotExcluded() {
        assertFalse(SensitiveFileNames.isSensitive("MainActivity.java"));
        assertFalse(SensitiveFileNames.isSensitive("build.gradle"));
        assertFalse(SensitiveFileNames.isSensitive("keys.md"));
        assertFalse(SensitiveFileNames.isSensitive(""));
    }

    @Test
    public void neverListsWorkspaceFiles() {
        storage.files.put("a.txt", "A");

        source("a.txt").readContent();

        assertEquals("no directory listing is ever performed",
                0, storage.listChildrenCalls.get());
    }

    @Test
    public void identityCarriesFileNameOnlyNeverTreeUris() {
        WorkspaceFileContextSource source = source("app.js");

        assertEquals("workspace.file:app.js", source.getId());
        assertEquals("Workspace file app.js", source.getDescription());
        assertEquals(AiContextKind.WORKSPACE, source.getKind());
        assertEquals("ws-1", source.getWorkspaceId());
        assertFalse(source.getId().contains(ContextTestFakes.TREE));
        assertFalse(source.getDescription().contains(ContextTestFakes.TREE));
        assertFalse(source.toString().contains(ContextTestFakes.TREE));
    }

    @Test
    public void emptyFileIsOkWithEmptyContent() {
        storage.files.put("empty.txt", "");

        ContextReadResult result = source("empty.txt").readContent();

        assertTrue(result.isOk());
        assertEquals("", result.getContent());
    }
}
