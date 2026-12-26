package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.data.InMemoryWorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class WorkspaceManagerTest {

    private static final long NOW = 1_700_000_000_000L;
    private static final String STORAGE_TREE = FakeWorkspaceStorage.ROOT;

    private InMemoryWorkspaceRepository repository;
    private FakeWorkspaceStorage storage;
    private MutableTime time;
    private WorkspaceManager manager;

    @Before
    public void setUp() {
        repository = InMemoryWorkspaceRepository.empty();
        storage = new FakeWorkspaceStorage();
        storage.addDirectory(STORAGE_TREE);
        storage.grantPermission(STORAGE_TREE);
        time = new MutableTime(NOW);
        manager = newManager(() -> STORAGE_TREE);
    }

    // --------------------------------------------------------------------- create

    @Test
    public void createWorkspaceRegistersReadyWorkspaceWithManifest() {
        WorkspaceRecord record = create("My Site");

        assertEquals(WorkspaceStatus.READY, record.getStatus());
        assertEquals(1, record.getNumber());
        assertEquals("ws-1", record.getId());
        assertEquals(STORAGE_TREE + "/NX Code/My Site", record.getRootUri());
        assertEquals(record, repository.getById(record.getId()));

        String json = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        assertNotNull(json);
        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
        assertTrue(parsed.isOk());
        assertEquals(record.getId(), parsed.getManifest().getId());
        assertEquals("My Site", parsed.getManifest().getName());
    }

    @Test
    public void createWorkspaceAllocatesSequentialNumbers() {
        assertEquals(1, create("One").getNumber());
        assertEquals(2, create("Two").getNumber());
        assertEquals(3, create("Three").getNumber());
    }

    @Test
    public void createWorkspaceRejectsEmptyName() {
        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(
                new WorkspaceDraft("   ", "", WorkspaceRecord.TYPE_WEBSITE,
                        Collections.emptyMap()),
                result);

        assertEquals(WorkspaceError.INVALID_NAME, result.error);
        assertTrue(repository.getAll().isEmpty());
    }

    @Test
    public void createWorkspaceRequiresStorageLocation() {
        WorkspaceManager noStorage = newManager(() -> null);

        Result<WorkspaceRecord> result = new Result<>();
        noStorage.createWorkspace(draft("Anything"), result);

        assertEquals(WorkspaceError.NO_STORAGE, result.error);
        assertTrue(repository.getAll().isEmpty());
    }

    @Test
    public void createWorkspaceKeepsUniqueFoldersForDuplicateNames() {
        WorkspaceRecord first = create("Site");
        WorkspaceRecord second = create("Site");

        assertNotEquals(first.getRootUri(), second.getRootUri());
        assertTrue(second.getRootUri().endsWith("/Site 2"));
        assertEquals(2, repository.getAll().size());
    }

    @Test
    public void createWorkspaceCleansUpWhenManifestWriteFails() {
        storage.failWrites = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(draft("Doomed"), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertTrue(repository.getAll().isEmpty());
        // Storage tree + NX Code root remain; the failed workspace folder was cleaned up.
        assertEquals(2, storage.directoryCount());
    }

    // ---------------------------------------------------------------- scaffold

    @Test
    public void createWorkspaceScaffoldsWebsiteStarterFiles() {
        WorkspaceRecord record = create("My Site");

        String root = record.getRootUri();
        assertNotNull(storage.fileContent(root, "index.html"));
        assertTrue(storage.fileContent(root, "index.html").contains("<title>My Site</title>"));
        assertNotNull(storage.fileContent(root, "style.css"));
        assertNotNull(storage.fileContent(root, "script.js"));
        assertNotNull(storage.fileContent(root, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void createWorkspaceScaffoldsPythonMainFile() {
        WorkspaceRecord record = draftCreate("PyApp", WorkspaceRecord.TYPE_PYTHON,
                Collections.emptyMap());

        String root = record.getRootUri();
        assertNotNull(storage.fileContent(root, "main.py"));
        assertTrue(storage.fileContent(root, "main.py").contains("PyApp"));
        assertNull(storage.fileContent(root, "package.json"));
        assertNull(storage.fileContent(root, "index.html"));
    }

    @Test
    public void createWorkspaceScaffoldsNodeJavaScriptStarter() {
        WorkspaceRecord record = draftCreate("Api", WorkspaceRecord.TYPE_NODEJS,
                Collections.singletonMap(WorkspaceScaffold.KEY_TECHNOLOGY, "JavaScript"));

        String root = record.getRootUri();
        assertNotNull(storage.fileContent(root, "package.json"));
        assertTrue(storage.fileContent(root, "package.json").contains("\"main\": \"index.js\""));
        assertNotNull(storage.fileContent(root, "index.js"));
        assertNull(storage.fileContent(root, "tsconfig.json"));
        for (WorkspaceStorage.Child child : storage.listChildren(root)) {
            assertNotEquals("src", child.getName());
        }
    }

    @Test
    public void createWorkspaceScaffoldsNodeTypeScriptStarter() {
        WorkspaceRecord record = draftCreate("Api Ts", WorkspaceRecord.TYPE_NODEJS,
                Collections.singletonMap(WorkspaceScaffold.KEY_TECHNOLOGY, "TypeScript"));

        String root = record.getRootUri();
        assertNotNull(storage.fileContent(root, "package.json"));
        assertTrue(storage.fileContent(root, "package.json").contains("typescript"));
        assertNotNull(storage.fileContent(root, "tsconfig.json"));
        String src = storage.getOrCreateDirectory(root, "src");
        assertNotNull(src);
        assertNotNull(storage.fileContent(src, "index.ts"));
        assertNull(storage.fileContent(root, "index.js"));
    }

    @Test
    public void createWorkspaceBlankAndAndroidStartWithoutFiles() {
        WorkspaceRecord blank = draftCreate("Empty", WorkspaceRecord.TYPE_BLANK,
                Collections.emptyMap());
        assertEquals(1, storage.listChildren(blank.getRootUri()).size());
        assertNotNull(storage.fileContent(blank.getRootUri(), WorkspaceManifest.FILE_NAME));

        WorkspaceRecord android = draftCreate("App", WorkspaceRecord.TYPE_ANDROID,
                Collections.emptyMap());
        assertEquals(1, storage.listChildren(android.getRootUri()).size());
        assertNotNull(storage.fileContent(android.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void createWorkspaceCleansUpWhenScaffoldWriteFails() {
        storage.failWrites = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(new WorkspaceDraft("Doomed Site", "",
                WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap()), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertTrue(repository.getAll().isEmpty());
        assertEquals(2, storage.directoryCount());
    }

    // -------------------------------------------------------------- update

    // ----------------------------------------------------------------- reconcile

    @Test
    public void reconcileMarksWorkspaceMissingWhenFolderRemoved() {
        WorkspaceRecord record = create("Gone");
        storage.removeDirectory(record.getRootUri());

        manager.reconcile();

        WorkspaceRecord reloaded = repository.getById(record.getId());
        assertNotNull(reloaded);
        assertEquals(WorkspaceStatus.MISSING, reloaded.getStatus());
        assertEquals(1, repository.getAll().size());
    }

    @Test
    public void reconcileRestoresReadyAfterFolderComesBack() {
        WorkspaceRecord record = create("Back");
        storage.forceTreeState(record.getRootUri(), TreeState.MISSING);
        manager.reconcile();
        assertEquals(WorkspaceStatus.MISSING,
                repository.getById(record.getId()).getStatus());

        storage.clearForcedStates();
        manager.reconcile();

        assertEquals(WorkspaceStatus.READY,
                repository.getById(record.getId()).getStatus());
    }

    @Test
    public void reconcileMarksInvalidWhenManifestCorrupted() {
        WorkspaceRecord record = create("Broken");
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, "{not json"));

        manager.reconcile();

        WorkspaceRecord stored = repository.getById(record.getId());
        assertNotNull(stored);
        assertEquals(WorkspaceStatus.INVALID, stored.getStatus());
        assertEquals("{not json",
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
        assertEquals(record.getConfiguration(), stored.getConfiguration());
        assertNotNull(storage.fileContent(record.getRootUri(), "index.html"));
    }

    @Test
    public void reconcileMarksRecoverableWhenPermissionLost() {
        WorkspaceRecord record = create("Locked");
        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;

        manager.reconcile();

        WorkspaceRecord stored = repository.getById(record.getId());
        assertNotNull(stored);
        assertEquals(WorkspaceStatus.RECOVERABLE, stored.getStatus());
        assertEquals(record.getRootUri(), stored.getRootUri());
        assertNotNull(storage.fileContent(record.getRootUri(), "index.html"));
    }

    @Test
    public void reconcileMarksUnverifiedWhenMetadataIsUnreadable() {
        WorkspaceRecord record = create("Unreadable Metadata");
        String manifest = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        storage.failReads = true;

        manager.reconcile();

        assertEquals(WorkspaceStatus.UNVERIFIED,
                repository.getById(record.getId()).getStatus());
        storage.failReads = false;
        assertEquals(manifest,
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void reconcileMarksUnverifiedAndKeepsRecordWhenProviderFails() {
        WorkspaceRecord record = create("Temporary");
        String manifest = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        storage.forceTreeState(record.getRootUri(), TreeState.ERROR);

        manager.reconcile();

        WorkspaceRecord stored = repository.getById(record.getId());
        assertNotNull(stored);
        assertEquals(WorkspaceStatus.UNVERIFIED, stored.getStatus());
        assertEquals(record.getRootUri(), stored.getRootUri());
        assertEquals(manifest,
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void revalidateRestoresAccessAfterPermissionReturns() {
        WorkspaceRecord created = create("Access Restored");
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("entry", "site/index.html");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");
        Result<WorkspaceRecord> configured = new Result<>();
        manager.updateWorkspace(created.buildUpon()
                .description("Kept description")
                .type(WorkspaceRecord.TYPE_PYTHON)
                .configuration(configuration)
                .settings(settings)
                .build(), configured);
        assertNull(configured.error);
        WorkspaceRecord before = repository.getById(created.getId());

        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;
        manager.reconcile();
        assertEquals(WorkspaceStatus.RECOVERABLE,
                repository.getById(created.getId()).getStatus());

        storage.failPermissionTakes = false;
        Result<WorkspaceRecord> result = new Result<>();
        manager.revalidateWorkspace(created.getId(), result);

        assertNull(result.error);
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        WorkspaceRecord stored = repository.getById(created.getId());
        assertEquals(before.getId(), stored.getId());
        assertEquals(before.getNumber(), stored.getNumber());
        assertEquals(before.getDescription(), stored.getDescription());
        assertEquals(before.getType(), stored.getType());
        assertEquals(before.getConfiguration(), stored.getConfiguration());
        assertEquals(before.getSettings(), stored.getSettings());
        assertEquals(before.getPluginId(), stored.getPluginId());
        assertEquals(before.getCreatedAt(), stored.getCreatedAt());
        assertEquals(before.getLastOpenedAt(), stored.getLastOpenedAt());
        assertNotNull(storage.fileContent(before.getRootUri(), "index.html"));
    }

    @Test
    public void revalidateRestoresReadyStatusWithoutTouchingFiles() {
        WorkspaceRecord record = create("Recovering");
        String manifest = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        storage.forceTreeState(record.getRootUri(), TreeState.ERROR);
        manager.reconcile();
        assertEquals(WorkspaceStatus.UNVERIFIED,
                repository.getById(record.getId()).getStatus());

        storage.clearForcedStates();
        Result<WorkspaceRecord> result = new Result<>();
        manager.revalidateWorkspace(record.getId(), result);

        assertNull(result.error);
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        WorkspaceRecord stored = repository.getById(record.getId());
        assertEquals(WorkspaceStatus.READY, stored.getStatus());
        assertEquals(record.getId(), stored.getId());
        assertEquals(record.getNumber(), stored.getNumber());
        assertEquals(record.getCreatedAt(), stored.getCreatedAt());
        assertEquals(manifest,
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void revalidateKeepsRecordWhenProviderStillFails() {
        WorkspaceRecord record = create("Unavailable");
        storage.forceTreeState(record.getRootUri(), TreeState.ERROR);

        Result<WorkspaceRecord> result = new Result<>();
        manager.revalidateWorkspace(record.getId(), result);

        assertNull(result.error);
        assertEquals(WorkspaceStatus.UNVERIFIED, result.value.getStatus());
        WorkspaceRecord stored = repository.getById(record.getId());
        assertNotNull(stored);
        assertEquals(record.getRootUri(), stored.getRootUri());
        assertEquals(record.getConfiguration(), stored.getConfiguration());
    }

    @Test
    public void revalidateFailsForUnknownRecord() {
        Result<WorkspaceRecord> result = new Result<>();
        manager.revalidateWorkspace("ws-missing", result);

        assertEquals(WorkspaceError.NOT_FOUND, result.error);
    }

    @Test
    public void reconcileSkipsRecordsWithoutRootUri() {
        repository.insert(new WorkspaceRecord(1, "ws-registry-only", "Registry Only",
                null, WorkspaceRecord.TYPE_WEBSITE, NOW, NOW, NOW,
                WorkspaceStatus.READY));

        manager.reconcile();

        assertEquals(WorkspaceStatus.READY,
                repository.getById("ws-registry-only").getStatus());
    }

    // -------------------------------------------------------------- housekeeping

    @Test
    public void deleteWorkspaceRemovesFolderAndRecord() {
        WorkspaceRecord record = create("Temp");
        String root = record.getRootUri();

        Result<WorkspaceRecord> result = new Result<>();
        manager.deleteWorkspace(record.getId(), result);

        assertNull(result.error);
        assertEquals(record.getId(), result.value.getId());
        assertNull(repository.getById(record.getId()));
        assertTrue(repository.getAll().isEmpty());
        assertEquals(2, storage.directoryCount());
        assertNull(storage.fileContent(root, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void deleteWorkspaceKeepsRecordWhenFolderDeleteFails() {
        WorkspaceRecord record = create("Stuck");
        storage.failDeleteDirectory = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.deleteWorkspace(record.getId(), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertNotNull(repository.getById(record.getId()));
        assertEquals(1, repository.getAll().size());
    }

    @Test
    public void deleteWorkspaceSkipsFolderForMissingRecord() {
        WorkspaceRecord record = create("Gone");
        storage.removeDirectory(record.getRootUri());
        manager.reconcile();
        assertEquals(WorkspaceStatus.MISSING,
                repository.getById(record.getId()).getStatus());
        storage.failDeleteDirectory = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.deleteWorkspace(record.getId(), result);

        assertNull(result.error);
        assertNull(repository.getById(record.getId()));
    }

    @Test
    public void deleteWorkspaceFailsForUnknownRecord() {
        Result<WorkspaceRecord> result = new Result<>();
        manager.deleteWorkspace("ws-missing", result);

        assertEquals(WorkspaceError.NOT_FOUND, result.error);
    }

    @Test
    public void removeWorkspaceRecordKeepsFolderAndFiles() {
        WorkspaceRecord record = create("Keep Files");
        String root = record.getRootUri();

        Result<WorkspaceRecord> result = new Result<>();
        manager.removeWorkspaceRecord(record.getId(), result);

        assertNull(result.error);
        assertEquals(record.getId(), result.value.getId());
        assertNull(repository.getById(record.getId()));
        assertEquals(TreeState.OK, storage.checkTree(root));
        assertNotNull(storage.fileContent(root, "index.html"));
        assertNotNull(storage.fileContent(root, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void removeWorkspaceRecordKeepsFilesWhenAccessIsLost() {
        WorkspaceRecord record = create("Inaccessible");
        String root = record.getRootUri();
        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;
        manager.reconcile();
        assertEquals(WorkspaceStatus.RECOVERABLE,
                repository.getById(record.getId()).getStatus());

        Result<WorkspaceRecord> result = new Result<>();
        manager.removeWorkspaceRecord(record.getId(), result);

        assertNull(result.error);
        assertNull(repository.getById(record.getId()));
        storage.failPermissionTakes = false;
        storage.grantPermission(STORAGE_TREE);
        assertEquals(TreeState.OK, storage.checkTree(root));
        assertNotNull(storage.fileContent(root, "index.html"));
        assertNotNull(storage.fileContent(root, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void removeWorkspaceRecordFailsForUnknownRecord() {
        Result<WorkspaceRecord> result = new Result<>();
        manager.removeWorkspaceRecord("ws-missing", result);

        assertEquals(WorkspaceError.NOT_FOUND, result.error);
    }

    @Test
    public void repairMetadataBacksUpOriginalAndRestoresReady() {
        WorkspaceRecord record = create("Repairable");
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("framework", "Static HTML");
        configuration.put("plugin.unknown", "kept");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");
        Result<WorkspaceRecord> updated = new Result<>();
        manager.updateWorkspace(record.buildUpon()
                .description("Repaired description")
                .type(WorkspaceRecord.TYPE_NODEJS)
                .configuration(configuration)
                .settings(settings)
                .build(), updated);
        assertNull(updated.error);
        WorkspaceRecord configured = repository.getById(record.getId());
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, "{broken"));
        manager.reconcile();
        assertEquals(WorkspaceStatus.INVALID,
                repository.getById(record.getId()).getStatus());

        Result<WorkspaceRecord> result = new Result<>();
        manager.repairMetadata(record.getId(), result);

        assertNull(result.error);
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        WorkspaceRecord stored = repository.getById(record.getId());
        assertEquals(configuration, stored.getConfiguration());
        assertEquals(settings, stored.getSettings());
        assertEquals(configured.getDescription(), stored.getDescription());
        assertEquals(configured.getType(), stored.getType());
        assertEquals(configured.getPluginId(), stored.getPluginId());
        assertEquals(record.getId(), stored.getId());
        assertEquals(record.getNumber(), stored.getNumber());
        assertEquals(record.getCreatedAt(), stored.getCreatedAt());

        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
        assertTrue(parsed.isOk());
        assertEquals(record.getId(), parsed.getManifest().getId());
        assertEquals(configured.getDescription(), parsed.getManifest().getDescription());
        assertEquals(configured.getType(), parsed.getManifest().getType());
        assertEquals(configuration, parsed.getManifest().getConfiguration());
        assertEquals(settings, parsed.getManifest().getSettings());

        String backup = onlyBackup(record.getRootUri());
        assertEquals("{broken", storage.fileContent(record.getRootUri(), backup));
        assertNotNull(storage.fileContent(record.getRootUri(), "index.html"));
    }

    @Test
    public void repairMetadataRefusesDamagedMetadataOfAnotherWorkspace() {
        WorkspaceRecord record = create("Mine");
        String other = manifestJson("ws-other", 9, "Other", record.getRootUri());
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, other));
        manager.reconcile();
        assertEquals(WorkspaceStatus.INVALID,
                repository.getById(record.getId()).getStatus());

        Result<WorkspaceRecord> result = new Result<>();
        manager.repairMetadata(record.getId(), result);

        assertEquals(WorkspaceError.DIFFERENT_WORKSPACE, result.error);
        assertEquals(other, storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
        assertEquals(WorkspaceStatus.INVALID,
                repository.getById(record.getId()).getStatus());
    }

    @Test
    public void repairMetadataRefusesUnsupportedSchema() {
        WorkspaceRecord record = create("Future");
        String newer = "{\"schemaVersion\": 9}";
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, newer));

        Result<WorkspaceRecord> result = new Result<>();
        manager.repairMetadata(record.getId(), result);

        assertEquals(WorkspaceError.UNSUPPORTED_SCHEMA, result.error);
        assertEquals(newer, storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
        assertEquals(WorkspaceStatus.READY,
                repository.getById(record.getId()).getStatus());
    }

    @Test
    public void repairMetadataRefusesToRegenerateMissingMetadata() {
        WorkspaceRecord record = create("No Metadata");
        assertTrue(storage.deleteFile(record.getRootUri(), WorkspaceManifest.FILE_NAME));

        Result<WorkspaceRecord> result = new Result<>();
        manager.repairMetadata(record.getId(), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertNull(storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
        assertNotNull(repository.getById(record.getId()));
    }

    @Test
    public void repairMetadataAbortsWhenBackupFails() {
        WorkspaceRecord record = create("Backup Fails");
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, "{broken"));
        storage.failWrites = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.repairMetadata(record.getId(), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertEquals("{broken", storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
    }

    // ----------------------------------------------------------------- update

    @Test
    public void updateWorkspacePersistsNameDescriptionAndModifiedTime() {
        WorkspaceRecord record = create("Original");
        time.now = NOW + 60_000L;

        WorkspaceRecord desired = record.buildUpon()
                .name("Renamed")
                .description("Fresh description")
                .build();
        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(desired, result);

        assertNull(result.error);
        WorkspaceRecord stored = repository.getById(record.getId());
        assertEquals("Renamed", stored.getName());
        assertEquals("Fresh description", stored.getDescription());
        assertEquals(NOW + 60_000L, stored.getModifiedAt());
        assertEquals(record.getId(), stored.getId());
        assertEquals(record.getNumber(), stored.getNumber());
        assertEquals(record.getRootUri(), stored.getRootUri());
        assertEquals(record.getCreatedAt(), stored.getCreatedAt());
        assertTrue(storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME).contains("Renamed"));
    }

    @Test
    public void updateWorkspaceRejectsBlankName() {
        WorkspaceRecord record = create("Keeper");

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("   ").build(), result);

        assertEquals(WorkspaceError.INVALID_NAME, result.error);
        assertEquals("Keeper", repository.getById(record.getId()).getName());
    }

    @Test
    public void updateWorkspaceRejectsUnknownRecord() {
        WorkspaceRecord desired = new WorkspaceRecord(1, "ws-nowhere", "Ghost",
                null, WorkspaceRecord.TYPE_WEBSITE, NOW, NOW, NOW,
                WorkspaceStatus.READY);

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(desired, result);

        assertEquals(WorkspaceError.NOT_FOUND, result.error);
    }

    @Test
    public void updateWorkspaceRecomputesPluginIdWhenTypeChanges() {
        WorkspaceRecord record = create("Convertible");

        WorkspaceRecord desired = record.buildUpon()
                .type(WorkspaceRecord.TYPE_PYTHON)
                .build();
        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(desired, result);

        assertNull(result.error);
        assertEquals("builtin.python",
                repository.getById(record.getId()).getPluginId());
        assertTrue(storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME).contains("builtin.python"));
    }

    @Test
    public void pluginResolvedIdentityIsUsedForCreateAndTypeChanges() {
        PluginIdentityResolver resolver = type -> "formatter".equals(type)
                ? new PluginIdentityResolver.PluginIdentity("com.example.projecttype", "2.0.0")
                : null;
        WorkspaceManager resolved = new WorkspaceManager(repository, storage,
                () -> STORAGE_TREE, Runnable::run, Runnable::run, time,
                new SequentialIdGenerator(), resolver);

        Result<WorkspaceRecord> created = new Result<>();
        resolved.createWorkspace(new WorkspaceDraft("Plugin Project", "", "formatter",
                Collections.emptyMap()), created);
        assertNull(created.error);
        assertEquals("com.example.projecttype", created.value.getPluginId());
        assertEquals("2.0.0", created.value.getPluginVersion());
        assertTrue(storage.fileContent(created.value.getRootUri(),
                WorkspaceManifest.FILE_NAME).contains("com.example.projecttype"));

        Result<WorkspaceRecord> converted = new Result<>();
        resolved.updateWorkspace(created.value.buildUpon()
                .type(WorkspaceRecord.TYPE_WEBSITE).build(), converted);
        assertNull(converted.error);
        assertEquals("builtin.website", converted.value.getPluginId());
        assertNotNull(converted.value.getPluginVersion());

        Result<WorkspaceRecord> unknown = new Result<>();
        resolved.createWorkspace(new WorkspaceDraft("Mystery", "", "unregistered",
                Collections.emptyMap()), unknown);
        assertNull(unknown.error);
        assertNull(unknown.value.getPluginId());
        assertNull(unknown.value.getPluginVersion());
    }

    @Test
    public void updateWorkspaceKeepsRegistryWhenManifestWriteFails() {
        WorkspaceRecord record = create("Protected");
        storage.failWrites = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("Nope").build(), result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertEquals("Protected", repository.getById(record.getId()).getName());
    }

    @Test
    public void updateWorkspaceDoesNotOverwriteDamagedMetadata() {
        WorkspaceRecord record = create("Damaged Metadata");
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, "{broken"));

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("Renamed").build(), result);

        assertNull(result.error);
        assertEquals("Renamed", repository.getById(record.getId()).getName());
        assertEquals("{broken", storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void updateWorkspaceDoesNotOverwriteAnotherWorkspaceMetadata() {
        WorkspaceRecord record = create("Mine");
        String other = manifestJson("ws-other", 9, "Other", record.getRootUri());
        assertTrue(storage.writeFileAtomic(record.getRootUri(),
                WorkspaceManifest.FILE_NAME, other));

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("Renamed").build(), result);

        assertNull(result.error);
        assertEquals("Renamed", repository.getById(record.getId()).getName());
        assertEquals(other, storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void updateWorkspaceDoesNotOverwriteUnreadableMetadata() {
        WorkspaceRecord record = create("Unreadable Metadata");
        String manifest = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        storage.failReads = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("Renamed").build(), result);

        assertNull(result.error);
        assertEquals("Renamed", repository.getById(record.getId()).getName());
        storage.failReads = false;
        assertEquals(manifest,
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void updateWorkspaceUpdatesRegistryWhenFolderMissing() {
        WorkspaceRecord record = create("Elsewhere");
        storage.removeDirectory(record.getRootUri());

        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(record.buildUpon().name("Moved On").build(), result);

        assertNull(result.error);
        assertEquals("Moved On", repository.getById(record.getId()).getName());
        assertNull(storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void updateWorkspacePersistsConfigurationAndSettingsToManifest() {
        WorkspaceRecord record = create("Configured");
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("entry", "site/main.html");
        configuration.put("technology", "Static HTML");
        // Keys written by other tooling must survive a Project Settings save untouched.
        configuration.put("plugin.unknown", "kept");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");

        WorkspaceRecord desired = record.buildUpon()
                .configuration(configuration)
                .settings(settings)
                .build();
        Result<WorkspaceRecord> result = new Result<>();
        manager.updateWorkspace(desired, result);

        assertNull(result.error);
        WorkspaceRecord stored = repository.getById(record.getId());
        assertEquals(configuration, stored.getConfiguration());
        assertEquals(settings, stored.getSettings());
        assertEquals(record.getId(), stored.getId());
        assertEquals(record.getRootUri(), stored.getRootUri());

        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(
                storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME));
        assertTrue(parsed.isOk());
        assertEquals(configuration, parsed.getManifest().getConfiguration());
        assertEquals(settings, parsed.getManifest().getSettings());
    }

    // -------------------------------------------------------------- housekeeping

    @Test
    public void markOpenedRefreshesTimestamp() {
        WorkspaceRecord record = create("Opened");

        time.now = NOW + 60_000L;
        manager.markOpened(record.getId());

        assertEquals(NOW + 60_000L,
                repository.getById(record.getId()).getLastOpenedAt());
    }

    // -------------------------------------------------------------------- import

    @Test
    public void prepareImportClassifiesPlainFolderAsCreate() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Fresh");
        storage.grantPermission(uri);

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(uri, result);

        assertNull(result.error);
        assertEquals(ImportPreview.Mode.CREATE, result.value.getMode());
        assertEquals("Fresh", result.value.getFolderName());
    }

    @Test
    public void prepareImportClassifiesRegisteredFolderAsAlreadyRegistered() {
        WorkspaceRecord record = create("Mine");

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(record.getRootUri(), result);

        assertNull(result.error);
        assertEquals(ImportPreview.Mode.ALREADY_REGISTERED, result.value.getMode());
        assertEquals("Mine", result.value.getFolderName());
    }

    @Test
    public void prepareImportClassifiesUnregisteredManifestAsRegister() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Foreign");
        storage.grantPermission(uri);
        assertTrue(storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME,
                manifestJson("ws-foreign", 4, "Foreign Project", uri)));

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(uri, result);

        assertNull(result.error);
        assertEquals(ImportPreview.Mode.REGISTER, result.value.getMode());
        assertEquals("Foreign Project", result.value.getFolderName());
    }

    @Test
    public void prepareImportClassifiesMovedWorkspaceAsReconnect() {
        WorkspaceRecord record = create("Moved");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Moved Elsewhere");
        storage.grantPermission(movedUri);
        String manifest = storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME, manifest));

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(movedUri, result);

        assertNull(result.error);
        assertEquals(ImportPreview.Mode.RECONNECT, result.value.getMode());
        assertEquals(record.getId(), result.value.getTargetRecordId());
    }

    @Test
    public void prepareImportRejectsNewerSchema() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Future");
        storage.grantPermission(uri);
        assertTrue(storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME,
                "{\"schemaVersion\": 9}"));

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(uri, result);

        assertNull(result.value);
        assertEquals(WorkspaceError.UNSUPPORTED_SCHEMA, result.error);
    }

    @Test
    public void prepareImportRejectsMalformedManifest() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Garbage");
        storage.grantPermission(uri);
        assertTrue(storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME, "{broken"));

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(uri, result);

        assertNull(result.value);
        assertEquals(WorkspaceError.INVALID_MANIFEST, result.error);
    }

    @Test
    public void prepareImportFailsWhenFolderIsGone() {
        Result<ImportPreview> result = new Result<>();
        manager.prepareImport("content://nx.test/gone", result);

        assertNull(result.value);
        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
    }

    @Test
    public void importWorkspaceRegistersPlainFolderAndWritesManifest() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Imported");
        storage.grantPermission(uri);

        Result<WorkspaceRecord> result = new Result<>();
        manager.importWorkspace(uri, result);

        assertNull(result.error);
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        assertEquals(uri, result.value.getRootUri());
        assertNotNull(storage.fileContent(uri, WorkspaceManifest.FILE_NAME));
        assertEquals(result.value, repository.getById(result.value.getId()));
    }

    @Test
    public void importWorkspaceReturnsExistingRecordForRegisteredFolder() {
        WorkspaceRecord record = create("Original");

        Result<WorkspaceRecord> result = new Result<>();
        manager.importWorkspace(record.getRootUri(), result);

        assertNull(result.error);
        assertEquals(record.getId(), result.value.getId());
        assertEquals(1, repository.getAll().size());
    }

    @Test
    public void importWorkspaceRegistersForeignManifestPreservingIdentity() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Foreign Two");
        storage.grantPermission(uri);
        assertTrue(storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME,
                manifestJson("ws-foreign-2", 1, "Foreign Two", uri)));

        Result<WorkspaceRecord> result = new Result<>();
        manager.importWorkspace(uri, result);

        assertNull(result.error);
        assertEquals("ws-foreign-2", result.value.getId());
        assertEquals(1, result.value.getNumber());
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
    }

    @Test
    public void importWorkspaceAllocatesFreshNumberWhenManifestNumberTaken() {
        WorkspaceRecord existing = create("Holder");
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Clash");
        storage.grantPermission(uri);
        assertTrue(storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME,
                manifestJson("ws-clash", existing.getNumber(), "Clash", uri)));

        Result<WorkspaceRecord> result = new Result<>();
        manager.importWorkspace(uri, result);

        assertNull(result.error);
        assertNotEquals(existing.getNumber(), result.value.getNumber());
        assertEquals(2, result.value.getNumber());
    }

    @Test
    public void importWorkspaceReconnectsMovedFolderToRecord() {
        WorkspaceRecord record = create("Relocated");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Relocated Copy");
        storage.grantPermission(movedUri);
        String manifest = storage.fileContent(record.getRootUri(),
                WorkspaceManifest.FILE_NAME);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME, manifest));

        Result<WorkspaceRecord> result = new Result<>();
        manager.importWorkspace(movedUri, result);

        assertNull(result.error);
        assertEquals(record.getId(), result.value.getId());
        assertEquals(movedUri, result.value.getRootUri());
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());

        WorkspaceManifest.Result rewritten =
                WorkspaceManifest.parse(storage.fileContent(movedUri,
                        WorkspaceManifest.FILE_NAME));
        assertTrue(rewritten.isOk());
        assertEquals(movedUri, rewritten.getManifest().getRootUri());
    }

    // ----------------------------------------------------------------- reconnect

    @Test
    public void reconnectWorkspaceRequiresConfirmationForUnmarkedFolder() {
        WorkspaceRecord record = create("Lost");
        storage.removeDirectory(record.getRootUri());
        manager.reconcile();
        WorkspaceRecord missing = repository.getById(record.getId());
        assertEquals(WorkspaceStatus.MISSING, missing.getStatus());
        String freshUri = storage.getOrCreateDirectory(STORAGE_TREE, "Recovery Spot");
        storage.grantPermission(freshUri);

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), freshUri, result);

        assertEquals(WorkspaceError.UNMARKED_FOLDER, result.error);
        assertNull(result.value);
        assertNull(storage.fileContent(freshUri, WorkspaceManifest.FILE_NAME));
        assertEquals(missing, repository.getById(record.getId()));
    }

    @Test
    public void reconnectWorkspaceRestoresMissingRecordToConfirmedUnmarkedFolder() {
        WorkspaceRecord record = create("Lost");
        storage.removeDirectory(record.getRootUri());
        manager.reconcile();
        String freshUri = storage.getOrCreateDirectory(STORAGE_TREE, "Recovery Spot");
        storage.grantPermission(freshUri);

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), freshUri, true, result);

        assertNull(result.error);
        assertEquals(freshUri, result.value.getRootUri());
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        assertEquals(record.getId(), result.value.getId());
        assertEquals(record.getNumber(), result.value.getNumber());
        assertEquals(record.getCreatedAt(), result.value.getCreatedAt());
        assertNotNull(storage.fileContent(freshUri, WorkspaceManifest.FILE_NAME));
        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(
                storage.fileContent(freshUri, WorkspaceManifest.FILE_NAME));
        assertEquals(record.getId(), parsed.getManifest().getId());
    }

    @Test
    public void reconnectWorkspacePreservesIdentityConfigurationAndSettings() {
        WorkspaceRecord record = create("Keep Me");
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("framework", "Static HTML");
        configuration.put("plugin.unknown", "kept");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");
        Result<WorkspaceRecord> updated = new Result<>();
        manager.updateWorkspace(record.buildUpon()
                .description("Kept description")
                .type(WorkspaceRecord.TYPE_PYTHON)
                .configuration(configuration).settings(settings).build(), updated);
        assertNull(updated.error);
        WorkspaceRecord configured = repository.getById(record.getId());

        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Keep Me Moved");
        storage.grantPermission(movedUri);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME,
                storage.fileContent(configured.getRootUri(), WorkspaceManifest.FILE_NAME)));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), movedUri, result);

        assertNull(result.error);
        assertEquals(record.getId(), result.value.getId());
        assertEquals(record.getNumber(), result.value.getNumber());
        assertEquals(record.getCreatedAt(), result.value.getCreatedAt());
        assertEquals(configured.getDescription(), result.value.getDescription());
        assertEquals(configured.getType(), result.value.getType());
        assertEquals(configured.getPluginId(), result.value.getPluginId());
        assertEquals(configured.getLastOpenedAt(), result.value.getLastOpenedAt());
        assertEquals(configuration, result.value.getConfiguration());
        assertEquals(settings, result.value.getSettings());
        assertEquals(movedUri, result.value.getRootUri());
        assertEquals(WorkspaceStatus.READY, result.value.getStatus());
        assertEquals(configured.getConfiguration(),
                repository.getById(record.getId()).getConfiguration());
    }

    @Test
    public void reconnectWorkspaceKeepsUnknownManifestFieldsWhenRootChanges() {
        WorkspaceRecord record = create("Custom");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Custom Moved");
        storage.grantPermission(movedUri);
        String original = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        String withUnknown = original.substring(0, original.lastIndexOf('}'))
                + ",\n  \"customField\": \"keep\"\n}\n";
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME, withUnknown));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), movedUri, result);

        assertNull(result.error);
        String rewritten = storage.fileContent(movedUri, WorkspaceManifest.FILE_NAME);
        assertTrue(rewritten.contains("\"customField\": \"keep\""));
        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(rewritten);
        assertTrue(parsed.isOk());
        assertEquals(movedUri, parsed.getManifest().getRootUri());
        assertEquals(record.getId(), parsed.getManifest().getId());
    }

    @Test
    public void reconnectWorkspaceRejectsMalformedManifestWithoutOverwriting() {
        WorkspaceRecord record = create("Damaged");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Damaged Copy");
        storage.grantPermission(movedUri);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME, "{broken"));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), movedUri, true, result);

        assertEquals(WorkspaceError.INVALID_MANIFEST, result.error);
        assertEquals("{broken", storage.fileContent(movedUri, WorkspaceManifest.FILE_NAME));
        assertEquals(record, repository.getById(record.getId()));
    }

    @Test
    public void reconnectWorkspaceRejectsDamagedMetadataOfAnotherWorkspace() {
        WorkspaceRecord record = create("Mine");
        String otherUri = storage.getOrCreateDirectory(STORAGE_TREE, "Somebody Else");
        storage.grantPermission(otherUri);
        assertTrue(storage.writeFileAtomic(otherUri, WorkspaceManifest.FILE_NAME,
                "{\"schemaVersion\": 2, \"workspace\": {\"id\": \"ws-other\"},"
                        + " \"storage\": {}}"));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), otherUri, true, result);

        assertEquals(WorkspaceError.DIFFERENT_WORKSPACE, result.error);
        assertEquals(record, repository.getById(record.getId()));
    }

    @Test
    public void reconnectWorkspaceRejectsFolderRegisteredToAnotherWorkspace() {
        WorkspaceRecord first = create("First");
        WorkspaceRecord second = create("Second");
        assertTrue(storage.deleteFile(second.getRootUri(), WorkspaceManifest.FILE_NAME));
        String secondRoot = second.getRootUri();

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(first.getId(), secondRoot, true, result);

        assertEquals(WorkspaceError.DIFFERENT_WORKSPACE, result.error);
        assertEquals(first, repository.getById(first.getId()));
        assertNull(storage.fileContent(secondRoot, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void reconnectWorkspaceRejectsNewerSchema() {
        WorkspaceRecord record = create("Future");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Future Copy");
        storage.grantPermission(movedUri);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME,
                "{\"schemaVersion\": 9}"));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), movedUri, result);

        assertEquals(WorkspaceError.UNSUPPORTED_SCHEMA, result.error);
        assertEquals("{\"schemaVersion\": 9}",
                storage.fileContent(movedUri, WorkspaceManifest.FILE_NAME));
        assertEquals(record, repository.getById(record.getId()));
    }

    @Test
    public void reconnectWorkspaceDoesNotOverwriteUnreadableMetadata() {
        WorkspaceRecord record = create("Unreadable");
        String movedUri = storage.getOrCreateDirectory(STORAGE_TREE, "Unreadable Copy");
        storage.grantPermission(movedUri);
        String manifest = storage.fileContent(record.getRootUri(), WorkspaceManifest.FILE_NAME);
        assertTrue(storage.writeFileAtomic(movedUri, WorkspaceManifest.FILE_NAME, manifest));
        storage.failReads = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), movedUri, true, result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        storage.failReads = false;
        assertEquals(manifest, storage.fileContent(movedUri, WorkspaceManifest.FILE_NAME));
        assertEquals(record, repository.getById(record.getId()));
    }

    @Test
    public void reconnectWorkspacePreservesRecordWhenManifestWriteFails() {
        WorkspaceRecord record = create("Protected");
        storage.removeDirectory(record.getRootUri());
        manager.reconcile();
        WorkspaceRecord missing = repository.getById(record.getId());
        String freshUri = storage.getOrCreateDirectory(STORAGE_TREE, "Write Fail");
        storage.grantPermission(freshUri);
        storage.failWrites = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), freshUri, true, result);

        assertEquals(WorkspaceError.STORAGE_FAILURE, result.error);
        assertEquals(missing, repository.getById(record.getId()));
        assertEquals(WorkspaceStatus.MISSING,
                repository.getById(record.getId()).getStatus());
        assertNull(storage.fileContent(freshUri, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void reconnectWorkspaceRejectsFolderOfDifferentWorkspace() {
        WorkspaceRecord record = create("Mine");
        String otherUri = storage.getOrCreateDirectory(STORAGE_TREE, "Not Mine");
        storage.grantPermission(otherUri);
        assertTrue(storage.writeFileAtomic(otherUri, WorkspaceManifest.FILE_NAME,
                manifestJson("ws-somebody-else", 9, "Not Mine", otherUri)));

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), otherUri, result);

        assertEquals(WorkspaceError.DIFFERENT_WORKSPACE, result.error);
        assertEquals(record.getRootUri(),
                repository.getById(record.getId()).getRootUri());
    }

    @Test
    public void reconnectWorkspaceRejectsUnknownRecord() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Orphan");
        storage.grantPermission(uri);

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace("ws-missing", uri, result);

        assertEquals(WorkspaceError.NOT_FOUND, result.error);
    }

    @Test
    public void reconnectWorkspaceFailsWhenPermissionIsRefused() {
        WorkspaceRecord record = create("Locked");
        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;

        Result<WorkspaceRecord> result = new Result<>();
        manager.reconnectWorkspace(record.getId(), record.getRootUri(), result);

        assertEquals(WorkspaceError.PERMISSION_DENIED, result.error);
        WorkspaceRecord stored = repository.getById(record.getId());
        assertNotNull(stored);
        assertEquals(record.getRootUri(), stored.getRootUri());
        assertEquals(record.getStatus(), stored.getStatus());
    }

    @Test
    public void prepareImportFailsWhenPermissionIsRefused() {
        String uri = storage.getOrCreateDirectory(STORAGE_TREE, "Unreadable");
        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;

        Result<ImportPreview> result = new Result<>();
        manager.prepareImport(uri, result);

        assertEquals(WorkspaceError.PERMISSION_DENIED, result.error);
        assertTrue(repository.getAll().isEmpty());
    }

    // ------------------------------------------------------------------- helpers

    private WorkspaceRecord create(String name) {
        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(draft(name), result);
        if (result.error != null) {
            fail("createWorkspace failed: " + result.error);
        }
        return result.value;
    }

    private WorkspaceRecord draftCreate(String name, String type,
                                        java.util.Map<String, String> configuration) {
        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(
                new WorkspaceDraft(name, "", type, configuration), result);
        if (result.error != null) {
            fail("createWorkspace failed: " + result.error);
        }
        return result.value;
    }

    private static WorkspaceDraft draft(String name) {
        return new WorkspaceDraft(name, "", WorkspaceRecord.TYPE_WEBSITE,
                Collections.emptyMap());
    }

    private String onlyBackup(String root) {
        String found = null;
        for (WorkspaceStorage.Child child : storage.listChildren(root)) {
            if (child.getName().startsWith(".nxworkspace.invalid-")) {
                assertNull("Expected a single metadata backup", found);
                found = child.getName();
            }
        }
        assertNotNull("Metadata backup was not written", found);
        return found;
    }

    private static String manifestJson(String id, int number, String name, String rootUri) {
        return WorkspaceManifest.create(id, number, name, "",
                WorkspaceRecord.TYPE_WEBSITE, rootUri, null, null,
                Collections.emptyMap(), Collections.emptyMap(), NOW, NOW).toJson();
    }

    private WorkspaceManager newManager(
            final java.util.function.Supplier<String> storageRoot) {
        return new WorkspaceManager(repository, storage, storageRoot::get,
                Runnable::run, Runnable::run, time, new SequentialIdGenerator());
    }

    private static final class Result<T> implements WorkspaceManager.Listener<T> {
        T value;
        WorkspaceError error;

        @Override
        public void onSuccess(T result) {
            value = result;
        }

        @Override
        public void onError(WorkspaceError failure) {
            error = failure;
        }
    }

    private static final class MutableTime implements TimeSource {
        long now;

        MutableTime(long now) {
            this.now = now;
        }

        @Override
        public long now() {
            return now;
        }
    }

    private static final class SequentialIdGenerator implements WorkspaceIdGenerator {
        private int sequence;

        @Override
        public String nextId() {
            return "ws-" + (++sequence);
        }
    }
}
