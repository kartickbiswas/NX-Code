package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;
import com.nexbytex.nxcode.ui.explorer.FileNameValidator;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;

/**
 * Covers the editor's tab, dirty-state and save flows on the JVM, using the fake storage
 * and an inline executor so work runs deterministically instead of on background threads.
 */
public class EditorTabsViewModelTest {

    /** Runs LiveData writes on the calling thread instead of a Looper the JVM lacks. */
    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    private static final String ROOT = FakeWorkspaceStorage.ROOT;
    private static final String FILE = "app.js";
    private static final String CONTENT = "const a = 1;";

    private FakeWorkspaceStorage storage;
    private ExecutorService executor;
    private EditorTabsViewModel viewModel;

    /** Runs work on the calling thread, standing in for the main thread's Looper. */
    private static final class InlineMainThread implements EditorTabsViewModel.MainThread {
        @Override
        public void post(@NonNull Runnable work) {
            work.run();
        }
    }

    @Before
    public void setUp() {
        storage = new FakeWorkspaceStorage();
        storage.grantPermission(ROOT);
        storage.addDirectory(ROOT);
        storage.writeFileAtomic(ROOT, FILE, CONTENT);
        executor = newDirectExecutor();
        viewModel = new EditorTabsViewModel(storage, executor, new InlineMainThread());
    }

    @Test
    public void untitledTabStartsWithNoDocument() {
        viewModel.addUntitledTab("untitled-");
        assertEquals(1, tabs().size());
        assertEquals("untitled-1", tabs().get(0).getDisplayName());
        assertFalse(viewModel.hasAnyUnsavedChanges());
        assertNull(viewModel.getSelectedDocument().getValue());
    }

    @Test
    public void untitledTabsNumberSequentiallyAndSelectLast() {
        viewModel.addUntitledTab("untitled-");
        viewModel.addUntitledTab("untitled-");
        assertEquals(2, tabs().size());
        assertEquals("untitled-2", tabs().get(1).getDisplayName());
        assertEquals(viewModel.getTabs().getValue().get(1).getId(),
                viewModel.getSelectedTabId().getValue());
    }

    @Test
    public void addingUntitledTabAfterFileStartsWithEmptyBuffer() {
        viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        assertNotNull(viewModel.getSelectedDocument().getValue());

        viewModel.addUntitledTab("untitled-");

        // The selected document goes null so the editor rebinds an empty surface —
        // otherwise the new tab would inherit the previous file's text and its first
        // keystroke would copy that text into the new buffer.
        assertNull(viewModel.getSelectedDocument().getValue());
        assertFalse(viewModel.hasAnyUnsavedChanges());

        String id = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(id, "fresh");
        assertEquals("fresh", viewModel.getSelectedDocument().getValue().getContent());
        // The file tab is untouched alongside the new "+" tab.
        assertEquals(2, tabs().size());
        assertEquals(FILE, tabs().get(0).getDisplayName());
        assertFalse(tabs().get(0).getDisplayName().endsWith("•"));
    }

    @Test
    public void editingUntitledTabTracksUnsavedChanges() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        assertNotNull(id);

        viewModel.updateContent(id, "hello");
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertTrue(viewModel.hasAnyUnsavedChanges());
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
        // The dirty tab is marked in the strip.
        assertTrue(tabs().get(0).getDisplayName().endsWith("•"));
    }

    @Test
    public void editingUnknownTabIsIgnored() {
        viewModel.updateContent("nope", "text");
        assertFalse(viewModel.hasAnyUnsavedChanges());
    }

    @Test
    public void untitledTabSaveRequestsSaveAsInsteadOfWriting() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(id, "hello");

        viewModel.saveTab(id, null);

        // No storage handle yet: the editor is asked to complete a Save As flow,
        // nothing is written, and the buffer stays dirty and intact.
        assertEquals(id, viewModel.getSaveAsRequestEvent().getValue());
        assertEquals(0, storage.directoryCount() - 1);
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void openingFileLoadsContentAndSelectsIt() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        assertNotNull(id);
        EditorDocument document = viewModel.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals(CONTENT, document.getContent());
        assertEquals(FILE, document.getFileName());
        assertEquals("ws-1", document.getWorkspaceId());
        assertFalse(document.isDirty());
    }

    @Test
    public void reopeningSameFileReusesTabInsteadOfDuplicating() {
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        String second = viewModel.openFile("ws-1", ROOT, FILE);

        assertEquals(first, second);
        assertEquals(1, tabs().size());
    }

    @Test
    public void openFileReportsUnreadableFolder() {
        storage.forceTreeState(ROOT, TreeState.NO_PERMISSION);

        viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        assertEquals("This folder can't be read. Storage access may have been revoked.",
                viewModel.getMessageEvent().getValue());
        assertTrue(tabs().isEmpty());
    }

    @Test
    public void openFileReportsMissingContent() {
        storage.removeDirectory(ROOT);
        storage.addDirectory(ROOT);

        viewModel.openFile("ws-1", ROOT, "ghost.js");
        awaitIdle();

        assertEquals("That didn't work. Check storage access and try again.",
                viewModel.getMessageEvent().getValue());
    }

    @Test
    public void openFileRefusesOversizedFileInsteadOfLoadingIt() {
        // Files are loaded whole into memory: past the 4 MB cap the open must be refused
        // with an explanation instead of risking an OOM crash.
        char[] chars = new char[4 * 1024 * 1024 + 1];
        java.util.Arrays.fill(chars, 'x');
        storage.writeFileAtomic(ROOT, "huge.dat", new String(chars));

        viewModel.openFile("ws-1", ROOT, "huge.dat");
        awaitIdle();

        assertEquals("This file is too large to open in the editor (limit 4 MB). Use "
                        + "another tool for large or binary files.",
                viewModel.getMessageEvent().getValue());
        assertTrue(tabs().isEmpty());
    }

    @Test
    public void openFileRefusesBinaryContent() {
        storage.writeFileAtomic(ROOT, "logo.png", "PNG\u0000header\u0000");

        viewModel.openFile("ws-1", ROOT, "logo.png");
        awaitIdle();

        assertEquals("This looks like a binary file, so it can't be opened as text.",
                viewModel.getMessageEvent().getValue());
        assertTrue(tabs().isEmpty());
    }

    @Test
    public void rapidSuccessiveOpensKeepBothTabsAndSelectTheLatest() {
        storage.writeFileAtomic(ROOT, "second.js", "const b = 2;");
        List<Runnable> queued = new java.util.ArrayList<>();
        EditorTabsViewModel delayed = new EditorTabsViewModel(storage,
                newQueuedExecutor(queued), new InlineMainThread());

        delayed.openFile("ws-1", ROOT, FILE);
        delayed.openFile("ws-1", ROOT, "second.js");
        // Both reads complete now, the first one first — as when the user taps two files
        // in quick succession while the executor is busy.
        for (int i = 0; i < queued.size(); i++) {
            queued.get(i).run();
        }

        assertEquals("the earlier open must not be silently dropped",
                2, delayed.getTabs().getValue().size());
        assertEquals("the newest request owns the selection",
                "second.js", delayed.getSelectedDocument().getValue().getFileName());
    }

    @Test
    public void staleOpenErrorIsStillReported() {
        List<Runnable> queued = new java.util.ArrayList<>();
        EditorTabsViewModel delayed = new EditorTabsViewModel(storage,
                newQueuedExecutor(queued), new InlineMainThread());

        delayed.openFile("ws-1", ROOT, "ghost.js"); // will fail
        delayed.openFile("ws-1", ROOT, FILE);       // will succeed
        // Finish the newer successful open first, then let the stale failing one land:
        // its error must still reach the user instead of being swallowed.
        queued.get(1).run();
        queued.get(0).run();

        assertEquals("That didn't work. Check storage access and try again.",
                delayed.getMessageEvent().getValue());
        assertEquals("the successful open stays open and selected",
                1, delayed.getTabs().getValue().size());
        assertEquals(FILE, delayed.getSelectedDocument().getValue().getFileName());
    }

    @Test
    public void savingFileWritesContentAndClearsDirty() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        assertTrue(viewModel.hasUnsavedChanges(id));

        viewModel.saveTab(id, null);
        awaitIdle();

        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void failedSaveKeepsTabDirtyAndReportsError() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        viewModel.saveTab(id, null);
        awaitIdle();

        assertEquals("Couldn't save this file. Check storage access and try again.",
                viewModel.getMessageEvent().getValue());
        assertTrue(viewModel.hasUnsavedChanges(id));
        // The edited text survives the failed write; nothing was discarded.
        assertEquals("const a = 2;", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void saveCallbackRunsOnlyAfterConfirmedWrite() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");

        boolean[] closed = {false};
        viewModel.saveTab(id, () -> closed[0] = true);
        awaitIdle();

        assertTrue(closed[0]);
        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
    }

    @Test
    public void failedSaveDoesNotRunCloseCallback() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        boolean[] closed = {false};
        viewModel.saveTab(id, () -> closed[0] = true);
        awaitIdle();

        assertFalse(closed[0]);
        assertNotNull(viewModel.getSelectedDocument().getValue());
    }

    @Test
    public void saveAllWritesEveryDirtyFileTab() {
        storage.writeFileAtomic(ROOT, "b.js", "b");
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        String second = viewModel.openFile("ws-1", ROOT, "b.js");
        awaitIdle();

        viewModel.updateContent(first, "A");
        viewModel.updateContent(second, "B");
        viewModel.saveAll();
        awaitIdle();

        assertEquals("A", storage.fileContent(ROOT, FILE));
        assertEquals("B", storage.fileContent(ROOT, "b.js"));
        assertFalse(viewModel.hasAnyUnsavedChanges());
    }

    @Test
    public void insertingAndDeletingTextTracksContentAndDirty() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        viewModel.updateContent(id, "const a = 12;"); // insert a digit
        assertEquals("const a = 12;",
                viewModel.getSelectedDocument().getValue().getContent());
        assertTrue(viewModel.hasUnsavedChanges(id));

        viewModel.updateContent(id, "const a = 1;"); // delete it again
        assertEquals("const a = 1;",
                viewModel.getSelectedDocument().getValue().getContent());
        // Identical to the saved baseline: editing back to the saved text is clean.
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void insertingAndDeletingNewlinesUpdatesContentLines() {
        // Model-level newline coverage: the document must carry inserted/deleted line
        // breaks exactly, which is what the gutter numbers count on screen. The gutter
        // itself is drawn by a View and is verified on the physical device.
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        viewModel.updateContent(id, "const a = 1;\nfunction b() {}\nfunction c() {}");
        String content = viewModel.getSelectedDocument().getValue().getContent();
        assertEquals(3, content.split("\n", -1).length);
        assertTrue(viewModel.hasUnsavedChanges(id));

        viewModel.updateContent(id, "const a = 1;");
        String reverted = viewModel.getSelectedDocument().getValue().getContent();
        assertEquals(-1, reverted.indexOf('\n'));
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void consecutiveNewlinesArePreservedInTheBuffer() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();

        viewModel.updateContent(id, "a\n\nb");

        // Two Enter presses in a row must leave an empty line, not collapse it.
        assertEquals("a\n\nb", viewModel.getSelectedDocument().getValue().getContent());
        assertEquals(3, viewModel.getSelectedDocument().getValue()
                .getContent().split("\n", -1).length);
        assertTrue(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void editingOneTabDoesNotTouchAnother() {
        storage.writeFileAtomic(ROOT, "b.js", "b");
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        String second = viewModel.openFile("ws-1", ROOT, "b.js");
        awaitIdle();

        viewModel.selectTab(first);
        viewModel.updateContent(first, "changed");
        viewModel.selectTab(second);

        assertEquals("b", viewModel.getSelectedDocument().getValue().getContent());
        assertFalse(viewModel.hasUnsavedChanges(second));

        viewModel.selectTab(first);
        assertEquals("changed", viewModel.getSelectedDocument().getValue().getContent());
        assertTrue(viewModel.hasUnsavedChanges(first));
    }

    @Test
    public void switchingTabsBackAndForthKeepsEachEditsAndDirtyFlags() {
        storage.writeFileAtomic(ROOT, "b.js", "b");
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        String second = viewModel.openFile("ws-1", ROOT, "b.js");
        awaitIdle();

        viewModel.updateContent(first, "A-edited");
        viewModel.selectTab(second);
        viewModel.updateContent(second, "B-edited");
        viewModel.selectTab(first);

        assertEquals("A-edited", viewModel.getSelectedDocument().getValue().getContent());
        assertTrue(viewModel.hasUnsavedChanges(first));
        viewModel.selectTab(second);
        assertEquals("B-edited", viewModel.getSelectedDocument().getValue().getContent());
        assertTrue(viewModel.hasUnsavedChanges(second));
        assertTrue(viewModel.hasUnsavedChanges(first));
    }

    @Test
    public void reopeningSavedFileShowsSavedContent() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 9;");
        viewModel.saveTab(id, null);
        awaitIdle();
        viewModel.closeTab(id);
        assertTrue(tabs().isEmpty());

        String reopened = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();

        assertEquals("const a = 9;",
                viewModel.getSelectedDocument().getValue().getContent());
        assertFalse(viewModel.hasUnsavedChanges(reopened));
        assertEquals("const a = 9;", storage.fileContent(ROOT, FILE));
    }

    @Test
    public void keepingTabOpenAfterUnsavedPromptPreservesEdits() {
        // The close dialog's "Keep open" (or cancelling the discard) issues no ViewModel
        // call at all, so the guarantee to test is that nothing else mutates the tab:
        // the edit and its dirty flag are still there and a later save still works.
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");

        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("const a = 2;",
                viewModel.getSelectedDocument().getValue().getContent());
        assertEquals(1, tabs().size());

        viewModel.saveTab(id, null);
        awaitIdle();
        assertFalse(viewModel.hasUnsavedChanges(id));
        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
    }

    @Test
    public void retryAfterFailedSaveSucceeds() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        viewModel.saveTab(id, null);
        awaitIdle();
        assertTrue(viewModel.hasUnsavedChanges(id));

        storage.failWrites = false;
        viewModel.saveTab(id, null);
        awaitIdle();

        assertFalse(viewModel.hasUnsavedChanges(id));
        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
    }

    @Test
    public void saveAllFailureKeepsEveryDirtyTabDirty() {
        storage.writeFileAtomic(ROOT, "b.js", "b");
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        String second = viewModel.openFile("ws-1", ROOT, "b.js");
        awaitIdle();
        viewModel.updateContent(first, "A");
        viewModel.updateContent(second, "B");
        storage.failWrites = true;

        viewModel.saveAll();
        awaitIdle();

        assertTrue(viewModel.hasUnsavedChanges(first));
        assertTrue(viewModel.hasUnsavedChanges(second));
        assertNotNull(viewModel.getMessageEvent().getValue());
        viewModel.selectTab(first);
        assertEquals("A", viewModel.getSelectedDocument().getValue().getContent());
        viewModel.selectTab(second);
        assertEquals("B", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void closingSelectedTabSelectsANeighbour() {
        String first = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.addUntitledTab("untitled-");
        assertEquals(2, tabs().size());

        viewModel.closeTab(viewModel.getSelectedTabId().getValue());

        assertEquals(1, tabs().size());
        assertEquals(first, viewModel.getSelectedTabId().getValue());
    }

    @Test
    public void closingLastTabClearsSelection() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();

        viewModel.closeTab(id);

        assertTrue(tabs().isEmpty());
        assertNull(viewModel.getSelectedTabId().getValue());
        assertNull(viewModel.getSelectedDocument().getValue());
    }

    @Test
    public void closingUnknownTabIsIgnored() {
        viewModel.addUntitledTab("untitled-");
        viewModel.closeTab("nope");
        assertEquals(1, tabs().size());
    }

    @Test
    public void displayNamesForMissingTabsAreNull() {
        assertNull(viewModel.findSelectedDisplayName());
        assertNull(viewModel.findSelectedDisplayNameFor("nope"));
    }

    @Test
    public void messageEventClearsAfterConsumption() {
        storage.forceTreeState(ROOT, TreeState.NO_PERMISSION);
        viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        assertNotNull(viewModel.getMessageEvent().getValue());

        viewModel.clearMessageEvent();

        assertNull(viewModel.getMessageEvent().getValue());
    }

    // --- Save-before-run outcomes (Run gate) ---

    @Test
    public void saveCallbackReportsSuccessOnlyAfterConfirmedWrite() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");

        boolean[] saved = {false};
        boolean[] failed = {false};
        viewModel.saveTabWithOutcome(id, new EditorTabsViewModel.SaveCallback() {
            @Override
            public void onSaved() {
                saved[0] = true;
            }

            @Override
            public void onSaveFailed() {
                failed[0] = true;
            }
        });
        awaitIdle();

        assertTrue(saved[0]);
        assertFalse(failed[0]);
        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void saveCallbackReportsFailureWithoutSuccessOnWriteError() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        boolean[] saved = {false};
        boolean[] failed = {false};
        viewModel.saveTabWithOutcome(id, new EditorTabsViewModel.SaveCallback() {
            @Override
            public void onSaved() {
                saved[0] = true;
            }

            @Override
            public void onSaveFailed() {
                failed[0] = true;
            }
        });
        awaitIdle();

        assertFalse(saved[0]);
        assertTrue(failed[0]);
        // Stale-content guard: the edit is still in memory only and the failure surfaced.
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("Couldn't save this file. Check storage access and try again.",
                viewModel.getMessageEvent().getValue());
        assertEquals("const a = 2;", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void saveCallbackFailsForUntitledTabWithoutWriting() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(id, "scratch");

        boolean[] saved = {false};
        boolean[] failed = {false};
        viewModel.saveTabWithOutcome(id, new EditorTabsViewModel.SaveCallback() {
            @Override
            public void onSaved() {
                saved[0] = true;
            }

            @Override
            public void onSaveFailed() {
                failed[0] = true;
            }
        });

        // Run must never act on an uncreated file: the outcome is failure, the
        // Save As flow is requested, and nothing was written.
        assertFalse(saved[0]);
        assertTrue(failed[0]);
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals(id, viewModel.getSaveAsRequestEvent().getValue());
        assertEquals(0, storage.directoryCount() - 1);
    }

    @Test
    public void legacyRunnableOverloadStillSwallowsFailure() {
        // The unsaved-close flow must keep its exact behavior with the new callback API.
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        boolean[] closed = {false};
        viewModel.saveTab(id, () -> closed[0] = true);
        awaitIdle();

        assertFalse(closed[0]);
        assertNotNull(viewModel.getMessageEvent().getValue());
    }

    // --- Explicit Save confirmation (success toast) ---

    /** Counts Save outcomes so one confirmed write can only produce one confirmation. */
    private static final class SaveCallbackRecorder implements EditorTabsViewModel.SaveCallback {
        int saved;
        int failed;

        @Override
        public void onSaved() {
            saved++;
        }

        @Override
        public void onSaveFailed() {
            failed++;
        }
    }

    @Test
    public void saveSelectedConfirmsSuccessExactlyOnceAfterWrite() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");

        SaveCallbackRecorder recorder = new SaveCallbackRecorder();
        viewModel.saveSelected(recorder);
        awaitIdle();

        assertEquals(1, recorder.saved);
        assertEquals(0, recorder.failed);
        assertEquals("const a = 2;", storage.fileContent(ROOT, FILE));
        assertFalse(viewModel.hasUnsavedChanges(id));
        // Success is reported only through the callback: no error message event is
        // queued, so repeated observers cannot turn one save into multiple toasts.
        assertNull(viewModel.getMessageEvent().getValue());
    }

    @Test
    public void saveSelectedReportsFailureWithoutSuccessOnWriteError() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(id, "const a = 2;");
        storage.failWrites = true;

        SaveCallbackRecorder recorder = new SaveCallbackRecorder();
        viewModel.saveSelected(recorder);
        awaitIdle();

        assertEquals(0, recorder.saved);
        assertEquals(1, recorder.failed);
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("Couldn't save this file. Check storage access and try again.",
                viewModel.getMessageEvent().getValue());
    }

    @Test
    public void saveSelectedRoutesUntitledTabToSaveAsWithoutSuccess() {
        String id = newDirtyUntitled("hello");

        SaveCallbackRecorder recorder = new SaveCallbackRecorder();
        viewModel.saveSelected(recorder);

        // Save As owns the confirmation for a tab that does not have a file yet.
        assertEquals(0, recorder.saved);
        assertEquals(1, recorder.failed);
        assertEquals(id, viewModel.getSaveAsRequestEvent().getValue());
        assertEquals(0, storage.directoryCount() - 1);
    }

    @Test
    public void cancellingSaveAsNeverConfirmsSuccess() {
        String id = newDirtyUntitled("hello");

        SaveCallbackRecorder recorder = new SaveCallbackRecorder();
        viewModel.saveSelected(recorder);
        // Cancelling the dialog means saveDocumentAs is never invoked.
        viewModel.clearSaveAsRequestEvent();

        assertEquals(0, recorder.saved);
        assertEquals(0, storage.directoryCount() - 1);
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
    }

    // --- Save As (binding an untitled tab to a real document) ---

    /** Records every Save As callback outcome for assertions. */
    private static final class SaveAsRecorder implements EditorTabsViewModel.SaveAsCallback {
        boolean saved;
        int savedCount;
        boolean failed;
        int nameError;

        @Override
        public void onSaved() {
            saved = true;
            savedCount++;
        }

        @Override
        public void onNameError(int messageRes) {
            nameError = messageRes;
        }

        @Override
        public void onFailed() {
            failed = true;
        }
    }

    /** Creates one untitled dirty tab with {@code content} and returns its id. */
    private String newDirtyUntitled(String content) {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        viewModel.updateContent(id, content);
        return id;
    }

    @Test
    public void saveAsCreatesFileAndBindsTabToDocument() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("line1\nline2");

        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", recorder);

        assertTrue(recorder.saved);
        assertEquals(1, recorder.savedCount);
        assertEquals("line1\nline2", storage.fileContent(ROOT, "notes.js"));
        assertFalse(viewModel.hasUnsavedChanges(id));
        EditorDocument bound = viewModel.getSelectedDocument().getValue();
        assertEquals("notes.js", bound.getFileName());
        assertEquals(ROOT, bound.getParentTreeUri());
        assertEquals("ws-1", bound.getWorkspaceId());
        // The tab now carries the file name, not the scratch title.
        assertEquals("notes.js", tabs().get(0).getDisplayName());
    }

    @Test
    public void savingAfterSaveAsUpdatesSameFileWithoutDuplicates() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("v1");
        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", recorder);
        assertTrue(recorder.saved);

        viewModel.updateContent(id, "v2");
        viewModel.saveTab(id, null);
        awaitIdle();

        assertEquals("v2", storage.fileContent(ROOT, "notes.js"));
        int occurrences = 0;
        for (WorkspaceStorage.Child child : storage.listChildren(ROOT)) {
            if (child.getName().equals("notes.js")) {
                occurrences++;
            }
        }
        assertEquals(1, occurrences);
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void saveAsRejectsDuplicateNameAndKeepsBuffer() {
        // The destination already contains FILE ("app.js") from setUp.
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("hello");

        viewModel.saveDocumentAs(id, "ws-1", ROOT, FILE, recorder);

        assertEquals(FileNameValidator.messageFor(FileNameValidator.Result.EXISTS),
                recorder.nameError);
        assertFalse(recorder.saved);
        assertFalse(recorder.failed);
        // The existing file is untouched; the buffer and dirty state survive.
        assertEquals(CONTENT, storage.fileContent(ROOT, FILE));
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
        // The tab is still untitled — no premature binding.
        assertEquals("untitled-1", viewModel.findTabNameFor(id));
    }

    @Test
    public void saveAsRejectsInvalidName() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("hello");

        viewModel.saveDocumentAs(id, "ws-1", ROOT, "bad/name.js", recorder);

        assertEquals(FileNameValidator.messageFor(FileNameValidator.Result.INVALID_CHARS),
                recorder.nameError);
        assertFalse(recorder.saved);
        assertNull(storage.fileContent(ROOT, "bad/name.js"));
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void saveAsRejectsProtectedManifestName() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("hello");

        viewModel.saveDocumentAs(id, "ws-1", ROOT, WorkspaceManifest.FILE_NAME, recorder);

        assertEquals(FileNameValidator.messageFor(FileNameValidator.Result.PROTECTED),
                recorder.nameError);
        assertFalse(recorder.saved);
        assertNull(storage.fileContent(ROOT, WorkspaceManifest.FILE_NAME));
        assertTrue(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void saveAsFailureKeepsBufferAndDirtyState() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("hello");
        storage.failWrites = true;

        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", recorder);

        assertTrue(recorder.failed);
        assertFalse(recorder.saved);
        assertNull(storage.fileContent(ROOT, "notes.js"));
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());
        assertEquals("untitled-1", viewModel.findTabNameFor(id));
    }

    @Test
    public void retryAfterFailedSaveAsSucceeds() {
        SaveAsRecorder recorder = new SaveAsRecorder();
        String id = newDirtyUntitled("hello");
        storage.failWrites = true;
        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", recorder);
        assertTrue(recorder.failed);

        storage.failWrites = false;
        SaveAsRecorder retry = new SaveAsRecorder();
        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", retry);

        assertTrue(retry.saved);
        assertEquals("hello", storage.fileContent(ROOT, "notes.js"));
        assertFalse(viewModel.hasUnsavedChanges(id));
    }

    @Test
    public void cancellingSaveAsKeepsTabAndBuffer() {
        String id = newDirtyUntitled("hello");

        viewModel.saveSelected();
        // Cancelling the dialog means no saveDocumentAs call ever happens.
        assertEquals(id, viewModel.getSaveAsRequestEvent().getValue());
        assertEquals(0, storage.directoryCount() - 1);
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertEquals(1, tabs().size());
        assertEquals("hello", viewModel.getSelectedDocument().getValue().getContent());

        viewModel.clearSaveAsRequestEvent();
        assertNull(viewModel.getSaveAsRequestEvent().getValue());
    }

    @Test
    public void savingEmptyUntitledTabRequestsSaveAsInsteadOfFailing() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        assertNull(viewModel.getSelectedDocument().getValue());

        viewModel.saveSelected();

        // Save on a fresh "+" tab must create its file through Save As; there is no
        // buffer to write and no error message.
        assertEquals(id, viewModel.getSaveAsRequestEvent().getValue());
        assertNull(viewModel.getMessageEvent().getValue());
        assertFalse(viewModel.hasAnyUnsavedChanges());
    }

    @Test
    public void saveAsIntoSelectedNestedFolderCreatesFileAndReopensIt() {
        storage.documentStyleChildUris = true;
        String src = storage.getOrCreateDirectory(ROOT, "src");
        String lib = storage.getOrCreateDirectory(src, "lib");
        String id = newDirtyUntitled("nested content");
        SaveAsRecorder recorder = new SaveAsRecorder();

        viewModel.saveDocumentAs(id, "ws-1", lib, "index.js", recorder);

        assertTrue(recorder.saved);
        assertEquals("nested content", storage.fileContent(lib, "index.js"));
        // The selected nested folder is the destination, never the workspace root.
        assertNull(storage.fileContent(ROOT, "index.js"));
        EditorDocument bound = viewModel.getSelectedDocument().getValue();
        assertEquals(lib, bound.getParentTreeUri());
        assertEquals("index.js", bound.getFileName());

        EditorTabsViewModel.FileChange change = viewModel.getFileChangeEvent().getValue();
        assertNotNull(change);
        assertEquals("ws-1", change.getWorkspaceId());
        assertEquals(lib, change.getParentTreeUri());
        assertEquals("index.js", change.getFileName());

        // Reopening through the folder's real URI reads the file that was just created.
        EditorTabsViewModel reopened =
                new EditorTabsViewModel(storage, newDirectExecutor(), new InlineMainThread());
        String reopenedTab = reopened.openFile("ws-1", lib, "index.js");
        assertNotNull(reopenedTab);
        EditorDocument reopenedDocument = reopened.getSelectedDocument().getValue();
        assertNotNull(reopenedDocument);
        assertEquals("nested content", reopenedDocument.getContent());
        assertEquals("index.js", reopenedDocument.getFileName());
        assertFalse(reopened.hasUnsavedChanges(reopenedTab));
    }

    @Test
    public void saveAsRejectsDuplicateInNestedFolder() {
        storage.documentStyleChildUris = true;
        String src = storage.getOrCreateDirectory(ROOT, "src");
        storage.writeFileAtomic(src, "index.js", "existing");
        String id = newDirtyUntitled("new content");
        SaveAsRecorder recorder = new SaveAsRecorder();

        viewModel.saveDocumentAs(id, "ws-1", src, "index.js", recorder);

        assertEquals(FileNameValidator.messageFor(FileNameValidator.Result.EXISTS),
                recorder.nameError);
        assertFalse(recorder.saved);
        assertFalse(recorder.failed);
        assertEquals("existing", storage.fileContent(src, "index.js"));
        assertEquals("untitled-1", viewModel.findTabNameFor(id));
        assertTrue(viewModel.hasUnsavedChanges(id));
        assertNull(viewModel.getFileChangeEvent().getValue());
    }

    @Test
    public void savingExistingNestedFilePublishesRefreshEvent() {
        storage.documentStyleChildUris = true;
        String src = storage.getOrCreateDirectory(ROOT, "src");
        storage.writeFileAtomic(src, "page.html", "v1");
        String id = viewModel.openFile("ws-1", src, "page.html");
        awaitIdle();
        viewModel.clearFileChangeEvent();

        viewModel.updateContent(id, "v2");
        viewModel.saveTab(id, null);
        awaitIdle();

        assertEquals("v2", storage.fileContent(src, "page.html"));
        EditorTabsViewModel.FileChange change = viewModel.getFileChangeEvent().getValue();
        assertNotNull(change);
        assertEquals("ws-1", change.getWorkspaceId());
        assertEquals(src, change.getParentTreeUri());
        assertEquals("page.html", change.getFileName());
    }

    @Test
    public void saveAllWritesFileTabsAndRoutesUntitledTabToSaveAs() {
        String fileTab = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        viewModel.updateContent(fileTab, "A");
        String untitled = newDirtyUntitled("scratch");

        viewModel.saveAll();
        awaitIdle();

        // The file-backed tab was written; the untitled tab is selected and its
        // Save As flow requested instead of being silently skipped.
        assertEquals("A", storage.fileContent(ROOT, FILE));
        assertEquals(untitled, viewModel.getSelectedTabId().getValue());
        assertEquals(untitled, viewModel.getSaveAsRequestEvent().getValue());
        assertTrue(viewModel.hasUnsavedChanges(untitled));
        assertEquals("scratch", viewModel.getSelectedDocument().getValue().getContent());
    }

    @Test
    public void findTabNameForReturnsRawNameWithoutDirtyMarker() {
        String id = newDirtyUntitled("x");

        assertEquals("untitled-1", viewModel.findTabNameFor(id));
        assertNull(viewModel.findTabNameFor("nope"));
    }

    // --- Undo/redo history ownership (Step 6) ---

    @Test
    public void eachTabOwnsAnIndependentEditHistory() {
        viewModel.addUntitledTab("untitled-");
        String first = viewModel.getSelectedTabId().getValue();
        EditHistory firstHistory = viewModel.getEditHistory(first);
        assertNotNull(firstHistory);
        firstHistory.record(0, "", "a", 0, 0, 1, 1, 1_000L);

        viewModel.addUntitledTab("untitled-");
        String second = viewModel.getSelectedTabId().getValue();
        EditHistory secondHistory = viewModel.getEditHistory(second);
        assertNotNull(secondHistory);
        assertNotSame(firstHistory, secondHistory);
        assertFalse(secondHistory.canUndo());

        secondHistory.record(0, "", "b", 0, 0, 1, 1, 1_000L);
        assertTrue(firstHistory.canUndo());
        assertTrue(secondHistory.canUndo());

        firstHistory.undo();
        assertFalse(firstHistory.canUndo());
        assertTrue("undoing one tab must not consume another tab's step",
                secondHistory.canUndo());
    }

    @Test
    public void closedTabHistoryIsDiscardedAndReopenStartsFresh() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        EditHistory history = viewModel.getEditHistory(id);
        assertNotNull(history);
        history.record(0, "", "x", 0, 0, 1, 1, 1_000L);
        assertTrue(history.canUndo());

        viewModel.closeTab(id);
        assertNull(viewModel.getEditHistory(id));

        String reopened = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        EditHistory fresh = viewModel.getEditHistory(reopened);
        assertNotNull(fresh);
        assertNotSame(history, fresh);
        assertFalse(fresh.canUndo());
        assertFalse(fresh.canRedo());
    }

    @Test
    public void saveAsKeepsTheTabsUndoHistory() {
        viewModel.addUntitledTab("untitled-");
        String id = viewModel.getSelectedTabId().getValue();
        EditHistory history = viewModel.getEditHistory(id);
        assertNotNull(history);
        history.record(0, "", "hello", 0, 0, 5, 5, 1_000L);
        viewModel.updateContent(id, "hello");

        SaveAsRecorder recorder = new SaveAsRecorder();
        viewModel.saveDocumentAs(id, "ws-1", ROOT, "notes.js", recorder);

        assertTrue(recorder.saved);
        assertSame("Save As only rebinds storage; the tab keeps its steps",
                history, viewModel.getEditHistory(id));
        assertTrue(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    public void undoPastASaveMarksDirtyAndRedoToSavedTextClearsIt() {
        String id = viewModel.openFile("ws-1", ROOT, FILE);
        awaitIdle();
        EditHistory history = viewModel.getEditHistory(id);
        assertNotNull(history);
        // "const a = 1;" -> "const a = 12;" replaces the 1 at offset 10.
        history.record(10, "1", "12", 11, 11, 12, 12, 1_000L);
        viewModel.updateContent(id, "const a = 12;");
        viewModel.saveTab(id, null);
        awaitIdle();
        assertFalse(viewModel.hasUnsavedChanges(id));

        EditHistory.Entry undone = history.undo();
        assertNotNull(undone);
        viewModel.updateContent(id, "const a = 1;");
        assertTrue("undoing past a save leaves the document dirty",
                viewModel.hasUnsavedChanges(id));

        assertNotNull(history.redo());
        viewModel.updateContent(id, "const a = 12;");
        assertFalse("redoing back to the saved text is clean again",
                viewModel.hasUnsavedChanges(id));
        assertEquals("const a = 12;", storage.fileContent(ROOT, FILE));
    }

    @Test
    public void historyIsNullForUnknownTabs() {
        assertNull(viewModel.getEditHistory("nope"));
    }

    private java.util.List<EditorTab> tabs() {
        java.util.List<EditorTab> value = viewModel.getTabs().getValue();
        return value == null ? java.util.Collections.emptyList() : value;
    }

    /**
     * Runs queued storage work inline, which is what makes the executor "direct": each
     * task completes before the call that queued it returns, so assertions immediately
     * after an action see the finished state.
     */
    private void awaitIdle() {
        // Nothing to drain: a direct executor already ran every queued task inline.
    }

    /** An executor that runs each task on the calling thread instead of a worker. */
    private static ExecutorService newDirectExecutor() {
        return new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return java.util.Collections.emptyList();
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
            public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(Runnable command) {
                if (shutdown) {
                    throw new java.util.concurrent.RejectedExecutionException(
                            "executor is shut down");
                }
                command.run();
            }
        };
    }

    /**
     * An executor that only records tasks, so a test can complete overlapping requests in
     * a chosen order — the shape of rapid taps while the real single-thread executor is
     * still busy with an earlier read.
     */
    private static ExecutorService newQueuedExecutor(List<Runnable> queue) {
        return new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return java.util.Collections.emptyList();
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
            public boolean awaitTermination(long timeout,
                                            java.util.concurrent.TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(Runnable command) {
                queue.add(command);
            }
        };
    }
}
