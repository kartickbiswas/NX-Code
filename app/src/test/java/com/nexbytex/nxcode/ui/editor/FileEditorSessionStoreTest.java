package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Format, limits and atomic-write behavior of the per-workspace tab session file. Only tab
 * identity is persisted; text recovery stays the draft store's job.
 */
public class FileEditorSessionStoreTest {

    private static final String WORKSPACE = "ws-session";
    private static final String ROOT = "content://nx.test/tree/root";
    private static final String FILE = "src/main.js";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File directory;
    private FileEditorSessionStore store;

    @Before
    public void setUp() throws IOException {
        directory = folder.newFolder("editor-sessions");
        store = new FileEditorSessionStore(directory, WORKSPACE);
    }

    @Test
    public void sessionRoundTripsTabsOrderAndSelection() {
        List<EditorSession.Tab> tabs = Arrays.asList(
                fileTab("tab-1", ROOT, FILE, "main.js"),
                new EditorSession.Tab("tab-2", false, "", "", "untitled-1"),
                fileTab("tab-3", ROOT + "/lib", "util.js", "util.js"));

        assertTrue(store.save(new EditorSession(WORKSPACE, tabs, "tab-2")));

        EditorSessionStore.LoadResult result = store.load();
        assertFalse(result.isCorrupted());
        EditorSession loaded = result.getSession();
        assertNotNull(loaded);
        assertEquals(WORKSPACE, loaded.getWorkspaceId());
        assertEquals("tab-2", loaded.getSelectedTabId());
        assertEquals(3, loaded.getTabs().size());
        assertEquals("tab-1", loaded.getTabs().get(0).getTabId());
        assertTrue(loaded.getTabs().get(0).isFileBacked());
        assertEquals(ROOT, loaded.getTabs().get(0).getParentTreeUri());
        assertEquals(FILE, loaded.getTabs().get(0).getFileName());
        assertEquals("main.js", loaded.getTabs().get(0).getDisplayName());
        assertFalse(loaded.getTabs().get(1).isFileBacked());
        assertEquals("untitled-1", loaded.getTabs().get(1).getDisplayName());
        assertEquals("tab-3", loaded.getTabs().get(2).getTabId());
    }

    @Test
    public void emptySessionDeletesTheStoredFile() {
        assertTrue(store.save(new EditorSession(WORKSPACE,
                Collections.singletonList(fileTab("tab-1", ROOT, FILE, "main.js")), "tab-1")));
        assertTrue(store.getSessionFile().isFile());

        assertTrue(store.save(new EditorSession(WORKSPACE, Collections.emptyList(), null)));

        assertFalse(store.getSessionFile().exists());
        assertNull(store.load().getSession());
    }

    @Test
    public void missingFileLoadsAsEmpty() {
        EditorSessionStore.LoadResult result = store.load();

        assertFalse(result.isCorrupted());
        assertNull(result.getSession());
    }

    @Test
    public void corruptedHeaderIsQuarantined() throws IOException {
        Files.write(store.getSessionFile().toPath(),
                "not a session\n".getBytes(StandardCharsets.UTF_8));

        EditorSessionStore.LoadResult result = store.load();

        assertTrue(result.isCorrupted());
        assertNull(result.getSession());
        assertFalse(store.getSessionFile().exists());
        File[] quarantined = directory.listFiles((dir, name) -> name.contains(".corrupt-"));
        assertNotNull(quarantined);
        assertEquals(1, quarantined.length);
    }

    @Test
    public void malformedTabLineIsSkippedWhileGoodLinesLoad() throws IOException {
        String content = FileEditorSessionStore.HEADER + "\n"
                + "workspace\t" + base64(WORKSPACE) + "\n"
                + "selected\t" + base64("tab-1") + "\n"
                + line("tab-1", true, ROOT, FILE, "main.js") + "\n"
                + "tab-with-too-few-fields\n"
                + line("tab-3", false, "", "", "notes") + "\n";
        Files.write(store.getSessionFile().toPath(), content.getBytes(StandardCharsets.UTF_8));

        EditorSessionStore.LoadResult result = store.load();

        assertTrue(result.isCorrupted());
        assertNotNull(result.getSession());
        assertEquals(2, result.getSession().getTabs().size());
        assertEquals("tab-1", result.getSession().getSelectedTabId());
    }

    @Test
    public void duplicateTabIdsKeepTheFirstOccurrence() throws IOException {
        String content = FileEditorSessionStore.HEADER + "\n"
                + "workspace\t" + base64(WORKSPACE) + "\n"
                + "selected\t\n"
                + line("tab-1", true, ROOT, FILE, "first") + "\n"
                + line("tab-1", true, ROOT, "other.js", "second") + "\n";
        Files.write(store.getSessionFile().toPath(), content.getBytes(StandardCharsets.UTF_8));

        EditorSessionStore.LoadResult result = store.load();

        assertTrue(result.isCorrupted());
        assertEquals(1, result.getSession().getTabs().size());
        assertEquals("first", result.getSession().getTabs().get(0).getDisplayName());
    }

    @Test
    public void oversizedFileIsQuarantinedWithoutParsing() throws IOException {
        StringBuilder huge = new StringBuilder(FileEditorSessionStore.HEADER).append('\n');
        while (huge.length() < FileEditorSessionStore.MAX_FILE_BYTES + 1024) {
            huge.append("padding-padding-padding-padding\n");
        }
        Files.write(store.getSessionFile().toPath(),
                huge.toString().getBytes(StandardCharsets.UTF_8));

        EditorSessionStore.LoadResult result = store.load();

        assertTrue(result.isCorrupted());
        assertNull(result.getSession());
        assertFalse(store.getSessionFile().exists());
    }

    @Test
    public void storedTabsAreCappedAtTheLimit() {
        List<EditorSession.Tab> tabs = new ArrayList<>();
        for (int i = 0; i < FileEditorSessionStore.MAX_TABS + 10; i++) {
            tabs.add(fileTab("tab-" + (i + 1), ROOT, "file-" + i + ".js", "file-" + i));
        }

        assertTrue(store.save(new EditorSession(WORKSPACE, tabs, "tab-1")));

        EditorSession loaded = store.load().getSession();
        assertNotNull(loaded);
        assertEquals(FileEditorSessionStore.MAX_TABS, loaded.getTabs().size());
        assertEquals("tab-1", loaded.getSelectedTabId());
    }

    @Test
    public void selectedTabOutsideTheRestoredTabsIsNotStored() {
        assertTrue(store.save(new EditorSession(WORKSPACE,
                Collections.singletonList(fileTab("tab-1", ROOT, FILE, "main.js")),
                "tab-99")));

        assertNull(store.load().getSession().getSelectedTabId());
    }

    @Test
    public void specialCharactersRoundTripThroughBase64Fields() {
        String display = "a\tb\nc (recovered) • ünïcode";
        String name = "odd name\t.js";
        EditorSession.Tab tab = new EditorSession.Tab("tab-1", true, ROOT, name, display);

        assertTrue(store.save(new EditorSession(WORKSPACE,
                Collections.singletonList(tab), "tab-1")));

        EditorSession.Tab loaded = store.load().getSession().getTabs().get(0);
        assertEquals(name, loaded.getFileName());
        assertEquals(display, loaded.getDisplayName());
    }

    @Test
    public void saveLeavesNoTemporaryFileBehind() {
        assertTrue(store.save(new EditorSession(WORKSPACE,
                Collections.singletonList(fileTab("tab-1", ROOT, FILE, "main.js")), "tab-1")));

        assertTrue(store.getSessionFile().isFile());
        assertFalse(store.getTempFile().exists());
    }

    @Test
    public void clearRemovesBothTheSnapshotAndAnyTempFile() throws IOException {
        assertTrue(store.save(new EditorSession(WORKSPACE,
                Collections.singletonList(fileTab("tab-1", ROOT, FILE, "main.js")), "tab-1")));
        Files.write(store.getTempFile().toPath(), new byte[]{1});

        store.clear();

        assertFalse(store.getSessionFile().exists());
        assertFalse(store.getTempFile().exists());
    }

    @Test
    public void differentWorkspacesUseDifferentFiles() {
        FileEditorSessionStore other = new FileEditorSessionStore(directory, "ws-other");

        assertFalse(store.getSessionFile().getName()
                .equals(other.getSessionFile().getName()));
    }

    private static EditorSession.Tab fileTab(String id, String parent, String name,
                                             String displayName) {
        return new EditorSession.Tab(id, true, parent, name, displayName);
    }

    private static String line(String id, boolean fileBacked, String parent, String name,
                               String displayName) {
        return base64(id) + "\t" + (fileBacked ? '1' : '0') + "\t"
                + base64(parent) + "\t" + base64(name) + "\t" + base64(displayName);
    }

    private static String base64(String value) {
        return java.util.Base64.getEncoder()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
