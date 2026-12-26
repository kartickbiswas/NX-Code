package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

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

/**
 * Session restoration at the ViewModel level: clean tabs reopen from a validated workspace
 * root, drafts layer on top without duplicating tabs, and sessions survive transient access
 * loss without ever overwriting storage.
 */
public class EditorSessionRestoreTest {

    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static final String WORKSPACE = "ws-session";
    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String ROOT_TWO = FakeWorkspaceStorage.ROOT + "-two";
    private static final String FILE_A = "a.js";
    private static final String FILE_B = "b.js";
    private static final String CONTENT_A = "const a = 1;";
    private static final String CONTENT_B = "const b = 2;";

    private FakeWorkspaceStorage storage;
    private FileEditorDraftStore drafts;
    private FileEditorSessionStore sessions;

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
        storage.grantPermission(ROOT_TWO);
        storage.addDirectory(ROOT);
        storage.addDirectory(ROOT_TWO);
        storage.writeFileAtomic(ROOT, FILE_A, CONTENT_A);
        storage.writeFileAtomic(ROOT, FILE_B, CONTENT_B);
        drafts = new FileEditorDraftStore(folder.newFolder("editor-drafts"), WORKSPACE);
        sessions = new FileEditorSessionStore(folder.newFolder("editor-sessions"), WORKSPACE);
    }

    @Test
    public void cleanSessionRestoresTabsInOrderAndSelection() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabA = first.openFile(WORKSPACE, ROOT, FILE_A);
        String tabB = first.openFile(WORKSPACE, ROOT, FILE_B);
        first.selectTab(tabA);
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(2, restored.getTabs().getValue().size());
        assertEquals(FILE_A, restored.getTabs().getValue().get(0).getDisplayName());
        assertEquals(FILE_B, restored.getTabs().getValue().get(1).getDisplayName());
        assertEquals(tabA, restored.getTabs().getValue().get(0).getId());
        assertEquals(tabB, restored.getTabs().getValue().get(1).getId());
        assertEquals(tabA, restored.getSelectedTabId().getValue());
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals(CONTENT_A, document.getContent());
        assertEquals(CONTENT_A, document.getSavedContent());
        assertFalse(document.isDirty());
        assertEquals("restoring a session must not write a file",
                CONTENT_A, storage.fileContent(ROOT, FILE_A));
    }

    @Test
    public void disabledSessionRestoreDoesNotReopenCleanTabs() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModelWithoutRestore(WORKSPACE);

        assertTrue(restored.getTabs().getValue().isEmpty());
        EditorSession stored = sessions.load().getSession();
        assertNotNull("the stored session must survive for when the option returns", stored);
        assertEquals(1, stored.getTabs().size());
    }

    @Test
    public void disabledSessionRestoreStillRecoversUnsavedDrafts() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabId = first.openFile(WORKSPACE, ROOT, FILE_A);
        first.updateContent(tabId, "edited");
        first.flushDraftsNow();
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModelWithoutRestore(WORKSPACE);

        assertEquals("the unsaved edit must still come back",
                1, restored.getTabs().getValue().size());
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("edited", document.getContent());
        assertEquals(CONTENT_A, document.getSavedContent());
        assertTrue(restored.hasUnsavedChanges(restored.getSelectedTabId().getValue()));
        assertEquals("the draft must never reach the source file",
                CONTENT_A, storage.fileContent(ROOT, FILE_A));
    }

    @Test
    public void disabledSessionRestoreNeverRewritesTheStoredSession() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();

        EditorTabsViewModel disabled = newViewModelWithoutRestore(WORKSPACE);
        disabled.openFile(WORKSPACE, ROOT, FILE_B);
        disabled.flushSessionNow();

        EditorSession stored = sessions.load().getSession();
        assertNotNull(stored);
        assertEquals("the disabled option must not overwrite the old tab list",
                1, stored.getTabs().size());
        assertEquals(FILE_A, stored.getTabs().get(0).getFileName());
    }

    @Test
    public void untitledSessionTabWithoutTextRestoresAsAnEmptyStub() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.addUntitledTab("untitled-");
        String tabId = first.getSelectedTabId().getValue();
        assertNotNull(tabId);
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(1, restored.getTabs().getValue().size());
        assertEquals("untitled-1", restored.getTabs().getValue().get(0).getDisplayName());
        assertEquals(tabId, restored.getTabs().getValue().get(0).getId());
        assertNull(restored.getSelectedDocument().getValue());
        assertFalse(restored.hasUnsavedChanges(tabId));

        restored.addUntitledTab("untitled-");
        EditorTab added = restored.getTabs().getValue().get(1);
        assertEquals("untitled-2", added.getDisplayName());
        assertNotEquals("a restored id must never be reused", tabId, added.getId());
    }

    @Test
    public void untitledDraftMergesIntoItsSessionTab() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.addUntitledTab("untitled-");
        String tabId = first.getSelectedTabId().getValue();
        first.updateContent(tabId, "note");
        first.flushDraftsNow();
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals("session and draft must not duplicate the tab",
                1, restored.getTabs().getValue().size());
        EditorTab tab = restored.getTabs().getValue().get(0);
        assertEquals(tabId, tab.getId());
        assertEquals("untitled-1 •", tab.getDisplayName());
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("note", document.getContent());
        assertEquals("", document.getSavedContent());
        assertTrue(document.isDirty());
    }

    @Test
    public void fileDraftMergesIntoItsRestoredSessionTab() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabId = first.openFile(WORKSPACE, ROOT, FILE_A);
        first.updateContent(tabId, "const a = 99;");
        first.flushDraftsNow();
        first.flushSessionNow();

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(1, restored.getTabs().getValue().size());
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("const a = 99;", document.getContent());
        assertEquals(CONTENT_A, document.getSavedContent());
        assertTrue(document.isDirty());
        assertEquals(ROOT, document.getParentTreeUri());
        assertEquals(FILE_A, document.getFileName());
        assertEquals("the draft must never reach the source file",
                CONTENT_A, storage.fileContent(ROOT, FILE_A));
    }

    @Test
    public void multipleWorkspacesKeepSeparateSessions() throws IOException {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();

        FileEditorDraftStore otherDrafts =
                new FileEditorDraftStore(folder.newFolder("other-drafts"), "ws-two");
        FileEditorSessionStore otherSessions =
                new FileEditorSessionStore(folder.newFolder("other-sessions"), "ws-two");
        EditorTabsViewModel other = new EditorTabsViewModel(storage, directExecutor(),
                new InlineMainThread(), otherDrafts, otherSessions, rootLookup(), "ws-two",
                " (recovered)");

        assertTrue(other.getTabs().getValue().isEmpty());
        EditorSession stored = sessions.load().getSession();
        assertNotNull(stored);
        assertEquals(WORKSPACE, stored.getWorkspaceId());
        assertEquals(1, stored.getTabs().size());
        assertEquals(FILE_A, stored.getTabs().get(0).getFileName());
    }

    @Test
    public void sessionCarryingAnotherWorkspaceIdIsRejected() {
        EditorSession foreign = new EditorSession("someone-else",
                Collections.singletonList(new EditorSession.Tab("tab-1", true, ROOT,
                        FILE_A, FILE_A)), "tab-1");
        assertTrue(sessions.save(foreign));

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertTrue(restored.getTabs().getValue().isEmpty());
        assertNull(sessions.load().getSession());
    }

    @Test
    public void draftOutsideWorkspaceRootIsKeptButNotRestored() {
        // The record was reconnected to a different folder: a draft left behind from the
        // old root can no longer be proven to belong to this workspace, exactly like a
        // session tab — it must not reopen, and it must not be erased either.
        storage.writeFileAtomic(ROOT_TWO, FILE_A, CONTENT_A);
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabId = first.openFile(WORKSPACE, ROOT_TWO, FILE_A);
        first.updateContent(tabId, "edited under the old root");
        first.flushDraftsNow();

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertTrue("a draft from a folder this workspace no longer owns must not reopen",
                restored.getTabs().getValue().isEmpty());
        assertEquals("and it must be kept stored for the record that still owns it",
                1, drafts.load().getDrafts().size());
    }

    @Test
    public void deletedFileIsDroppedAndTheSessionIsRewritten() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.openFile(WORKSPACE, ROOT, FILE_B);
        first.flushSessionNow();

        assertTrue(storage.deleteFile(ROOT, FILE_A));

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(1, restored.getTabs().getValue().size());
        assertEquals(FILE_B, restored.getTabs().getValue().get(0).getDisplayName());
        EditorSession rewritten = sessions.load().getSession();
        assertNotNull(rewritten);
        assertEquals(1, rewritten.getTabs().size());
        assertEquals(FILE_B, rewritten.getTabs().get(0).getFileName());
    }

    @Test
    public void revokedAccessKeepsTheSessionForWhenAccessReturns() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabId = first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();

        storage.revokePermission(ROOT);
        storage.removeDirectory(ROOT);

        EditorTabsViewModel offline = newViewModel(WORKSPACE);
        assertTrue(offline.getTabs().getValue().isEmpty());
        // Backgrounding while offline must not erase the stored tab list.
        offline.flushSessionNow();
        EditorSession retained = sessions.load().getSession();
        assertNotNull(retained);
        assertEquals(1, retained.getTabs().size());
        assertEquals(tabId, retained.getTabs().get(0).getTabId());

        storage.grantPermission(ROOT);
        storage.restoreDirectory(ROOT,
                new java.util.LinkedHashMap<>(Collections.singletonMap(FILE_A, CONTENT_A)));

        EditorTabsViewModel recovered = newViewModel(WORKSPACE);
        assertEquals(1, recovered.getTabs().getValue().size());
        EditorDocument document = recovered.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals(CONTENT_A, document.getContent());
        assertFalse(document.isDirty());
        assertEquals(CONTENT_A, storage.fileContent(ROOT, FILE_A));
    }

    @Test
    public void missingWorkspaceRecordKeepsTheSessionUntouched() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();

        EditorTabsViewModel deleted = new EditorTabsViewModel(storage, directExecutor(),
                new InlineMainThread(), drafts, sessions, id -> null, WORKSPACE,
                " (recovered)");
        assertTrue(deleted.getTabs().getValue().isEmpty());
        deleted.flushSessionNow();
        assertEquals("an unknown workspace must not erase the stored tab list",
                1, sessions.load().getSession().getTabs().size());
        deleted.flushDraftsNow();
        assertTrue(drafts.load().getDrafts().isEmpty());

        // Re-registering the same id makes the untouched session usable again.
        EditorTabsViewModel reconnected = newViewModel(WORKSPACE);
        assertEquals(1, reconnected.getTabs().getValue().size());
    }

    @Test
    public void malformedSessionIsQuarantinedAndDraftsStillRestore() throws IOException {
        Files.write(sessions.getSessionFile().toPath(),
                "garbage session\n".getBytes(StandardCharsets.UTF_8));
        drafts.save(Collections.singletonList(new EditorDraft(
                "file:" + ROOT + "\n" + FILE_A, true, ROOT, FILE_A, FILE_A,
                "draft text", CONTENT_A, 0, 0, System.currentTimeMillis())));

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(1, restored.getTabs().getValue().size());
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("draft text", document.getContent());
        assertTrue(document.isDirty());
        assertEquals(CONTENT_A, storage.fileContent(ROOT, FILE_A));

        EditorSession rewritten = sessions.load().getSession();
        assertFalse(sessions.load().isCorrupted());
        assertNotNull("a salvaged session must be written after the quarantine",
                rewritten);
        assertEquals(1, rewritten.getTabs().size());
        assertEquals(FILE_A, rewritten.getTabs().get(0).getFileName());
    }

    @Test
    public void selectedTabFallsBackWhenItsFileIsGone() {
        assertTrue(sessions.save(new EditorSession(WORKSPACE, Arrays.asList(
                new EditorSession.Tab("tab-1", true, ROOT, FILE_A, FILE_A),
                new EditorSession.Tab("tab-2", true, ROOT, FILE_B, FILE_B)), "tab-2")));
        assertTrue(storage.deleteFile(ROOT, FILE_B));

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        assertEquals(1, restored.getTabs().getValue().size());
        EditorTab tab = restored.getTabs().getValue().get(0);
        assertEquals("tab-1", tab.getId());
        assertEquals("tab-1", restored.getSelectedTabId().getValue());
        assertEquals(FILE_A, restored.getSelectedDocument().getValue().getFileName());
    }

    @Test
    public void externalChangeBetweenSessionsIsShownInsteadOfOverwritten() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        first.openFile(WORKSPACE, ROOT, FILE_A);
        first.flushSessionNow();
        assertTrue(storage.writeFileAtomic(ROOT, FILE_A, "changed outside NX Code"));

        EditorTabsViewModel restored = newViewModel(WORKSPACE);

        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("changed outside NX Code", document.getContent());
        assertEquals("changed outside NX Code", document.getSavedContent());
        assertFalse(document.isDirty());
        assertEquals("changed outside NX Code", storage.fileContent(ROOT, FILE_A));
    }

    @Test
    public void discardAllRemovesBothTheSessionAndDrafts() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String fileTab = first.openFile(WORKSPACE, ROOT, FILE_A);
        first.updateContent(fileTab, "edited");
        first.addUntitledTab("untitled-");
        String untitled = first.getSelectedTabId().getValue();
        first.updateContent(untitled, "note");
        first.flushDraftsNow();
        first.flushSessionNow();

        first.discardAllDrafts();

        assertTrue(first.getTabs().getValue().isEmpty());
        assertNull(sessions.load().getSession());
        assertTrue(drafts.load().getDrafts().isEmpty());
        assertTrue(newViewModel(WORKSPACE).getTabs().getValue().isEmpty());
    }

    @Test
    public void discardSessionKeepsDraftsButDropsTheTabStructure() {
        EditorTabsViewModel first = newViewModel(WORKSPACE);
        String tabId = first.openFile(WORKSPACE, ROOT, FILE_A);
        first.updateContent(tabId, "edited");
        first.flushDraftsNow();
        first.flushSessionNow();

        first.discardSession();

        assertNull(sessions.load().getSession());
        assertEquals(1, drafts.load().getDrafts().size());

        EditorTabsViewModel restored = newViewModel(WORKSPACE);
        assertEquals("draft-only recovery must still work without a session",
                1, restored.getTabs().getValue().size());
        assertEquals("edited", restored.getSelectedDocument().getValue().getContent());
        assertTrue(restored.hasUnsavedChanges(restored.getSelectedTabId().getValue()));
    }

    @Test
    public void tabClosedBeforeTheSessionLoadFinishedIsNotResurrected() {
        assertTrue(sessions.save(new EditorSession(WORKSPACE,
                Collections.singletonList(new EditorSession.Tab("tab-1", false, "", "",
                        "untitled-1")), "tab-1")));
        drafts.save(Collections.singletonList(new EditorDraft("untitled:tab-1", false,
                "", "", "untitled-1", "note", "", 0, 0, System.currentTimeMillis())));
        DeferredFirstExecutor executor = new DeferredFirstExecutor();
        CountingDraftStore counting = new CountingDraftStore(drafts);
        CountingSessionStore sessionsSpy = new CountingSessionStore(sessions);
        EditorTabsViewModel pending = new EditorTabsViewModel(storage, executor,
                new InlineMainThread(), counting, sessionsSpy, rootLookup(), WORKSPACE,
                " (recovered)");

        pending.addUntitledTab("untitled-");
        String earlyTab = pending.getSelectedTabId().getValue();
        assertEquals("tab-1", earlyTab);
        pending.closeTab(earlyTab);
        assertEquals("nothing may be written before the load completes",
                0, counting.saves);
        assertEquals(0, sessionsSpy.saves);

        executor.runDeferred();

        assertTrue("a tab the user closed must never come back",
                pending.getTabs().getValue().isEmpty());
        assertEquals("the explicit close must empty the stored drafts", 0,
                counting.lastSize);
        assertEquals(1, sessionsSpy.saves);
        assertTrue(drafts.load().getDrafts().isEmpty());
        assertNull(sessions.load().getSession());
    }

    @Test
    public void sessionWriteFailureDoesNotEmitDraftWarnings() {
        EditorSessionStore failing = new EditorSessionStore() {
            @NonNull
            @Override
            public LoadResult load() {
                return LoadResult.empty();
            }

            @Override
            public boolean save(@NonNull EditorSession session) {
                return false;
            }

            @Override
            public void clear() {
            }
        };
        EditorTabsViewModel subject = new EditorTabsViewModel(storage, directExecutor(),
                new InlineMainThread(), null, failing, rootLookup(), WORKSPACE,
                " (recovered)");
        subject.openFile(WORKSPACE, ROOT, FILE_A);
        subject.addUntitledTab("untitled-");

        assertNull("session persistence is best effort and must stay silent",
                subject.getMessageEvent().getValue());
        assertEquals(2, subject.getTabs().getValue().size());
    }

    // ---------------------------------------------------------------------- helpers

    private EditorTabsViewModel newViewModel(String workspaceId) {
        return new EditorTabsViewModel(storage, directExecutor(), new InlineMainThread(),
                drafts, sessions, rootLookup(), workspaceId, " (recovered)");
    }

    private EditorTabsViewModel newViewModelWithoutRestore(String workspaceId) {
        return new EditorTabsViewModel(storage, directExecutor(), new InlineMainThread(),
                drafts, sessions, rootLookup(), workspaceId, " (recovered)", false);
    }

    private static EditorTabsViewModel.WorkspaceRootLookup rootLookup() {
        return id -> WORKSPACE.equals(id) ? ROOT : (("ws-two".equals(id)) ? ROOT_TWO : null);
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

    /** Counts snapshots reaching the real store so pre-load writes can be inspected. */
    private static final class CountingDraftStore implements EditorDraftStore {
        private final EditorDraftStore delegate;
        int saves;
        int lastSize;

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
            lastSize = drafts.size();
            return delegate.save(drafts);
        }

        @Override
        public void clear() {
            delegate.clear();
        }
    }

    private static final class CountingSessionStore implements EditorSessionStore {
        private final EditorSessionStore delegate;
        int saves;
        int clears;
        int loads;

        CountingSessionStore(@NonNull EditorSessionStore delegate) {
            this.delegate = delegate;
        }

        @NonNull
        @Override
        public LoadResult load() {
            loads++;
            return delegate.load();
        }

        @Override
        public boolean save(@NonNull EditorSession session) {
            saves++;
            return delegate.save(session);
        }

        @Override
        public void clear() {
            clears++;
            delegate.clear();
        }
    }

    /** Holds the constructor's load task back so pre-load user actions can be tested. */
    private static final class DeferredFirstExecutor extends AbstractExecutorService {
        @Nullable
        private Runnable deferred;
        private boolean released;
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
            if (!released) {
                deferred = command;
                return;
            }
            command.run();
        }

        void runDeferred() {
            Runnable pending = deferred;
            assertNotNull(pending);
            deferred = null;
            released = true;
            pending.run();
        }
    }
}
