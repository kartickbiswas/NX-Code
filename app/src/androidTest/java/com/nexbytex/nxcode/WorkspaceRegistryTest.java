package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.RoomWorkspaceRepository;
import com.nexbytex.nxcode.data.db.WorkspaceDatabase;
import com.nexbytex.nxcode.data.db.WorkspaceEntity;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Connected tests for the Room-backed workspace registry: CRUD, number queries, and the
 * record/entity mapping on a real device database.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceRegistryTest {

    private WorkspaceDatabase database;
    private RoomWorkspaceRepository repository;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        database = WorkspaceDatabase.inMemory(context);
        repository = new RoomWorkspaceRepository(database);
    }

    @After
    public void tearDown() {
        database.close();
    }

    @Test
    public void insertPersistsAllFieldsForLookupByIdAndRootUri() {
        repository.insert(sampleRecord("ws-r1", 41, "content://nx.test/root-a",
                WorkspaceStatus.READY));

        WorkspaceRecord loaded = repository.getById("ws-r1");
        assertNotNull(loaded);
        assertEquals("Sample", loaded.getName());
        assertEquals(41, loaded.getNumber());
        assertEquals("desc", loaded.getDescription());
        assertEquals("Website", loaded.getType());
        assertEquals("content://nx.test/root-a", loaded.getRootUri());
        assertEquals(1000L, loaded.getCreatedAt());
        assertEquals(2000L, loaded.getModifiedAt());
        assertEquals(3000L, loaded.getLastOpenedAt());
        assertEquals(4000L, loaded.getLastVerifiedAt());
        assertEquals("nx.sample", loaded.getPluginId());
        assertEquals("1.0.0", loaded.getPluginVersion());
        assertEquals(WorkspaceStatus.READY, loaded.getStatus());
        assertEquals(sampleConfiguration(), loaded.getConfiguration());
        assertEquals(sampleSettings(), loaded.getSettings());

        assertNotNull(repository.getByRootUri("content://nx.test/root-a"));
        assertEquals(1, repository.getAll().size());
    }

    @Test
    public void updateReplacesExistingRowInPlace() {
        repository.insert(sampleRecord("ws-r1", 41, "content://nx.test/root-a",
                WorkspaceStatus.READY));

        repository.update(repository.getById("ws-r1").buildUpon()
                .name("Renamed")
                .status(WorkspaceStatus.MISSING)
                .build());

        assertEquals(1, repository.getAll().size());
        WorkspaceRecord reloaded = repository.getById("ws-r1");
        assertNotNull(reloaded);
        assertEquals("Renamed", reloaded.getName());
        assertEquals(WorkspaceStatus.MISSING, reloaded.getStatus());
        assertEquals(41, reloaded.getNumber());
    }

    @Test
    public void deleteRemovesOnlyTheTargetWorkspace() {
        repository.insert(sampleRecord("ws-r1", 41, "content://nx.test/root-a",
                WorkspaceStatus.READY));
        repository.insert(sampleRecord("ws-r2", 42, "content://nx.test/root-b",
                WorkspaceStatus.READY));

        repository.delete("ws-r1");

        assertNull(repository.getById("ws-r1"));
        assertNull(repository.getByRootUri("content://nx.test/root-a"));
        assertNotNull(repository.getById("ws-r2"));
        assertEquals(1, repository.getAll().size());
    }

    @Test
    public void numberQueriesReflectRegistryContents() {
        assertEquals(0, repository.getMaxNumber());
        assertFalse(repository.isNumberTaken(1));

        repository.insert(sampleRecord("ws-r1", 7, "content://nx.test/root-a",
                WorkspaceStatus.READY));
        assertEquals(7, repository.getMaxNumber());
        assertTrue(repository.isNumberTaken(7));
        assertFalse(repository.isNumberTaken(8));

        repository.insert(sampleRecord("ws-r2", 12, "content://nx.test/root-b",
                WorkspaceStatus.READY));
        assertEquals(12, repository.getMaxNumber());

        repository.delete("ws-r2");
        assertEquals(7, repository.getMaxNumber());
        assertFalse(repository.isNumberTaken(12));
    }

    @Test
    public void entityRoundTripPreservesEveryFieldIncludingMaps() {
        WorkspaceRecord record = sampleRecord("ws-r1", 41, "content://nx.test/root-a",
                WorkspaceStatus.RECOVERABLE);

        WorkspaceRecord roundTripped = WorkspaceEntity.fromRecord(record).toRecord();

        assertEquals(record, roundTripped);
    }

    @Test
    public void unknownStatusInStoredRowFallsBackToUnverified() {
        WorkspaceEntity entity = WorkspaceEntity.fromRecord(
                sampleRecord("ws-r1", 41, "content://nx.test/root-a", WorkspaceStatus.READY));
        entity.status = "NOT_A_REAL_STATUS";

        assertEquals(WorkspaceStatus.UNVERIFIED, entity.toRecord().getStatus());
    }

    private static WorkspaceRecord sampleRecord(String id, int number, String rootUri,
                                                WorkspaceStatus status) {
        return new WorkspaceRecord(number, id, "Sample", "desc", "Website", rootUri,
                1000L, 2000L, 3000L, 4000L, sampleConfiguration(), sampleSettings(),
                "nx.sample", "1.0.0", status);
    }

    private static Map<String, String> sampleConfiguration() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("key", "value");
        configuration.put("language", "java");
        return configuration;
    }

    private static Map<String, String> sampleSettings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("feature", "on");
        return settings;
    }
}
