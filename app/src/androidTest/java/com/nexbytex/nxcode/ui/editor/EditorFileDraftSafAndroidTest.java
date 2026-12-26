package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * File-backed draft recovery against the real persisted SAF tree granted during storage
 * setup; no storage behaviour is mocked. Every {@link EditorTabsViewModel} call touches
 * LiveData, so each one is marshalled to the main thread exactly like the editor fragments
 * invoke it, and the instrumentation thread only drives the polling helpers.
 *
 * <p>The tests never release the production grant, clear app data, or touch existing
 * workspace folders: each one creates a uniquely named file or folder inside the granted
 * tree and removes only that artifact.
 */
@RunWith(AndroidJUnit4.class)
public class EditorFileDraftSafAndroidTest {

    private static final long TIMEOUT_MS = 20_000L;
    private static final long POLL_MS = 100L;

    private static final String SAVED = "const answer = 1;\n";
    private static final String EDITED = "const answer = 42;\n";
    private static final String EXTERNAL = "const answer = 99; // changed outside NX Code\n";

    private Context context;
    private SafWorkspaceStorage storage;
    private FileEditorDraftStore drafts;
    private String treeUri;
    private String workspaceId;
    private String stamp;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        storage = new SafWorkspaceStorage(context);
        treeUri = findWritableTree(context, storage);
        assumeTrue("No writable persisted SAF tree on this device", treeUri != null);
        stamp = UUID.randomUUID().toString().substring(0, 8);
        workspaceId = "saf-draft-" + stamp;
        drafts = new FileEditorDraftStore(context, workspaceId);
        drafts.clear();
    }

    @After
    public void clearLocalDrafts() {
        if (drafts != null) {
            drafts.clear();
        }
    }

    @Test
    public void fileBackedDraftRestoresAndSavesThroughRealSaf() {
        String fileName = "nx-draft-recovery-" + stamp + ".txt";
        String tree = treeUri;
        assertTrue("could not create the SAF test file",
                storage.writeFileAtomic(tree, fileName, SAVED));

        EditorTabsViewModel first = EditorTabsViewModel.createFor(context, workspaceId);
        EditorTabsViewModel restored = null;
        try {
            String tabId = callOnMain(() -> first.openFile(workspaceId, tree, fileName));
            assertNotNull(tabId);
            awaitSelectedDocument(first, SAVED);

            runOnMain(() -> first.updateContent(tabId, EDITED));
            runOnMain(first::flushDraftsNow);
            awaitDraftContent(drafts, EDITED);
            assertEquals("editing must not write the source file",
                    SAVED, storage.readFile(tree, fileName));

            // A second ViewModel with the same workspace id performs the recovery a fresh
            // process does: it reads the draft, rechecks the file, and reopens it.
            EditorTabsViewModel recovered = EditorTabsViewModel.createFor(context, workspaceId);
            restored = recovered;
            EditorDocument document = awaitSelectedDocument(recovered, EDITED);
            assertTrue("a recovered buffer is still unsaved", document.isDirty());
            assertEquals("a safe draft must stay bound to its source",
                    tree, document.getParentTreeUri());
            assertEquals(fileName, document.getFileName());
            assertEquals("recovery must not touch the source",
                    SAVED, storage.readFile(tree, fileName));

            String restoredId = callOnMain(() -> recovered.getTabs().getValue().get(0).getId());
            runOnMain(() -> recovered.saveTab(restoredId, null));

            awaitFileContent(tree, fileName, EDITED);
            awaitNoDrafts(drafts);
            assertFalse("a confirmed save must clear the dirty state",
                    callOnMain(() -> recovered.hasUnsavedChanges(restoredId)));
            assertEquals(EDITED, storage.readFile(tree, fileName));
        } finally {
            discard(first);
            discard(restored);
            storage.deleteFile(tree, fileName);
        }
    }

    @Test
    public void externalChangeBeforeRestoreKeepsEditsInARecoveredCopy() {
        String fileName = "nx-draft-conflict-" + stamp + ".txt";
        String copyName = "nx-draft-conflict-copy-" + stamp + ".txt";
        String tree = treeUri;
        String recoveredSuffix = context.getString(R.string.editor_draft_recovered_suffix);
        assertTrue(storage.writeFileAtomic(tree, fileName, SAVED));

        EditorTabsViewModel first = EditorTabsViewModel.createFor(context, workspaceId);
        EditorTabsViewModel restored = null;
        try {
            String tabId = callOnMain(() -> first.openFile(workspaceId, tree, fileName));
            assertNotNull(tabId);
            awaitSelectedDocument(first, SAVED);
            runOnMain(() -> first.updateContent(tabId, EDITED));
            runOnMain(first::flushDraftsNow);
            awaitDraftContent(drafts, EDITED);

            // Someone else changes the file while the app is away; the draft baseline no
            // longer describes what is on disk.
            assertTrue(storage.writeFileAtomic(tree, fileName, EXTERNAL));
            assertEquals(EXTERNAL, storage.readFile(tree, fileName));

            EditorTabsViewModel recovered = EditorTabsViewModel.createFor(context, workspaceId);
            restored = recovered;
            EditorDocument document = awaitSelectedDocument(recovered, EDITED);
            assertTrue("recovered edits must stay unsaved", document.isDirty());
            assertTrue("a conflicted draft must not keep a file handle",
                    document.getParentTreeUri().isEmpty());
            assertEquals(fileName, document.getFileName());
            assertEquals("the conflicting source must never be overwritten",
                    EXTERNAL, storage.readFile(tree, fileName));
            EditorTab tab = callOnMain(() -> recovered.getTabs().getValue().get(0));
            assertTrue("the recovered tab must be marked as a copy",
                    tab.getDisplayName().contains(recoveredSuffix));
            awaitMessage(recovered,
                    EditorMessages.textFor(R.string.editor_drafts_recovered_conflicts));

            // The kept text must still be saveable under a new name through real SAF.
            saveAsAndAwait(recovered, tab.getId(), tree, copyName);
            awaitFileContent(tree, copyName, EDITED);
            awaitNoDrafts(drafts);
            assertEquals("the original file must stay as the external writer left it",
                    EXTERNAL, storage.readFile(tree, fileName));
        } finally {
            discard(first);
            discard(restored);
            storage.deleteFile(tree, fileName);
            storage.deleteFile(tree, copyName);
        }
    }

    @Test
    public void revokedAccessKeepsTheDraftButNeverWrites() {
        String fileName = "nx-draft-revoked-" + stamp + ".txt";
        String revokedTree = ungrantedTreeUri(treeUri, stamp);
        assertFalse("the simulated tree must not hold a grant",
                storage.hasPersistablePermission(revokedTree));
        assertEquals("a tree without a persisted grant is revoked access",
                TreeState.NO_PERMISSION, storage.checkTree(revokedTree));
        assertNull(storage.readFile(revokedTree, fileName));
        assertFalse(storage.fileExists(revokedTree, fileName));

        EditorDraftStore.SaveResult seeded = drafts.save(Collections.singletonList(
                new EditorDraft("file:" + revokedTree + "\n" + fileName, true, revokedTree,
                        fileName, fileName, EDITED, SAVED, 0, 0,
                        System.currentTimeMillis())));
        assertEquals(1, seeded.getSaved());

        EditorTabsViewModel restored = EditorTabsViewModel.createFor(context, workspaceId);
        try {
            EditorDocument document = awaitSelectedDocument(restored, EDITED);
            assertTrue(document.isDirty());
            assertEquals("the draft must stay bound to its original file",
                    revokedTree, document.getParentTreeUri());
            assertEquals(fileName, document.getFileName());

            String tabId = callOnMain(() -> restored.getTabs().getValue().get(0).getId());
            runOnMain(() -> restored.saveTab(tabId, null));

            awaitMessage(restored, EditorMessages.textFor(R.string.toast_save_failed));
            assertTrue("a failed save must keep the tab dirty",
                    callOnMain(() -> restored.hasUnsavedChanges(tabId)));
            assertEquals("the draft must survive a revoked-access save",
                    EDITED, draftContent(drafts, revokedTree, fileName));
            assertFalse(storage.fileExists(revokedTree, fileName));
            assertFalse("nothing may be written into the granted tree instead",
                    storage.fileExists(treeUri, fileName));
            assertEquals(TreeState.NO_PERMISSION, storage.checkTree(revokedTree));
        } finally {
            discard(restored);
        }
    }

    @Test
    public void restoredDraftSavesOnceItsFolderIsReachableAgain() {
        String fileName = "recovered.txt";
        String folderName = "nx-draft-target-" + stamp;
        String tree = treeUri;
        String folder = storage.createUniqueDirectory(tree, folderName);
        assertNotNull("could not create the SAF test folder", folder);
        String target = folder;
        assertEquals(TreeState.OK, storage.checkTree(target));
        assertTrue(storage.writeFileAtomic(target, fileName, SAVED));

        EditorTabsViewModel first = EditorTabsViewModel.createFor(context, workspaceId);
        EditorTabsViewModel restored = null;
        try {
            String tabId = callOnMain(() -> first.openFile(workspaceId, target, fileName));
            assertNotNull(tabId);
            awaitSelectedDocument(first, SAVED);
            runOnMain(() -> first.updateContent(tabId, EDITED));
            runOnMain(first::flushDraftsNow);
            awaitDraftContent(drafts, EDITED);
            assertEquals(SAVED, storage.readFile(target, fileName));

            // The file and its folder disappear between sessions: recovery must keep the
            // draft without inventing a target.
            assertTrue(storage.deleteFile(target, fileName));
            assertTrue(storage.deleteDirectory(target));
            assertNotEquals("the draft target must be unavailable",
                    TreeState.OK, storage.checkTree(target));

            EditorTabsViewModel recovered = EditorTabsViewModel.createFor(context, workspaceId);
            restored = recovered;
            EditorDocument document = awaitSelectedDocument(recovered, EDITED);
            assertTrue(document.isDirty());
            assertEquals(target, document.getParentTreeUri());
            String restoredId = callOnMain(() -> recovered.getTabs().getValue().get(0).getId());

            runOnMain(() -> recovered.saveTab(restoredId, null));
            awaitMessage(recovered, EditorMessages.textFor(R.string.toast_save_failed));
            assertTrue("the draft must stay unsaved while the folder is gone",
                    callOnMain(() -> recovered.hasUnsavedChanges(restoredId)));
            assertEquals(EDITED, draftContent(drafts, target, fileName));

            String recreated = storage.createUniqueDirectory(tree, folderName);
            assertEquals("the provider must reuse the same document id for the folder",
                    target, recreated);

            // Access to the same target is back: the untouched draft now saves for real.
            runOnMain(() -> recovered.saveTab(restoredId, null));
            awaitFileContent(target, fileName, EDITED);
            awaitNoDrafts(drafts);
            assertFalse("a confirmed save must clear the dirty state",
                    callOnMain(() -> recovered.hasUnsavedChanges(restoredId)));
            assertEquals(EDITED, storage.readFile(target, fileName));
        } finally {
            discard(first);
            discard(restored);
            storage.deleteFile(target, fileName);
            storage.deleteDirectory(target);
        }
    }

    // ------------------------------------------------------------- main thread access

    private interface MainCall<T> {
        T run();
    }

    @Nullable
    private static <T> T callOnMain(@NonNull MainCall<T> call) {
        AtomicReference<T> value = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation()
                .runOnMainSync(() -> value.set(call.run()));
        return value.get();
    }

    private static void runOnMain(@NonNull Runnable work) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(work);
    }

    private static void discard(@Nullable EditorTabsViewModel viewModel) {
        if (viewModel != null) {
            runOnMain(viewModel::discardAllDrafts);
        }
    }

    // ------------------------------------------------------------------- real SAF

    @Nullable
    private static String findWritableTree(@NonNull Context context,
                                           @NonNull SafWorkspaceStorage storage) {
        String fallback = null;
        for (UriPermission permission
                : context.getContentResolver().getPersistedUriPermissions()) {
            if (!permission.isReadPermission() || !permission.isWritePermission()) {
                continue;
            }
            Uri uri = permission.getUri();
            if (storage.checkTree(uri.toString()) != TreeState.OK) {
                continue;
            }
            String last = uri.getLastPathSegment();
            if (last != null && last.contains("NX Code")) {
                return uri.toString();
            }
            if (fallback == null) {
                fallback = uri.toString();
            }
        }
        return fallback;
    }

    /**
     * A provider-shaped tree URI that was never granted: the exact runtime condition of a
     * revoked workspace. The production grant is left untouched because releasing it
     * cannot be undone without the system folder picker.
     */
    @NonNull
    private static String ungrantedTreeUri(@NonNull String grantedTree, @NonNull String stamp) {
        Uri tree = Uri.parse(grantedTree);
        return new Uri.Builder()
                .scheme(tree.getScheme() == null ? "content" : tree.getScheme())
                .authority(tree.getAuthority())
                .appendPath("tree")
                .appendPath("primary:Nx/NX Code Unshared " + stamp)
                .build()
                .toString();
    }

    // -------------------------------------------------------------------- polling

    @NonNull
    private static EditorDocument awaitSelectedDocument(@NonNull EditorTabsViewModel viewModel,
                                                        @NonNull String expectedContent) {
        EditorDocument document = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            document = callOnMain(() -> viewModel.getSelectedDocument().getValue());
            if (document != null && expectedContent.equals(document.getContent())) {
                return document;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertNotNull("no document reached the editor", document);
        assertEquals(expectedContent, document.getContent());
        return document;
    }

    private static void awaitMessage(@NonNull EditorTabsViewModel viewModel,
                                     @NonNull String expected) {
        String current = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            current = callOnMain(() -> viewModel.getMessageEvent().getValue());
            if (expected.equals(current)) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertEquals(expected, current);
    }

    private static void awaitDraftContent(@NonNull FileEditorDraftStore store,
                                          @NonNull String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            for (EditorDraft draft : store.load().getDrafts()) {
                if (expected.equals(draft.getContent())) {
                    return;
                }
            }
            SystemClock.sleep(POLL_MS);
        }
        fail("the draft snapshot never contained the expected buffer");
    }

    @Nullable
    private static String draftContent(@NonNull FileEditorDraftStore store,
                                       @NonNull String parentTreeUri, @NonNull String fileName) {
        for (EditorDraft draft : store.load().getDrafts()) {
            if (draft.matchesFile(parentTreeUri, fileName)) {
                return draft.getContent();
            }
        }
        return null;
    }

    private static void awaitNoDrafts(@NonNull FileEditorDraftStore store) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (store.load().getDrafts().isEmpty()) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertTrue("a confirmed save must clear the draft",
                store.load().getDrafts().isEmpty());
    }

    private void awaitFileContent(@NonNull String tree, @NonNull String fileName,
                                  @NonNull String expected) {
        String current = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            current = storage.readFile(tree, fileName);
            if (expected.equals(current)) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertEquals(expected, current);
    }

    private void saveAsAndAwait(@NonNull EditorTabsViewModel viewModel,
                                @NonNull String tabId, @NonNull String parentTreeUri,
                                @NonNull String fileName) {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("unset");
        runOnMain(() -> viewModel.saveDocumentAs(tabId, workspaceId, parentTreeUri, fileName,
                new EditorTabsViewModel.SaveAsCallback() {
                    @Override
                    public void onSaved() {
                        outcome.set("saved");
                        finished.countDown();
                    }

                    @Override
                    public void onNameError(int messageRes) {
                        outcome.set("name-error:" + messageRes);
                        finished.countDown();
                    }

                    @Override
                    public void onFailed() {
                        outcome.set("failed");
                        finished.countDown();
                    }
                }));
        try {
            assertTrue("Save As did not finish", finished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting for Save As");
        }
        assertEquals("saved", outcome.get());
    }
}
