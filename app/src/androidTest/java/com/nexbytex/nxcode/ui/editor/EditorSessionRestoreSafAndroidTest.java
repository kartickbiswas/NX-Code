package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tab-session persistence across a simulated process restart on the real persisted SAF tree.
 * Each test gets a uniquely named workspace folder inside the granted tree, opens and
 * restores real tabs through {@link SafWorkspaceStorage}, and removes only its own artifacts;
 * the production grant, app data and existing workspace folders are never touched.
 */
@RunWith(AndroidJUnit4.class)
public class EditorSessionRestoreSafAndroidTest {

    private static final long TIMEOUT_MS = 20_000L;
    private static final long POLL_MS = 100L;

    private static final String SAVED = "class Session {}\n";
    private static final String EDITED = "class Session { int answer = 42; }\n";
    private static final String EXTERNAL = "class Session { int answer = 99; }\n";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final EditorTabsViewModel.MainThread MAIN_THREAD =
            new EditorTabsViewModel.MainThread() {
                @Override
                public void post(@NonNull Runnable work) {
                    MAIN.post(work);
                }

                @Override
                public void postDelayed(@NonNull Runnable work, long delayMs) {
                    MAIN.postDelayed(work, delayMs);
                }
            };

    private Context context;
    private SafWorkspaceStorage storage;
    private String treeUri;
    private String rootUri;
    private String workspaceId;
    private String stamp;
    private FileEditorDraftStore drafts;
    private FileEditorSessionStore sessions;
    private final List<EditorTabsViewModel> viewModels = new ArrayList<>();
    private final List<ExecutorService> executors = new ArrayList<>();
    private final Map<EditorTabsViewModel, ExecutorService> executorsByViewModel =
            new IdentityHashMap<>();

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        storage = new SafWorkspaceStorage(context);
        treeUri = findWritableTree(context, storage);
        assumeTrue("No writable persisted SAF tree on this device", treeUri != null);
        stamp = UUID.randomUUID().toString().substring(0, 8);
        workspaceId = "saf-session-" + stamp;
        rootUri = storage.createUniqueDirectory(treeUri, "nx-session-root-" + stamp);
        assumeTrue("could not create the SAF test folder", rootUri != null);
        drafts = new FileEditorDraftStore(context, workspaceId);
        sessions = new FileEditorSessionStore(context, workspaceId);
        drafts.clear();
        sessions.clear();
    }

    @After
    public void tearDown() {
        for (EditorTabsViewModel viewModel : viewModels) {
            runOnMain(viewModel::discardAllDrafts);
        }
        if (drafts != null) {
            drafts.clear();
        }
        if (sessions != null) {
            sessions.clear();
        }
        for (ExecutorService executor : executors) {
            executor.shutdownNow();
        }
        if (rootUri != null) {
            storage.deleteDirectory(rootUri);
        }
    }

    @Test
    public void fileAndUntitledTabsRestoreThroughRealSafWithoutDuplicates() {
        String fileName = "nx-session-a-" + stamp + ".java";
        assertTrue(storage.writeFileAtomic(rootUri, fileName, SAVED));

        EditorTabsViewModel first = newViewModel(rootUri);
        String fileTab = callOnMain(() -> first.openFile(workspaceId, rootUri, fileName));
        assertNotNull(fileTab);
        awaitTabCount(first, 1);
        awaitSelectedContent(first, SAVED);

        runOnMain(() -> first.updateContent(fileTab, EDITED));
        runOnMain(() -> first.addUntitledTab("untitled-"));
        String untitledTab = callOnMain(() -> first.getSelectedTabId().getValue());
        assertNotNull(untitledTab);
        runOnMain(() -> first.updateContent(untitledTab, "note"));
        runOnMain(first::flushDraftsNow);
        awaitDraftCount(2);
        runOnMain(first::flushSessionNow);
        awaitSessionTabCount(2);

        // A fresh ViewModel on the same stores is what a process restart produces.
        EditorTabsViewModel restored = newViewModel(rootUri);
        awaitTabCount(restored, 2);

        List<EditorTab> tabs = callOnMain(
                () -> new ArrayList<>(restored.getTabs().getValue()));
        assertEquals(fileTab, tabs.get(0).getId());
        assertEquals(untitledTab, tabs.get(1).getId());
        assertEquals(fileName, callOnMain(() -> restored.findTabNameFor(fileTab)));
        assertEquals("untitled-1", callOnMain(() -> restored.findTabNameFor(untitledTab)));
        assertEquals(untitledTab, restored.getSelectedTabId().getValue());

        EditorDocument note = restored.getSelectedDocument().getValue();
        assertNotNull(note);
        assertEquals("note", note.getContent());
        assertTrue("restored draft text stays unsaved", note.isDirty());

        runOnMain(() -> restored.selectTab(fileTab));
        EditorDocument fileDocument = restored.getSelectedDocument().getValue();
        assertNotNull(fileDocument);
        assertEquals(EDITED, fileDocument.getContent());
        assertEquals(SAVED, fileDocument.getSavedContent());
        assertTrue(fileDocument.isDirty());
        assertEquals(rootUri, fileDocument.getParentTreeUri());
        assertEquals(fileName, fileDocument.getFileName());
        assertEquals("restoring a session must never write the source",
                SAVED, storage.readFile(rootUri, fileName));

        runOnMain(restored::flushSessionNow);
        awaitExecutorIdle(restored);

        // A third launch proves the rewritten session still holds exactly the two tabs.
        EditorTabsViewModel again = newViewModel(rootUri);
        awaitTabCount(again, 2);
        assertEquals("session and drafts must not duplicate a restored tab",
                2, (int) callOnMain(() -> again.getTabs().getValue().size()));
    }

    @Test
    public void externalChangeIsShownInsteadOfBeingOverwritten() {
        String fileName = "nx-session-external-" + stamp + ".java";
        assertTrue(storage.writeFileAtomic(rootUri, fileName, SAVED));

        EditorTabsViewModel first = newViewModel(rootUri);
        String tabId = callOnMain(() -> first.openFile(workspaceId, rootUri, fileName));
        assertNotNull(tabId);
        awaitTabCount(first, 1);
        runOnMain(first::flushSessionNow);
        awaitSessionTabCount(1);

        // Someone else rewrites the file while NX Code is not running.
        assertTrue(storage.writeFileAtomic(rootUri, fileName, EXTERNAL));

        EditorTabsViewModel restored = newViewModel(rootUri);
        awaitTabCount(restored, 1);

        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals("the newer external content must be shown",
                EXTERNAL, document.getContent());
        assertEquals(EXTERNAL, document.getSavedContent());
        assertFalse("an externally changed file is not dirty", document.isDirty());
        assertEquals(EXTERNAL, storage.readFile(rootUri, fileName));
    }

    @Test
    public void deletedFileIsDroppedAndTheStoredSessionIsRewritten() {
        String firstFile = "nx-session-gone-" + stamp + ".java";
        String keptFile = "nx-session-kept-" + stamp + ".java";
        assertTrue(storage.writeFileAtomic(rootUri, firstFile, SAVED));
        assertTrue(storage.writeFileAtomic(rootUri, keptFile, SAVED));

        EditorTabsViewModel first = newViewModel(rootUri);
        assertNotNull(callOnMain(() -> first.openFile(workspaceId, rootUri, firstFile)));
        awaitTabCount(first, 1);
        assertNotNull(callOnMain(() -> first.openFile(workspaceId, rootUri, keptFile)));
        awaitTabCount(first, 2);
        runOnMain(first::flushSessionNow);
        awaitSessionTabCount(2);

        assertTrue(storage.deleteFile(rootUri, firstFile));

        EditorTabsViewModel restored = newViewModel(rootUri);
        awaitTabCount(restored, 1);
        assertEquals(keptFile,
                callOnMain(() -> restored.getTabs().getValue().get(0).getDisplayName()));
        awaitSessionTabCount(1);
        assertFalse("a deleted file must never be recreated from a session",
                storage.fileExists(rootUri, firstFile));
    }

    @Test
    public void revokedAccessKeepsTheStoredSessionForLater() {
        String fileName = "nx-session-revoked-" + stamp + ".java";
        String revokedTree = ungrantedTreeUri(treeUri, stamp);
        assertFalse("the simulated tree must not hold a grant",
                storage.hasPersistablePermission(revokedTree));
        assertEquals(TreeState.NO_PERMISSION, storage.checkTree(revokedTree));
        assertTrue(sessions.save(new EditorSession(workspaceId,
                Collections.singletonList(new EditorSession.Tab("tab-7", true,
                        revokedTree, fileName, fileName)), "tab-7")));

        EditorTabsViewModel offline = newViewModel(revokedTree);
        awaitLoadApplied(offline);

        assertTrue("an unreachable folder restores no tab yet",
                offline.getTabs().getValue().isEmpty());
        runOnMain(offline::flushSessionNow);
        awaitExecutorIdle(offline);

        EditorSession retained = sessions.load().getSession();
        assertNotNull("backgrounding offline must not erase the tab list", retained);
        assertEquals(1, retained.getTabs().size());
        assertEquals("tab-7", retained.getTabs().get(0).getTabId());
        assertFalse("nothing may be written into the unreachable folder",
                storage.fileExists(revokedTree, fileName));
        assertFalse(storage.fileExists(rootUri, fileName));
    }

    @Test
    public void missingWorkspaceKeepsTheSessionUntouched() {
        String fileName = "nx-session-deleted-" + stamp + ".java";
        assertTrue(storage.writeFileAtomic(rootUri, fileName, SAVED));

        EditorTabsViewModel first = newViewModel(rootUri);
        assertNotNull(callOnMain(() -> first.openFile(workspaceId, rootUri, fileName)));
        awaitTabCount(first, 1);
        runOnMain(first::flushSessionNow);
        awaitSessionTabCount(1);

        // The registry no longer knows the workspace, so no tab belongs to it.
        EditorTabsViewModel deleted = newViewModel(null);
        awaitLoadApplied(deleted);
        assertTrue(deleted.getTabs().getValue().isEmpty());

        runOnMain(deleted::flushSessionNow);
        awaitExecutorIdle(deleted);

        EditorSession untouched = sessions.load().getSession();
        assertNotNull("a deleted workspace must not erase its stored session", untouched);
        assertEquals(1, untouched.getTabs().size());
        assertEquals(fileName, untouched.getTabs().get(0).getFileName());
        assertEquals("a clean session restore must never write the file",
                SAVED, storage.readFile(rootUri, fileName));
    }

    @Test
    public void malformedSessionIsQuarantinedAndDraftsStillRestore() throws IOException {
        String fileName = "nx-session-malformed-" + stamp + ".java";
        assertTrue(storage.writeFileAtomic(rootUri, fileName, SAVED));

        File sessionFile = sessions.getSessionFile();
        File parent = sessionFile.getParentFile();
        assertNotNull(parent);
        assertTrue(parent.isDirectory() || parent.mkdirs());
        try (FileOutputStream out = new FileOutputStream(sessionFile)) {
            out.write("garbage session\n".getBytes(StandardCharsets.UTF_8));
        }
        EditorDraftStore.SaveResult seeded = drafts.save(Collections.singletonList(
                new EditorDraft("file:" + rootUri + "\n" + fileName, true, rootUri,
                        fileName, fileName, EDITED, SAVED, 0, 0,
                        System.currentTimeMillis())));
        assertEquals(1, seeded.getSaved());

        EditorTabsViewModel restored = newViewModel(rootUri);
        awaitTabCount(restored, 1);
        EditorDocument document = restored.getSelectedDocument().getValue();
        assertNotNull(document);
        assertEquals(EDITED, document.getContent());
        assertTrue(document.isDirty());
        assertEquals("draft recovery must not touch the source",
                SAVED, storage.readFile(rootUri, fileName));

        awaitSessionTabCount(1);
        assertFalse(sessions.load().isCorrupted());
        assertNotNull("a salvaged session replaces the quarantined file",
                sessions.load().getSession());
        assertEquals(1, sessions.load().getSession().getTabs().size());
        File quarantined = findQuarantinedSession(parent, sessionFile.getName());
        assertNotNull("the damaged snapshot must be kept aside", quarantined);
        assertTrue(quarantined.delete());
    }

    // --------------------------------------------------------------- ViewModel plumbing

    @NonNull
    private EditorTabsViewModel newViewModel(@Nullable String root) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executors.add(executor);
        EditorTabsViewModel.WorkspaceRootLookup lookup = root == null
                ? id -> null : id -> root;
        EditorTabsViewModel viewModel = new EditorTabsViewModel(storage, executor,
                MAIN_THREAD, drafts, sessions, lookup, workspaceId, " (recovered)");
        viewModels.add(viewModel);
        executorsByViewModel.put(viewModel, executor);
        return viewModel;
    }

    /**
     * The constructor's load runs on the ViewModel executor and posts its apply step to the
     * main thread, so an executor barrier followed by a main-thread barrier proves the load
     * has been fully applied, including when it restored no tabs.
     */
    private void awaitLoadApplied(@NonNull EditorTabsViewModel viewModel) {
        awaitExecutorIdle(viewModel);
        runOnMain(() -> {
        });
    }

    private void awaitExecutorIdle(@NonNull EditorTabsViewModel viewModel) {
        ExecutorService executor = executorsByViewModel.get(viewModel);
        assertNotNull(executor);
        CountDownLatch barrier = new CountDownLatch(1);
        executor.execute(barrier::countDown);
        try {
            assertTrue("the editor executor never drained",
                    barrier.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting for the editor executor");
        }
    }

    private interface MainCall<T> {
        T run();
    }

    @Nullable
    private static <T> T callOnMain(@NonNull MainCall<T> call) {
        AtomicReference<T> value = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> value.set(call.run()));
        return value.get();
    }

    private static void runOnMain(@NonNull Runnable work) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(work);
    }

    // ------------------------------------------------------------------ real SAF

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
     * A provider-shaped tree URI that was never granted: the runtime condition of revoked
     * access. The production grant is left untouched because releasing it cannot be undone
     * without the system folder picker.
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

    @Nullable
    private static File findQuarantinedSession(@NonNull File directory,
                                               @NonNull String sessionName) {
        String prefix = sessionName + ".corrupt-";
        File[] files = directory.listFiles((dir, name) -> name.startsWith(prefix));
        return files == null || files.length == 0 ? null : files[0];
    }

    // ------------------------------------------------------------------ polling

    private static void awaitTabCount(@NonNull EditorTabsViewModel viewModel, int expected) {
        List<EditorTab> tabs = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            tabs = callOnMain(() -> viewModel.getTabs().getValue());
            if (tabs != null && tabs.size() == expected) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertNotNull(tabs);
        assertEquals(expected, tabs.size());
    }

    private static void awaitSelectedContent(@NonNull EditorTabsViewModel viewModel,
                                             @NonNull String expected) {
        EditorDocument document = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            document = callOnMain(() -> viewModel.getSelectedDocument().getValue());
            if (document != null && expected.equals(document.getContent())) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertNotNull("no document reached the editor", document);
        assertEquals(expected, document.getContent());
    }

    private void awaitSessionTabCount(int expected) {
        EditorSession current = null;
        int actual = -1;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            current = sessions.load().getSession();
            actual = current == null ? -1 : current.getTabs().size();
            if (actual == expected) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertNotNull("no session reached storage", current);
        assertEquals(expected, actual);
    }

    private void awaitDraftCount(int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        int actual = -1;
        while (SystemClock.elapsedRealtime() < deadline) {
            actual = drafts.load().getDrafts().size();
            if (actual == expected) {
                return;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertEquals(expected, actual);
    }
}
