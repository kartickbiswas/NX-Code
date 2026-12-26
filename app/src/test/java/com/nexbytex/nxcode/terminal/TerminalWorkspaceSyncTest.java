package com.nexbytex.nxcode.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/** Regression tests for the SAF workspace <-> terminal mirror bridge. */
public class TerminalWorkspaceSyncTest {

    private static final String WORKSPACE = "ws-1";
    private static final String ROOT = FakeWorkspaceStorage.ROOT + "/project";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private FakeWorkspaceStorage storage;
    private final Map<String, String> roots = new LinkedHashMap<>();
    private File terminalRoot;
    private TerminalWorkspaceSync sync;
    private TerminalWorkspaceSync extraSync;

    @Before
    public void setUp() throws IOException {
        storage = new FakeWorkspaceStorage();
        storage.addDirectory(ROOT);
        storage.grantPermission(ROOT);
        roots.put(WORKSPACE, ROOT);
        terminalRoot = folder.newFolder("terminal");
        sync = new TerminalWorkspaceSync(storage, terminalRoot, roots::get);
    }

    @After
    public void tearDown() {
        sync.shutdown();
        if (extraSync != null) {
            extraSync.shutdown();
        }
    }

    @Test
    public void firstSyncCopiesProjectFilesIntoTheTerminalMirror() throws IOException {
        storage.writeFileAtomic(ROOT, "index.html", "<h1>NX</h1>");
        String src = storage.getOrCreateDirectory(ROOT, "src");
        assertNotNull(src);
        storage.writeFileAtomic(src, "app.js", "console.log('nx');");

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.SYNCED, result.getStatus());
        assertEquals(2, result.getPulled());
        assertEquals(0, result.getPushed());
        assertEquals("<h1>NX</h1>", readMirror("index.html"));
        assertEquals("console.log('nx');", readMirror("src/app.js"));
        assertFalse("sync state must never leak into the project",
                storage.fileExists(ROOT, TerminalWorkspacePaths.SYNC_STATE_FILE));
    }

    @Test
    public void binaryFilesRoundTripWithoutTextDecoding() throws IOException {
        byte[] original = {0, 1, 2, 3, (byte) 0x80, (byte) 0xC3, (byte) 0xFF};
        assertTrue(storage.writeFileBytes(ROOT, "asset.bin", original));

        TerminalWorkspaceSync.Result pull = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.SYNCED, pull.getStatus());
        assertEquals(1, pull.getPulled());
        assertArrayEquals(original, Files.readAllBytes(mirrorFile("asset.bin").toPath()));

        byte[] edited = {9, 8, 7, 0, (byte) 0xFE};
        Files.write(mirrorFile("asset.bin").toPath(), edited);
        TerminalWorkspaceSync.Result push = sync.synchronize(WORKSPACE);

        assertEquals(1, push.getPushed());
        assertArrayEquals(edited, storage.readFileBytes(ROOT, "asset.bin"));
    }

    @Test
    public void terminalChangesAndNewFoldersArePushedToTheProject() throws IOException {
        writeMirror("docs/readme.md", "# Notes");

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.SYNCED, result.getStatus());
        assertEquals(1, result.getPushed());
        String docs = storage.resolveChildDirectory(ROOT, "docs");
        assertNotNull(docs);
        assertEquals("# Notes", storage.readFile(docs, "readme.md"));
    }

    @Test
    public void newerProjectEditIsPulledAndNotOverwritten() throws IOException {
        storage.writeFileAtomic(ROOT, "notes.txt", "v1");
        sync.synchronize(WORKSPACE);
        storage.writeFileAtomic(ROOT, "notes.txt", "v2");

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(1, result.getPulled());
        assertEquals(0, result.getPushed());
        assertEquals("v2", readMirror("notes.txt"));
    }

    @Test
    public void conflictingEditsAreReportedAndLeftUntouched() throws IOException {
        storage.writeFileAtomic(ROOT, "notes.txt", "base");
        sync.synchronize(WORKSPACE);

        storage.writeFileAtomic(ROOT, "notes.txt", "project edit");
        writeMirror("notes.txt", "terminal edit");

        TerminalWorkspaceSync.Result first = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.CONFLICTS, first.getStatus());
        assertEquals(1, first.getConflicts());
        assertEquals(0, first.getPulled());
        assertEquals(0, first.getPushed());
        assertEquals("project edit", storage.fileContent(ROOT, "notes.txt"));
        assertEquals("terminal edit", readMirror("notes.txt"));
        assertFalse(first.getProblems().isEmpty());

        // A repeat must not silently pick a winner either.
        TerminalWorkspaceSync.Result second = sync.synchronize(WORKSPACE);
        assertEquals(1, second.getConflicts());
        assertEquals("project edit", storage.fileContent(ROOT, "notes.txt"));
        assertEquals("terminal edit", readMirror("notes.txt"));
    }

    @Test
    public void projectDeletionPropagatesToTheMirror() throws IOException {
        storage.writeFileAtomic(ROOT, "keep.txt", "keep");
        storage.writeFileAtomic(ROOT, "gone.txt", "gone");
        sync.synchronize(WORKSPACE);

        storage.deleteFile(ROOT, "gone.txt");
        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(1, result.getDeletedFromMirror());
        assertNull(readMirror("gone.txt"));
        assertEquals("keep", readMirror("keep.txt"));
    }

    @Test
    public void terminalDeletionPropagatesToTheProject() throws IOException {
        storage.writeFileAtomic(ROOT, "gone.txt", "gone");
        sync.synchronize(WORKSPACE);

        Files.delete(mirrorFile("gone.txt").toPath());
        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(1, result.getDeletedFromWorkspace());
        assertFalse(storage.fileExists(ROOT, "gone.txt"));
    }

    @Test
    public void incompleteProjectScanBlocksDeletionPropagation() throws IOException {
        String sub = storage.getOrCreateDirectory(ROOT, "sub");
        String locked = storage.getOrCreateDirectory(ROOT, "locked");
        assertNotNull(sub);
        assertNotNull(locked);
        storage.writeFileAtomic(sub, "x.txt", "x");
        storage.getOrCreateDirectory(locked, "nested");
        sync.synchronize(WORKSPACE);

        storage.forceTreeState(locked, TreeState.MISSING);
        storage.deleteFile(sub, "x.txt");

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertTrue(result.isScanIncomplete());
        assertEquals(0, result.getDeletedFromMirror());
        assertEquals("x", readMirror("sub/x.txt"));
        assertFalse(storage.fileExists(sub, "x.txt"));
        assertTrue(containsProblem(result, "incomplete"));
    }

    @Test
    public void massTerminalDeletionIsHeldBack() throws IOException {
        for (int i = 0; i < 21; i++) {
            storage.writeFileAtomic(ROOT, "file-" + i + ".txt", "v" + i);
        }
        sync.synchronize(WORKSPACE);

        for (int i = 0; i < 21; i++) {
            Files.delete(mirrorFile("file-" + i + ".txt").toPath());
        }
        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(0, result.getDeletedFromWorkspace());
        for (int i = 0; i < 21; i++) {
            assertTrue(storage.fileExists(ROOT, "file-" + i + ".txt"));
        }
        assertTrue(containsProblem(result, "accidental"));
    }

    @Test
    public void missingOrRevokedStorageIsReportedBeforeAnyMutation() throws IOException {
        storage.writeFileAtomic(ROOT, "notes.txt", "v1");

        storage.forceTreeState(ROOT, TreeState.MISSING);
        assertEquals(TerminalWorkspaceSync.Status.STORAGE_MISSING,
                sync.synchronize(WORKSPACE).getStatus());

        storage.forceTreeState(ROOT, TreeState.NO_PERMISSION);
        assertEquals(TerminalWorkspaceSync.Status.STORAGE_PERMISSION,
                sync.synchronize(WORKSPACE).getStatus());

        storage.forceTreeState(ROOT, TreeState.ERROR);
        assertEquals(TerminalWorkspaceSync.Status.STORAGE_ERROR,
                sync.synchronize(WORKSPACE).getStatus());

        assertFalse(new File(TerminalWorkspacePaths.mirrorDirectory(terminalRoot, WORKSPACE),
                "notes.txt").exists());
        assertEquals("v1", storage.fileContent(ROOT, "notes.txt"));
    }

    @Test
    public void workspaceWithoutRootUsesNoMirror() {
        roots.remove(WORKSPACE);

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.NO_WORKSPACE, result.getStatus());
        assertEquals(0, result.changedCount());
        assertFalse(TerminalWorkspacePaths
                .mirrorDirectory(terminalRoot, WORKSPACE).exists());
    }

    @Test
    public void unsupportedBinaryWriteFailsExplicitly() throws IOException {
        writeMirror("new.txt", "content");
        storage.failBinaryWrites = true;

        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.FAILED, result.getStatus());
        assertNotNull(result.getError());
        assertFalse(storage.fileExists(ROOT, "new.txt"));
        assertEquals("content", readMirror("new.txt"));
    }

    @Test
    public void changedWorkspaceRootPreservesOldMirrorContents() throws IOException {
        String secondRoot = FakeWorkspaceStorage.ROOT + "/project-2";
        storage.addDirectory(secondRoot);
        storage.grantPermission(secondRoot);
        storage.writeFileAtomic(ROOT, "old.txt", "old");
        sync.synchronize(WORKSPACE);

        roots.put(WORKSPACE, secondRoot);
        storage.writeFileAtomic(secondRoot, "new.txt", "new");
        TerminalWorkspaceSync.Result result = sync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.SYNCED, result.getStatus());
        assertEquals(1, result.getRecovered());
        assertEquals(1, result.getPulled());
        assertNull(readMirror("old.txt"));
        assertEquals("new", readMirror("new.txt"));
        assertFalse("stale terminal files must not be pushed into the new project",
                storage.fileExists(secondRoot, "old.txt"));

        File[] recovered = mirrorDirectory().listFiles((dir, name) ->
                name.startsWith(TerminalWorkspacePaths.RECOVERED_PREFIX));
        assertNotNull(recovered);
        assertEquals(1, recovered.length);
        File preserved = new File(recovered[0], "old.txt");
        assertEquals("old", new String(Files.readAllBytes(preserved.toPath()),
                StandardCharsets.UTF_8));
    }

    @Test
    public void persistedSnapshotDistinguishesAProjectEditAfterRestart() throws IOException {
        storage.writeFileAtomic(ROOT, "config.txt", "v1");
        sync.synchronize(WORKSPACE);

        storage.writeFileAtomic(ROOT, "config.txt", "v2");
        extraSync = new TerminalWorkspaceSync(storage, terminalRoot, roots::get);
        TerminalWorkspaceSync.Result result = extraSync.synchronize(WORKSPACE);

        assertEquals(TerminalWorkspaceSync.Status.SYNCED, result.getStatus());
        assertEquals(0, result.getConflicts());
        assertEquals(1, result.getPulled());
        assertEquals("v2", readMirror("config.txt"));
    }

    @Test
    public void workspacesKeepSeparateMirrors() throws IOException {
        String otherRoot = FakeWorkspaceStorage.ROOT + "/other";
        storage.addDirectory(otherRoot);
        storage.grantPermission(otherRoot);
        roots.put("ws-2", otherRoot);
        storage.writeFileAtomic(ROOT, "a.txt", "a");
        storage.writeFileAtomic(otherRoot, "b.txt", "b");
        extraSync = new TerminalWorkspaceSync(storage, terminalRoot, roots::get);

        sync.synchronize(WORKSPACE);
        extraSync.synchronize("ws-2");

        assertEquals("a", readMirror(WORKSPACE, "a.txt"));
        assertNull(readMirror(WORKSPACE, "b.txt"));
        assertEquals("b", readMirror("ws-2", "b.txt"));
        assertNull(readMirror("ws-2", "a.txt"));
    }

    private boolean containsProblem(TerminalWorkspaceSync.Result result, String needle) {
        for (String problem : result.getProblems()) {
            if (problem.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private File mirrorDirectory() throws IOException {
        return mirrorDirectory(WORKSPACE);
    }

    private File mirrorDirectory(String workspaceId) throws IOException {
        File dir = TerminalWorkspacePaths.mirrorDirectory(terminalRoot, workspaceId);
        assertTrue(dir.isDirectory() || dir.mkdirs());
        return dir;
    }

    private File mirrorFile(String relativePath) throws IOException {
        return mirrorFile(WORKSPACE, relativePath);
    }

    private File mirrorFile(String workspaceId, String relativePath) throws IOException {
        File file = new File(mirrorDirectory(workspaceId), relativePath);
        File parent = file.getParentFile();
        if (parent != null) {
            assertTrue(parent.isDirectory() || parent.mkdirs());
        }
        return file;
    }

    private void writeMirror(String relativePath, String content) throws IOException {
        writeMirror(WORKSPACE, relativePath, content);
    }

    private void writeMirror(String workspaceId, String relativePath, String content)
            throws IOException {
        Files.write(mirrorFile(workspaceId, relativePath).toPath(),
                content.getBytes(StandardCharsets.UTF_8));
    }

    private String readMirror(String relativePath) throws IOException {
        return readMirror(WORKSPACE, relativePath);
    }

    private String readMirror(String workspaceId, String relativePath) throws IOException {
        File file = mirrorFile(workspaceId, relativePath);
        if (!file.isFile()) {
            return null;
        }
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
