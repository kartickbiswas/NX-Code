package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Test;

public class ProjectPathContextSourceTest {

    @Test
    public void readsNestedWorkspaceFileThroughTheRoot() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.addDirectory(FakeWorkspaceStorage.ROOT);
        storage.grantPermission(FakeWorkspaceStorage.ROOT);
        String app = storage.getOrCreateDirectory(FakeWorkspaceStorage.ROOT, "app");
        assertNotNull(app);
        String src = storage.getOrCreateDirectory(app, "src");
        assertNotNull(src);
        assertTrue(storage.writeFileAtomic(src, "Main.java", "class Main {}"));

        ProjectPathContextSource source = new ProjectPathContextSource(
                "#001", storage, FakeWorkspaceStorage.ROOT, "app/src/Main.java");
        ContextReadResult result = source.readContent();

        assertEquals(ContextReadResult.Status.OK, result.getStatus());
        assertEquals("class Main {}", result.getContent());
    }

    @Test
    public void missingDirectoryIsReportedAsMissing() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.addDirectory(FakeWorkspaceStorage.ROOT);

        ProjectPathContextSource source = new ProjectPathContextSource(
                "#001", storage, FakeWorkspaceStorage.ROOT, "app/src/Main.java");

        assertEquals(ContextReadResult.Status.MISSING, source.readContent().getStatus());
    }

    @Test
    public void unsafeOrUnsupportedPathsReadNothing() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.addDirectory(FakeWorkspaceStorage.ROOT);

        for (String path : new String[]{"../escape.java", "app/.env", "app/logo.png", ""}) {
            ProjectPathContextSource source = new ProjectPathContextSource(
                    "#001", storage, FakeWorkspaceStorage.ROOT, path);
            assertEquals("must not read: " + path,
                    ContextReadResult.Status.UNAVAILABLE, source.readContent().getStatus());
        }
    }

    @Test
    public void identityMatchesThePickerSourceSoAttachmentsDeduplicate() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.addDirectory(FakeWorkspaceStorage.ROOT);
        storage.grantPermission(FakeWorkspaceStorage.ROOT);
        String app = storage.getOrCreateDirectory(FakeWorkspaceStorage.ROOT, "app");
        assertNotNull(app);
        assertTrue(storage.writeFileAtomic(app, "Main.java", "class Main {}"));

        ProjectPathContextSource deferred = new ProjectPathContextSource(
                "#001", storage, FakeWorkspaceStorage.ROOT, "app/Main.java");
        WorkspaceFileContextSource picked = new WorkspaceFileContextSource(
                "#001", storage, app, "Main.java", "app/Main.java", true);

        assertEquals(picked.getId(), deferred.getId());
        assertEquals(AiContextKind.WORKSPACE, deferred.getKind());
        assertEquals("#001", deferred.getWorkspaceId());
        assertEquals("class Main {}", picked.readContent().getContent());
    }
}
