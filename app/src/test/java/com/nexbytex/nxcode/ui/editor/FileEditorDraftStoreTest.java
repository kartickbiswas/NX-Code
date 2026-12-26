package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** File-format, atomicity, corruption and limit behaviour of the draft store. */
public class FileEditorDraftStoreTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private File directory;

    @Before
    public void setUp() throws IOException {
        directory = folder.newFolder("editor-drafts");
    }

    @Test
    public void saveAndLoadRoundTripEveryField() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        EditorDraft fileDraft = new EditorDraft("file:content://root\napp.js", true,
                "content://root", "app.js", "app.js", "let a;\n\t", "old", 4, 7, 1234L);
        EditorDraft untitled = new EditorDraft("untitled:tab-2", false, "", "",
                "untitled-1", "hello = \"x\"\u0000\u263A", "", 2, 2, 99L);

        EditorDraftStore.SaveResult result = store.save(Arrays.asList(fileDraft, untitled));

        assertEquals(2, result.getSaved());
        assertEquals(0, result.getSkipped());
        assertFalse(result.isFailed());
        EditorDraftStore.LoadResult loaded = store.load();
        assertFalse(loaded.isCorrupted());
        assertEquals(2, loaded.getDrafts().size());

        EditorDraft first = loaded.getDrafts().get(0);
        assertEquals("app.js", first.getFileName());
        assertEquals("content://root", first.getParentTreeUri());
        assertEquals("let a;\n\t", first.getContent());
        assertEquals("old", first.getSavedContent());
        assertEquals(4, first.getSelectionStart());
        assertEquals(7, first.getSelectionEnd());
        assertTrue(first.isFileBacked());

        EditorDraft second = loaded.getDrafts().get(1);
        assertEquals("untitled-1", second.getDisplayName());
        assertEquals("hello = \"x\"\u0000\u263A", second.getContent());
        assertFalse(second.isFileBacked());
    }

    @Test
    public void loadWithoutFileIsEmptyAndNotCorrupted() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");

        EditorDraftStore.LoadResult loaded = store.load();

        assertTrue(loaded.getDrafts().isEmpty());
        assertFalse(loaded.isCorrupted());
        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void clearRemovesTheSnapshot() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        store.save(Collections.singletonList(untitledDraft("text")));
        assertTrue(store.getDraftFile().isFile());

        store.clear();

        assertFalse(store.getDraftFile().exists());
        assertTrue(store.load().getDrafts().isEmpty());
    }

    @Test
    public void emptySnapshotDeletesTheOldFile() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        store.save(Collections.singletonList(untitledDraft("text")));

        EditorDraftStore.SaveResult result = store.save(Collections.emptyList());

        assertEquals(0, result.getSaved());
        assertFalse(result.isFailed());
        assertFalse(store.getDraftFile().exists());
        assertTrue(store.load().getDrafts().isEmpty());
    }

    @Test
    public void successfulWritesLeaveNoTempFile() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");

        store.save(Collections.singletonList(untitledDraft("one")));
        store.save(Collections.singletonList(untitledDraft("two")));

        assertFalse(store.getTempFile().exists());
        assertEquals("two", store.load().getDrafts().get(0).getContent());
    }

    @Test
    public void unknownHeaderIsQuarantined() throws IOException {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        Files.write(store.getDraftFile().toPath(),
                "NOT-A-DRAFT-FILE\n".getBytes(StandardCharsets.UTF_8));

        EditorDraftStore.LoadResult loaded = store.load();

        assertTrue(loaded.isCorrupted());
        assertTrue(loaded.getDrafts().isEmpty());
        assertFalse(store.getDraftFile().exists());
        File[] quarantined = directory.listFiles((dir, name) ->
                name.contains(".corrupt-"));
        assertEquals(1, quarantined == null ? 0 : quarantined.length);
    }

    @Test
    public void oversizedFileIsQuarantined() throws IOException {
        FileEditorDraftStore writer = new FileEditorDraftStore(directory, "ws-1");
        writer.save(Collections.singletonList(untitledDraft("some content")));
        FileEditorDraftStore tiny = new FileEditorDraftStore(directory, "ws-1",
                20, FileEditorDraftStore.MAX_DRAFT_CHARS, 8L);

        EditorDraftStore.LoadResult loaded = tiny.load();

        assertTrue(loaded.isCorrupted());
        assertTrue(loaded.getDrafts().isEmpty());
        assertFalse(tiny.getDraftFile().exists());
    }

    @Test
    public void malformedLineIsDroppedWhileValidDraftsSurvive() throws IOException {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        store.save(Collections.singletonList(untitledDraft("keep me")));
        Files.write(store.getDraftFile().toPath(), "garbage\n".getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.APPEND);

        EditorDraftStore.LoadResult loaded = store.load();

        assertTrue(loaded.isCorrupted());
        assertEquals(1, loaded.getDrafts().size());
        assertEquals("keep me", loaded.getDrafts().get(0).getContent());

        // Rewriting the salvaged set produces a clean snapshot again.
        store.save(loaded.getDrafts());
        assertFalse(store.load().isCorrupted());
        assertEquals(1, store.load().getDrafts().size());
    }

    @Test
    public void invalidBase64LineIsDropped() throws IOException {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        store.save(Collections.singletonList(untitledDraft("valid")));
        String broken = "a\t1\tb\tc\td\t%%%\te\t0\t0\t1";
        Files.write(store.getDraftFile().toPath(), (broken + "\n").getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.APPEND);

        EditorDraftStore.LoadResult loaded = store.load();

        assertTrue(loaded.isCorrupted());
        assertEquals(1, loaded.getDrafts().size());
        assertEquals("valid", loaded.getDrafts().get(0).getContent());
    }

    @Test
    public void headerOnlyFileLoadsEmptyWithoutCorruption() throws IOException {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        Files.write(store.getDraftFile().toPath(),
                (FileEditorDraftStore.HEADER + "\n").getBytes(StandardCharsets.UTF_8));

        EditorDraftStore.LoadResult loaded = store.load();

        assertFalse(loaded.isCorrupted());
        assertTrue(loaded.getDrafts().isEmpty());
    }

    @Test
    public void perDraftCharacterLimitSkipsTheDraft() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1",
                20, 5, FileEditorDraftStore.MAX_FILE_BYTES);

        EditorDraftStore.SaveResult result = store.save(
                Collections.singletonList(untitledDraft("123456")));

        assertEquals(0, result.getSaved());
        assertEquals(1, result.getSkipped());
        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void draftCountLimitKeepsNewestDrafts() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1",
                2, FileEditorDraftStore.MAX_DRAFT_CHARS, FileEditorDraftStore.MAX_FILE_BYTES);
        EditorDraft oldest = untitledDraftAt("oldest", 10L);
        EditorDraft newest = untitledDraftAt("newest", 30L);
        EditorDraft middle = untitledDraftAt("middle", 20L);

        EditorDraftStore.SaveResult result = store.save(Arrays.asList(oldest, newest, middle));

        assertEquals(2, result.getSaved());
        assertEquals(1, result.getSkipped());
        List<EditorDraft> loaded = store.load().getDrafts();
        assertEquals(2, loaded.size());
        assertEquals("newest", loaded.get(0).getContent());
        assertEquals("middle", loaded.get(1).getContent());
    }

    @Test
    public void fileByteLimitDropsOldestDraftsFirst() {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1",
                20, FileEditorDraftStore.MAX_DRAFT_CHARS, 300L);
        String content = "0123456789012345678901234567890123456789";
        EditorDraft first = untitledDraftAt(content + "-first", 10L);
        EditorDraft second = untitledDraftAt(content + "-second", 20L);
        EditorDraft third = untitledDraftAt(content + "-third", 30L);

        EditorDraftStore.SaveResult result = store.save(Arrays.asList(first, second, third));

        assertEquals(1, result.getSaved());
        assertEquals(2, result.getSkipped());
        List<EditorDraft> loaded = store.load().getDrafts();
        assertEquals(1, loaded.size());
        assertEquals(content + "-third", loaded.get(0).getContent());
    }

    @Test
    public void allDraftsOverByteLimitKeepThePreviousSnapshot() {
        FileEditorDraftStore writer = new FileEditorDraftStore(directory, "ws-1");
        writer.save(Collections.singletonList(untitledDraft("keep me")));

        FileEditorDraftStore tiny = new FileEditorDraftStore(directory, "ws-1",
                20, FileEditorDraftStore.MAX_DRAFT_CHARS, 8L);
        EditorDraftStore.SaveResult result = tiny.save(
                Collections.singletonList(untitledDraft("too large for the budget")));

        assertEquals(0, result.getSaved());
        assertEquals(1, result.getSkipped());
        assertFalse(result.isFailed());
        assertEquals("an all-skipped save must not wipe recoverable work",
                "keep me", writer.load().getDrafts().get(0).getContent());
    }

    @Test
    public void workspacesUseSeparateFiles() {
        FileEditorDraftStore first = new FileEditorDraftStore(directory, "ws-a");
        FileEditorDraftStore second = new FileEditorDraftStore(directory, "ws-b");
        first.save(Collections.singletonList(untitledDraft("alpha")));
        second.save(Collections.singletonList(untitledDraft("beta")));

        assertEquals("alpha", first.load().getDrafts().get(0).getContent());
        assertEquals("beta", second.load().getDrafts().get(0).getContent());
        assertNotEquals(first.getDraftFile(), second.getDraftFile());
    }

    @Test
    public void loadClampsReversedSelection() throws IOException {
        FileEditorDraftStore store = new FileEditorDraftStore(directory, "ws-1");
        store.save(Collections.singletonList(
                new EditorDraft("untitled:1", false, "", "", "untitled-1",
                        "abcdef", "", 4, 2, 1L)));

        EditorDraft draft = store.load().getDrafts().get(0);

        assertEquals(4, draft.getSelectionStart());
        assertEquals(4, draft.getSelectionEnd());
    }

    private static EditorDraft untitledDraft(String content) {
        return untitledDraftAt(content, System.currentTimeMillis());
    }

    private static EditorDraft untitledDraftAt(String content, long updatedAt) {
        return new EditorDraft("untitled:" + content, false, "", "",
                "untitled-1", content, "", 0, 0, updatedAt);
    }
}
