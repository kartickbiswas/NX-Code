package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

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
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Restart recovery at the ViewModel level: which buffers come back, what stays untouched on
 * storage, how save/discard remove drafts, and how corruption and revoked SAF access are
 * contained. Drafts are written through the real file store into a temp directory.
 */
public class EditorDraftRecoveryTest {

    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static final String WORKSPACE = "ws-1";
    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String FILE = "app.js";
    private static final String SAVED = "const a = 1;";
    private static final String EDITED = "const a = 2;";

    private FakeWorkspaceStorage storage;
    private FileEditorDraftStore store;
    private EditorTabsViewModel viewModel;

    private static final class InlineMainThread implements EditorTabsViewModel.MainThread {
        @Override
        public void post(@NonNull Runnable work) {
            work.run();
        }
    }

    @Before
    public void setUp() throws IOException {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
        storage.writeFileAtomic(ROOT, FILE, SAVED);
        store = new FileEditorDraftStore(folder.newFolder("editor-drafts"), WORKSPACE);
        viewModel = newViewModel();
    }

    @Test
    public void dirtyFileDraftRestoresWithoutTouchingTheStoredFile() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        assertNotNull(tabId);
        viewModel.updateContent(tabId, EDITED);
        viewModel.updateSelection(tabId, 5, 7);
        viewModel.flushDraftsNow();
        assertEquals("the draft write must not save the file", SAVED,
                storage.fileContent(ROOT, FILE));

        EditorTabsViewModel restored = newViewModel();

        assertEquals(1, restored.getTabs().getValue().size());
        assertTrue(restored.getTabs().getValue().get(0).getDisplayName().endsWith("•"));
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals(EDITED, document.getContent());
        assertEquals(SAVED, document.getSavedContent());
        assertTrue(document.isDirty());
        assertEquals(FILE, document.getFileName());
        assertEquals(ROOT, document.getParentTreeUri());
        assertEquals(WORKSPACE, document.getWorkspaceId());
        assertEquals("restoring a draft must not write the file", SAVED,
                storage.fileContent(ROOT, FILE));
        String restoredId = restored.getSelectedTabId().getValue();
        assertArrayEquals(new int[]{5, 7}, restored.takeRestoredSelection(restoredId));
        assertNull("the restored selection is one-shot",
                restored.takeRestoredSelection(restoredId));
    }

    @Test
    public void untitledDraftRestoresItsTextAndStillNeedsSaveAs() {
        viewModel.addUntitledTab("untitled-");
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, "hello");
        viewModel.flushDraftsNow();

        EditorTabsViewModel restored = newViewModel();

        assertEquals(1, restored.getTabs().getValue().size());
        assertEquals("untitled-1", tabNamed(restored, "untitled-1").getDisplayName()
                .replace(" •", ""));
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("hello", document.getContent());
        assertEquals("", document.getSavedContent());
        assertEquals("", document.getParentTreeUri());
        assertTrue(document.isDirty());

        String restoredId = restored.getSelectedTabId().getValue();
        restored.saveSelected();

        // An untitled buffer has no storage handle; Save must still route to Save As,
        // and the draft must survive until a real save succeeds.
        assertEquals(restoredId, restored.getSaveAsRequestEvent().getValue());
        assertEquals(1, store.load().getDrafts().size());
    }

    @Test
    public void multipleDraftsRestoreAsIndependentTabs() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String fileTab = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(fileTab, EDITED);
        viewModel.addUntitledTab("untitled-");
        String firstUntitled = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(firstUntitled, "note one");
        viewModel.addUntitledTab("untitled-");
        String secondUntitled = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(secondUntitled, "note two");
        viewModel.flushDraftsNow();

        EditorTabsViewModel restored = newViewModel();

        assertEquals(3, restored.getTabs().getValue().size());
        assertEquals(EDITED, documentOf(restored, tabNamed(restored, FILE)).getContent());
        assertEquals("note one",
                documentOf(restored, tabNamed(restored, "untitled-1")).getContent());
        assertEquals("note two",
                documentOf(restored, tabNamed(restored, "untitled-2")).getContent());
        assertTrue(restored.hasAnyUnsavedChanges());

        restored.addUntitledTab("untitled-");
        assertEquals("untitled-3", restored.getTabs().getValue().get(3).getDisplayName());
    }

    @Test
    public void savingOneTabClearsOnlyItsDraft() {
        prepareDirtyFileAndUntitled();
        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);

        restored.saveTab(fileTab.getId(), null);

        assertEquals(EDITED, storage.fileContent(ROOT, FILE));
        assertFalse(restored.hasUnsavedChanges(fileTab.getId()));
        List<EditorDraft> remaining = store.load().getDrafts();
        assertEquals(1, remaining.size());
        assertEquals("untitled-1", remaining.get(0).getDisplayName());
        assertEquals("note", remaining.get(0).getContent());

        restored.closeTab(tabNamed(restored, "untitled-1").getId());

        assertTrue(store.load().getDrafts().isEmpty());
        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void saveAsClearsTheUntitledDraftOnSuccess() {
        viewModel.addUntitledTab("untitled-");
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, "notes");
        viewModel.flushDraftsNow();
        EditorTabsViewModel restored = newViewModel();
        AtomicBoolean saved = new AtomicBoolean(false);

        restored.saveDocumentAs(restored.getSelectedTabId().getValue(), WORKSPACE, ROOT,
                "notes.txt", new EditorTabsViewModel.SaveAsCallback() {
                    @Override
                    public void onSaved() {
                        saved.set(true);
                    }

                    @Override
                    public void onNameError(int messageRes) {
                    }

                    @Override
                    public void onFailed() {
                    }
                });

        assertTrue(saved.get());
        assertEquals("notes", storage.fileContent(ROOT, "notes.txt"));
        assertFalse(restored.hasUnsavedChanges(tabId));
        assertTrue(store.load().getDrafts().isEmpty());
        assertEquals("notes.txt",
                tabNamed(restored, "notes.txt").getDisplayName().replace(" •", ""));
    }

    @Test
    public void failedSaveKeepsTheDraftAndDirtyState() {
        prepareDirtyFileAndUntitled();
        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);
        storage.failWrites = true;
        AtomicBoolean failed = new AtomicBoolean(false);

        restored.saveTabWithOutcome(fileTab.getId(), new EditorTabsViewModel.SaveCallback() {
            @Override
            public void onSaved() {
            }

            @Override
            public void onSaveFailed() {
                failed.set(true);
            }
        });

        assertTrue(failed.get());
        assertTrue(restored.hasUnsavedChanges(fileTab.getId()));
        assertEquals(SAVED, storage.fileContent(ROOT, FILE));
        assertEquals(1, store.load().getDrafts().stream()
                .filter(EditorDraft::isFileBacked).count());
    }

    @Test
    public void discardAllDropsTabsAndDraftsForGood() {
        prepareDirtyFileAndUntitled();
        EditorTabsViewModel restored = newViewModel();
        assertEquals(2, restored.getTabs().getValue().size());

        restored.discardAllDrafts();

        assertTrue(restored.getTabs().getValue().isEmpty());
        assertNull(restored.getSelectedTabId().getValue());
        assertTrue(store.load().getDrafts().isEmpty());
        assertFalse(store.getDraftFile().exists());
        assertTrue(newViewModel().getTabs().getValue().isEmpty());
    }

    @Test
    public void corruptedSnapshotIsQuarantinedAndNewDraftsStillWork() throws IOException {
        Files.write(store.getDraftFile().toPath(),
                "this is not a draft snapshot\n".getBytes(StandardCharsets.UTF_8));

        EditorTabsViewModel restored = newViewModel();

        assertTrue(restored.getTabs().getValue().isEmpty());
        assertEquals(EditorMessages.textFor(R.string.editor_drafts_corrupted),
                restored.getMessageEvent().getValue());

        restored.addUntitledTab("untitled-");
        String tabId = restored.getSelectedTabId().getValue();
        restored.updateContent(tabId, "fresh work");
        restored.flushDraftsNow();

        EditorDraftStore.LoadResult loaded = store.load();
        assertFalse(loaded.isCorrupted());
        assertEquals(1, loaded.getDrafts().size());
        assertEquals("fresh work", loaded.getDrafts().get(0).getContent());
    }

    @Test
    public void draftAlreadyMatchingDiskIsDroppedInsteadOfRestored() {
        store.save(Collections.singletonList(fileDraft(SAVED, "older baseline")));

        EditorTabsViewModel restored = newViewModel();

        assertTrue(restored.getTabs().getValue().isEmpty());
        assertFalse(restored.hasAnyUnsavedChanges());
        assertTrue(store.load().getDrafts().isEmpty());
        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void revokedTreeStillRestoresTheDraftAndKeepsItWhenSavingFails() {
        prepareDirtyFileAndUntitled();
        storage.revokePermission(ROOT);
        storage.removeDirectory(ROOT);

        EditorTabsViewModel restored = newViewModel();

        assertEquals(2, restored.getTabs().getValue().size());
        EditorTab fileTab = tabNamed(restored, FILE);
        assertEquals(EDITED, documentOf(restored, fileTab).getContent());
        assertTrue(restored.hasUnsavedChanges(fileTab.getId()));

        restored.saveTab(fileTab.getId(), null);

        assertTrue("a failed save must leave the draft recoverable",
                restored.hasUnsavedChanges(fileTab.getId()));
        assertEquals(2, store.load().getDrafts().size());
    }

    @Test
    public void draftMergesIntoACleanTabOpenedBeforeTheLoadFinished() {
        store.save(Collections.singletonList(fileDraft("older", SAVED)));
        DeferredFirstExecutor executor = new DeferredFirstExecutor();
        EditorTabsViewModel pending = new EditorTabsViewModel(storage, executor,
                new InlineMainThread(), store, WORKSPACE);
        pending.openFile(WORKSPACE, ROOT, FILE);
        assertEquals(SAVED, pending.getSelectedDocument().getValue().getContent());

        executor.runDeferred();

        assertEquals(1, pending.getTabs().getValue().size());
        EditorDocument document = pending.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("older", document.getContent());
        assertEquals(SAVED, document.getSavedContent());
        assertTrue(document.isDirty());
    }

    @Test
    public void newerOpenEditsWinOverAnOlderDraft() {
        store.save(Collections.singletonList(fileDraft("older", SAVED)));
        DeferredFirstExecutor executor = new DeferredFirstExecutor();
        EditorTabsViewModel pending = new EditorTabsViewModel(storage, executor,
                new InlineMainThread(), store, WORKSPACE);
        pending.openFile(WORKSPACE, ROOT, FILE);
        String tabId = pending.getSelectedTabId().getValue();
        pending.updateContent(tabId, "newer");

        executor.runDeferred();

        assertEquals(1, pending.getTabs().getValue().size());
        assertEquals("newer", pending.getSelectedDocument().getValue().getContent());
        assertEquals("newer", store.load().getDrafts().get(0).getContent());
    }

    @Test
    public void tabClosedBeforeTheLoadFinishedIsNotResurrected() {
        store.save(Arrays.asList(fileDraft("older", SAVED), untitledDraft("kept")));
        DeferredFirstExecutor executor = new DeferredFirstExecutor();
        EditorTabsViewModel pending = new EditorTabsViewModel(storage, executor,
                new InlineMainThread(), store, WORKSPACE);
        pending.openFile(WORKSPACE, ROOT, FILE);
        pending.closeTab(pending.getSelectedTabId().getValue());

        executor.runDeferred();

        assertEquals(1, pending.getTabs().getValue().size());
        assertEquals("untitled-1 •", pending.getTabs().getValue().get(0).getDisplayName());
        assertEquals("kept", pending.getSelectedDocument().getValue().getContent());
        List<EditorDraft> remaining = store.load().getDrafts();
        assertEquals(1, remaining.size());
        assertFalse(remaining.get(0).isFileBacked());
    }

    @Test
    public void discardRequestedBeforeTheLoadFinishedWins() {
        store.save(Collections.singletonList(untitledDraft("should not return")));
        DeferredFirstExecutor executor = new DeferredFirstExecutor();
        EditorTabsViewModel pending = new EditorTabsViewModel(storage, executor,
                new InlineMainThread(), store, WORKSPACE);

        pending.discardAllDrafts();
        executor.runDeferred();

        assertTrue(pending.getTabs().getValue().isEmpty());
        assertTrue(store.load().getDrafts().isEmpty());
    }

    @Test
    public void blankUntitledTabIsNotDrafted() {
        viewModel.addUntitledTab("untitled-");
        viewModel.flushDraftsNow();

        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void localDraftWriteFailureIsReportedOnce() {
        EditorDraftStore failing = new EditorDraftStore() {
            @NonNull
            @Override
            public LoadResult load() {
                return LoadResult.empty();
            }

            @NonNull
            @Override
            public SaveResult save(@NonNull List<EditorDraft> drafts) {
                return SaveResult.failed();
            }

            @Override
            public void clear() {
            }
        };
        EditorTabsViewModel subject = new EditorTabsViewModel(storage, directExecutor(),
                new InlineMainThread(), failing, WORKSPACE);
        subject.addUntitledTab("untitled-");
        String tabId = subject.getSelectedTabId().getValue();

        subject.updateContent(tabId, "hello");

        assertEquals(EditorMessages.textFor(R.string.editor_drafts_not_persisted),
                subject.getMessageEvent().getValue());

        subject.clearMessageEvent();
        subject.updateContent(tabId, "hello again");
        assertNull("a repeated failure must not spam the same message",
                subject.getMessageEvent().getValue());
    }

    // -------------------------------------------------------------- Step 8 hardening

    @Test
    public void firstEditIsCheckpointedImmediatelyAndBurstsCoalesce() {
        CountingDraftStore counting = new CountingDraftStore(store);
        QueuedMainThread main = new QueuedMainThread();
        EditorTabsViewModel subject = new EditorTabsViewModel(storage, directExecutor(),
                main, counting, WORKSPACE);
        main.runNext(); // the constructor's draft-load result
        main.clear();
        subject.addUntitledTab("untitled-");
        String tabId = subject.getSelectedTabId().getValue();

        // The first edit of a quiet period is queued with no debounce delay.
        subject.updateContent(tabId, "a");
        assertEquals(1, main.pending());
        assertEquals(0L, main.lastDelay());
        assertEquals(0, counting.saves);

        // Later edits in the same burst share that single pending snapshot.
        subject.updateContent(tabId, "ab");
        subject.updateContent(tabId, "abc");
        assertEquals(1, main.pending());
        assertEquals(0, counting.saves);

        main.runNext();
        assertEquals(1, counting.saves);
        assertEquals("abc", store.load().getDrafts().get(0).getContent());
    }

    @Test
    public void failedDraftWritesRetryThenStop() {
        FailingDraftStore failing = new FailingDraftStore();
        DeferredDelayedMainThread main = new DeferredDelayedMainThread();
        EditorTabsViewModel subject = new EditorTabsViewModel(storage, directExecutor(),
                main, failing, WORKSPACE);
        subject.addUntitledTab("untitled-");
        String tabId = subject.getSelectedTabId().getValue();

        subject.updateContent(tabId, "hello");
        assertEquals(1, failing.saves);
        assertEquals(EditorMessages.textFor(R.string.editor_drafts_not_persisted),
                subject.getMessageEvent().getValue());
        assertEquals(1, main.pendingDelays());
        assertEquals(5_000L, main.lastDelay());

        subject.clearMessageEvent();
        main.runNextDelayed();
        assertEquals(2, failing.saves);
        assertNull("retries must not repeat the failure message",
                subject.getMessageEvent().getValue());
        main.runNextDelayed();
        assertEquals(3, failing.saves);
        main.runNextDelayed();
        assertEquals(4, failing.saves);
        assertTrue("retries are bounded", main.pendingDelays() == 0);
    }

    @Test
    public void skippedDraftsWarnOnceUntilTheNextCleanWrite() {
        StubDraftStore stub = new StubDraftStore();
        stub.nextResult = EditorDraftStore.SaveResult.of(1, 2);
        EditorTabsViewModel subject = new EditorTabsViewModel(storage, directExecutor(),
                new InlineMainThread(), stub, WORKSPACE);
        subject.addUntitledTab("untitled-");
        String tabId = subject.getSelectedTabId().getValue();

        subject.updateContent(tabId, "a");
        assertEquals(EditorMessages.textFor(R.string.editor_drafts_limit_reached),
                subject.getMessageEvent().getValue());

        subject.clearMessageEvent();
        subject.updateContent(tabId, "ab");
        assertNull("an ongoing limit problem must warn only once",
                subject.getMessageEvent().getValue());

        stub.nextResult = EditorDraftStore.SaveResult.of(1, 0);
        subject.updateContent(tabId, "abc");
        assertNull("a clean write resets the warning streak",
                subject.getMessageEvent().getValue());

        stub.nextResult = EditorDraftStore.SaveResult.of(1, 2);
        subject.updateContent(tabId, "abcd");
        assertEquals("a new limit streak warns again",
                EditorMessages.textFor(R.string.editor_drafts_limit_reached),
                subject.getMessageEvent().getValue());
    }

    @Test
    public void fileDraftChangedOnDiskRestoresAsASafeRecoveredTab() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, EDITED);
        viewModel.flushDraftsNow();

        storage.writeFileAtomic(ROOT, FILE, "externally changed");

        EditorTabsViewModel restored = newViewModel();

        assertEquals("externally changed", storage.fileContent(ROOT, FILE));
        assertEquals(1, restored.getTabs().getValue().size());
        EditorTab recoveredTab = tabNamed(restored, FILE + " (recovered)");
        EditorDocument document = documentOf(restored, recoveredTab);
        assertEquals(EDITED, document.getContent());
        assertEquals("", document.getParentTreeUri());
        assertTrue(document.isDirty());
        assertEquals(EditorMessages.textFor(R.string.editor_drafts_recovered_conflicts),
                restored.getMessageEvent().getValue());

        List<EditorDraft> rewritten = store.load().getDrafts();
        assertEquals(1, rewritten.size());
        assertFalse("the conflicted draft must no longer target the source file",
                rewritten.get(0).isFileBacked());

        restored.saveSelected();
        assertEquals("a recovered tab must not reach the source file",
                "externally changed", storage.fileContent(ROOT, FILE));
        assertEquals(restored.getSelectedTabId().getValue(),
                restored.getSaveAsRequestEvent().getValue());
    }

    @Test
    public void sourceChangedAfterRestoreIsDetachedInsteadOfOverwritten() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, EDITED);
        viewModel.flushDraftsNow();

        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);
        assertNotNull(fileTab);

        storage.writeFileAtomic(ROOT, FILE, "externally changed");
        restored.saveTab(fileTab.getId(), null);

        assertEquals("the changed source must never be overwritten",
                "externally changed", storage.fileContent(ROOT, FILE));
        EditorTab recoveredTab = tabNamed(restored, FILE + " (recovered)");
        EditorDocument document = documentOf(restored, recoveredTab);
        assertEquals(EDITED, document.getContent());
        assertEquals("", document.getParentTreeUri());
        assertTrue("the recovered text is still unsaved",
                restored.hasUnsavedChanges(recoveredTab.getId()));
        assertEquals(EditorMessages.textFor(R.string.editor_draft_file_conflict, FILE),
                restored.getMessageEvent().getValue());

        List<EditorDraft> rewritten = store.load().getDrafts();
        assertEquals(1, rewritten.size());
        assertFalse(rewritten.get(0).isFileBacked());

        restored.saveSelected();
        assertEquals("externally changed", storage.fileContent(ROOT, FILE));
        assertEquals(recoveredTab.getId(), restored.getSaveAsRequestEvent().getValue());
    }

    @Test
    public void saveAfterSafAccessIsRestoredClearsTheFileDraft() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, EDITED);
        viewModel.flushDraftsNow();

        storage.revokePermission(ROOT);
        storage.removeDirectory(ROOT);

        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);
        assertNotNull(fileTab);
        assertTrue(restored.hasUnsavedChanges(fileTab.getId()));

        storage.grantPermission(ROOT);
        storage.restoreDirectory(ROOT, Collections.singletonMap(FILE, SAVED));

        restored.saveTab(fileTab.getId(), null);

        assertEquals(EDITED, storage.fileContent(ROOT, FILE));
        assertFalse(restored.hasUnsavedChanges(fileTab.getId()));
        assertTrue("a confirmed save must remove the recovery draft",
                store.load().getDrafts().isEmpty());
        assertFalse(store.getDraftFile().exists());
    }

    @Test
    public void existingButUnreadableSourceIsNotOverwritten() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, EDITED);
        viewModel.flushDraftsNow();

        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);
        assertNotNull(fileTab);

        storage.failReads = true;
        restored.saveTab(fileTab.getId(), null);

        assertEquals("an unverifiable source must never be written",
                SAVED, storage.fileContent(ROOT, FILE));
        assertTrue(restored.hasUnsavedChanges(fileTab.getId()));
        assertEquals(EditorMessages.textFor(R.string.toast_save_failed),
                restored.getMessageEvent().getValue());
        assertEquals(1, store.load().getDrafts().size());

        storage.failReads = false;
        restored.saveTab(fileTab.getId(), null);

        assertEquals(EDITED, storage.fileContent(ROOT, FILE));
        assertFalse(restored.hasUnsavedChanges(fileTab.getId()));
        assertTrue(store.load().getDrafts().isEmpty());
    }

    @Test
    public void failedSaveWhileAccessIsStillRevokedKeepsTheDraft() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String tabId = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(tabId, EDITED);
        viewModel.flushDraftsNow();

        storage.revokePermission(ROOT);

        EditorTabsViewModel restored = newViewModel();
        EditorTab fileTab = tabNamed(restored, FILE);
        assertNotNull(fileTab);

        restored.saveTab(fileTab.getId(), null);

        assertTrue(restored.hasUnsavedChanges(fileTab.getId()));
        assertEquals(EditorMessages.textFor(R.string.toast_save_failed),
                restored.getMessageEvent().getValue());
        assertEquals("the draft must stay recoverable",
                1, store.load().getDrafts().size());

        // Restoring access later lets the same tab save normally.
        storage.grantPermission(ROOT);
        storage.restoreDirectory(ROOT, Collections.singletonMap(FILE, SAVED));
        restored.saveTab(fileTab.getId(), null);

        assertEquals(EDITED, storage.fileContent(ROOT, FILE));
        assertFalse(restored.hasUnsavedChanges(fileTab.getId()));
        assertTrue(store.load().getDrafts().isEmpty());
    }

    // ---------------------------------------------------------------------- helpers

    private void prepareDirtyFileAndUntitled() {
        viewModel.openFile(WORKSPACE, ROOT, FILE);
        String fileTab = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(fileTab, EDITED);
        viewModel.addUntitledTab("untitled-");
        String untitledTab = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(untitledTab, "note");
        viewModel.flushDraftsNow();
    }

    private EditorTabsViewModel newViewModel() {
        return new EditorTabsViewModel(storage, directExecutor(), new InlineMainThread(),
                store, WORKSPACE);
    }

    private static EditorDraft fileDraft(String content, String savedContent) {
        return new EditorDraft("file:" + ROOT + "\n" + FILE, true, ROOT, FILE, FILE,
                content, savedContent, 0, 0, System.currentTimeMillis());
    }

    private static EditorDraft untitledDraft(String content) {
        return new EditorDraft("untitled:1", false, "", "", "untitled-1", content, "",
                0, 0, System.currentTimeMillis());
    }

    private static EditorTab tabNamed(EditorTabsViewModel viewModel, String name) {
        List<EditorTab> tabs = viewModel.getTabs().getValue();
        if (tabs != null) {
            for (EditorTab tab : tabs) {
                if (tab.getDisplayName().equals(name)
                        || tab.getDisplayName().equals(name + " •")) {
                    return tab;
                }
            }
        }
        fail("No tab named " + name);
        return null;
    }

    private static EditorDocument documentOf(EditorTabsViewModel viewModel, EditorTab tab) {
        viewModel.selectTab(tab.getId());
        return viewModel.getSelectedDocument().getValue();
    }

    private static ExecutorService directExecutor() {
        return new AbstractExecutorService() {
            private boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @NonNull
            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return new ArrayList<>();
            }

            @Override
            public boolean isShutdown() {
                return shutdown;
            }

            @Override
            public boolean isTerminated() {
                return shutdown;
            }

            @Override
            public boolean awaitTermination(long timeout, @NonNull TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(@NonNull Runnable command) {
                command.run();
            }
        };
    }

    /** Queues every main-thread task so a burst can be inspected before it runs. */
    private static final class QueuedMainThread implements EditorTabsViewModel.MainThread {
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<Long> delays = new ArrayList<>();

        @Override
        public void post(@NonNull Runnable work) {
            tasks.add(work);
            delays.add(0L);
        }

        @Override
        public void postDelayed(@NonNull Runnable work, long delayMs) {
            tasks.add(work);
            delays.add(delayMs);
        }

        int pending() {
            return tasks.size();
        }

        long lastDelay() {
            return delays.get(delays.size() - 1);
        }

        void runNext() {
            Runnable next = tasks.remove(0);
            delays.remove(0);
            next.run();
        }

        void clear() {
            tasks.clear();
            delays.clear();
        }
    }

    /** Runs posts inline but keeps delayed work queued, exposing draft-write scheduling. */
    private static final class DeferredDelayedMainThread implements EditorTabsViewModel.MainThread {
        private final List<Runnable> delayed = new ArrayList<>();
        private final List<Long> delays = new ArrayList<>();

        @Override
        public void post(@NonNull Runnable work) {
            work.run();
        }

        @Override
        public void postDelayed(@NonNull Runnable work, long delayMs) {
            delayed.add(work);
            delays.add(delayMs);
        }

        int pendingDelays() {
            return delayed.size();
        }

        long lastDelay() {
            return delays.get(delays.size() - 1);
        }

        void runNextDelayed() {
            Runnable next = delayed.remove(0);
            delays.remove(0);
            next.run();
        }
    }

    /** Counts snapshots reaching the real store so coalescing can be asserted. */
    private static final class CountingDraftStore implements EditorDraftStore {
        private final EditorDraftStore delegate;
        int saves;

        CountingDraftStore(@NonNull EditorDraftStore delegate) {
            this.delegate = delegate;
        }

        @NonNull
        @Override
        public LoadResult load() {
            return delegate.load();
        }

        @NonNull
        @Override
        public SaveResult save(@NonNull List<EditorDraft> drafts) {
            saves++;
            return delegate.save(drafts);
        }

        @Override
        public void clear() {
            delegate.clear();
        }
    }

    private static final class FailingDraftStore implements EditorDraftStore {
        int saves;

        @NonNull
        @Override
        public LoadResult load() {
            return LoadResult.empty();
        }

        @NonNull
        @Override
        public SaveResult save(@NonNull List<EditorDraft> drafts) {
            saves++;
            return SaveResult.failed();
        }

        @Override
        public void clear() {
        }
    }

    /** Returns a fixed result per save so caller-side limit handling can be exercised. */
    private static final class StubDraftStore implements EditorDraftStore {
        SaveResult nextResult = SaveResult.of(1, 0);

        @NonNull
        @Override
        public LoadResult load() {
            return LoadResult.empty();
        }

        @NonNull
        @Override
        public SaveResult save(@NonNull List<EditorDraft> drafts) {
            return nextResult;
        }

        @Override
        public void clear() {
        }
    }

    /**
     * Defers only the first submitted task, which is always the constructor's draft load.
     * That lets a test open a tab (and possibly edit it) before recovery is applied; every
     * later submission runs inline, including the snapshot write recovery schedules.
     */
    private static final class DeferredFirstExecutor extends AbstractExecutorService {
        private Runnable deferred;
        private boolean released;
        private boolean shutdown;

        @Override
        public void execute(@NonNull Runnable command) {
            if (!released && deferred == null) {
                deferred = command;
                return;
            }
            command.run();
        }

        void runDeferred() {
            Runnable task = deferred;
            deferred = null;
            released = true;
            if (task != null) {
                task.run();
            }
        }

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @NonNull
        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            return new ArrayList<>();
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown;
        }

        @Override
        public boolean awaitTermination(long timeout, @NonNull TimeUnit unit) {
            return true;
        }
    }
}
