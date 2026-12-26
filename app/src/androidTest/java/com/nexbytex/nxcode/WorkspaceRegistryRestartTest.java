package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.nexbytex.nxcode.data.RoomWorkspaceRepository;
import com.nexbytex.nxcode.data.db.WorkspaceDatabase;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Restart persistence for the workspace registry on a real file-backed Room database. Each
 * test uses its own uniquely named database, opens it, closes it, and reopens it the way a
 * fresh process does; nothing touches the production registry, app data, or workspace
 * folders.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceRegistryRestartTest {

    private static final long TIMEOUT_MS = 10_000L;

    private Context context;
    private String databaseName;
    private WorkspaceDatabase database;
    private RoomWorkspaceRepository repository;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        databaseName = "nxcode-workspaces-restart-" + UUID.randomUUID() + ".db";
        open();
    }

    @After
    public void tearDown() {
        if (database != null && database.isOpen()) {
            database.close();
        }
        context.deleteDatabase(databaseName);
    }

    @Test
    public void everyWorkspaceAndStatusSurvivesAProcessRestart() throws InterruptedException {
        repository.insert(record("ws-ready", 1, "content://nx.test/ready",
                WorkspaceStatus.READY));
        repository.insert(record("ws-missing", 2, "content://nx.test/missing",
                WorkspaceStatus.MISSING));
        repository.insert(record("ws-offline", 3, "content://nx.test/offline",
                WorkspaceStatus.OFFLINE));

        closeAndReopen();

        assertEquals("a restart must not drop or duplicate registry rows",
                3, repository.getAll().size());
        assertEquals(WorkspaceStatus.READY,
                repository.getById("ws-ready").getStatus());
        assertEquals(WorkspaceStatus.MISSING,
                repository.getById("ws-missing").getStatus());
        assertEquals(WorkspaceStatus.OFFLINE,
                repository.getById("ws-offline").getStatus());
        assertEquals("ws-missing",
                repository.getByRootUri("content://nx.test/missing").getId());
        assertNotNull("per-workspace configuration must survive",
                repository.getById("ws-offline").getConfiguration().get("language"));
        assertEquals(3, repository.getMaxNumber());
        assertTrue(repository.isNumberTaken(2));

        List<WorkspaceRecord> observed = awaitFirstEmission(repository.observeWorkspaces());
        assertEquals("Home must list every stored workspace after a restart",
                3, observed.size());
    }

    @Test
    public void multipleWorkspacesKeepIndependentRecordsAcrossReopen()
            throws InterruptedException {
        repository.insert(record("ws-a", 11, "content://nx.test/a", WorkspaceStatus.READY));
        repository.insert(record("ws-b", 12, "content://nx.test/b",
                WorkspaceStatus.RECOVERABLE));

        closeAndReopen();

        List<WorkspaceRecord> records = repository.getAll();
        assertEquals(2, records.size());
        assertNotNull(repository.getById("ws-a"));
        assertEquals("Workspace ws-b", repository.getById("ws-b").getName());
        assertEquals(WorkspaceStatus.RECOVERABLE,
                repository.getById("ws-b").getStatus());
        assertEquals(12, repository.getById("ws-b").getNumber());
        assertNotNull(repository.getByRootUri("content://nx.test/a"));
    }

    @Test
    public void removingOneWorkspaceLeavesTheOthersListedAfterReopen() {
        repository.insert(record("ws-keep", 21, "content://nx.test/keep",
                WorkspaceStatus.READY));
        repository.insert(record("ws-drop", 22, "content://nx.test/drop",
                WorkspaceStatus.MISSING));

        repository.delete("ws-drop");

        closeAndReopen();

        assertEquals(1, repository.getAll().size());
        assertNotNull(repository.getById("ws-keep"));
        assertNull("an unregistered workspace must not come back",
                repository.getById("ws-drop"));
    }

    @Test
    public void unregisteredSafFoldersAreNeverListedAsWorkspaces() {
        String tree = findWritableTree(context, new SafWorkspaceStorage(context));
        assumeTrue("No writable persisted SAF tree on this device", tree != null);
        SafWorkspaceStorage storage = new SafWorkspaceStorage(context);
        String stamp = UUID.randomUUID().toString().substring(0, 8);
        String strayFolder = storage.createUniqueDirectory(tree,
                "nx-registry-unregistered-" + stamp);
        assumeTrue("could not create the SAF test folder", strayFolder != null);
        try {
            repository.insert(record("ws-registered", 31, "content://nx.test/registered",
                    WorkspaceStatus.READY));

            closeAndReopen();

            assertEquals("the registry lists records, never scanned folders",
                    1, repository.getAll().size());
            assertNull("an ordinary SAF folder is not a workspace",
                    repository.getByRootUri(strayFolder));
            assertNotNull(repository.getById("ws-registered"));
        } finally {
            storage.deleteDirectory(strayFolder);
        }
    }

    // ------------------------------------------------------------------- helpers

    private void open() {
        database = Room.databaseBuilder(context, WorkspaceDatabase.class, databaseName)
                .build();
        repository = new RoomWorkspaceRepository(database);
    }

    private void closeAndReopen() {
        database.close();
        open();
    }

    @NonNull
    private static List<WorkspaceRecord> awaitFirstEmission(
            @NonNull LiveData<List<WorkspaceRecord>> live) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<List<WorkspaceRecord>> captured = new AtomicReference<>();
        Observer<List<WorkspaceRecord>> observer = records -> {
            captured.set(records);
            latch.countDown();
        };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(
                () -> live.observeForever(observer));
        try {
            assertTrue("the registry never emitted",
                    latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(
                    () -> live.removeObserver(observer));
        }
        return captured.get();
    }

    @NonNull
    private static WorkspaceRecord record(@NonNull String id, int number,
                                          @NonNull String rootUri,
                                          @NonNull WorkspaceStatus status) {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("language", "java");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("wrap", "on");
        return new WorkspaceRecord(number, id, "Workspace " + id, "description",
                "Android App", rootUri, 1000L, 2000L, 3000L, 4000L, configuration,
                settings, "nx.android", "1.0.0", status);
    }

    @Nullable
    private static String findWritableTree(@NonNull Context context,
                                           @NonNull SafWorkspaceStorage storage) {
        String fallback = null;
        for (android.content.UriPermission permission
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
}
