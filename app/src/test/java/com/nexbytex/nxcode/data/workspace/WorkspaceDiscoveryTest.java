package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.data.InMemoryWorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Discovery and registry restoration: finding existing workspace folders inside a granted
 * storage tree and rebuilding missing registry records from their surviving manifests,
 * without ever writing into the folders it inspects.
 */
public class WorkspaceDiscoveryTest {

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
        manager = newManager(repository, () -> STORAGE_TREE);
    }

    // ------------------------------------------------------------ walk: scan()

    @Test
    public void scanFindsManifestFoldersBelowGrantedTree() {
        String nxRoot = storage.getOrCreateDirectory(STORAGE_TREE, "NX Code");
        String first = folderWithManifest(nxRoot, "Alpha", "ws-a", 1);
        String second = folderWithManifest(nxRoot, "Beta", "ws-b", 2);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(2, found.size());
        assertTrue(containsCandidate(found, first, "ws-a"));
        assertTrue(containsCandidate(found, second, "ws-b"));
    }

    @Test
    public void scanTreatsGrantedTreeItselfAsCandidateWhenItIsAWorkspace() {
        String json = manifestJson("ws-root", 1, "Picked Project", STORAGE_TREE);
        storage.writeFileAtomic(STORAGE_TREE, WorkspaceManifest.FILE_NAME, json);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(1, found.size());
        assertEquals(STORAGE_TREE, found.get(0).getFolderUri());
        assertEquals("ws-root", found.get(0).getManifest().getId());
        assertEquals(1, found.get(0).getManifest().getNumber());
    }

    @Test
    public void scanWalksThroughGenericFoldersWithoutRegisteringThem() {
        String generic = storage.getOrCreateDirectory(STORAGE_TREE, "Generic");
        storage.writeFileAtomic(generic, "main.js", "console.log(1);");
        String nested = folderWithManifest(generic, "Real Project", "ws-n", 3);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(1, found.size());
        assertEquals(nested, found.get(0).getFolderUri());
    }

    @Test
    public void scanNeverDescendsIntoAWorkspaceFolder() {
        String workspace = folderWithManifest(STORAGE_TREE, "Host", "ws-host", 1);
        folderWithManifest(workspace, "Inner", "ws-inner", 2);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(1, found.size());
        assertEquals("ws-host", found.get(0).getManifest().getId());
    }

    @Test
    public void scanRespectsMaxDepthBoundary() {
        String level1 = storage.getOrCreateDirectory(STORAGE_TREE, "one");
        String level2 = storage.getOrCreateDirectory(level1, "two");
        String level3 = storage.getOrCreateDirectory(level2, "three");
        // Level 3 is the deepest folder the walk may open (root is level 0)…
        folderWithManifest(level2, "In Reach", "ws-near", 1);
        // …so anything inside a level-3 folder stays out of reach.
        folderWithManifest(level3, "Out Of Reach", "ws-far", 2);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(1, found.size());
        assertEquals("ws-near", found.get(0).getManifest().getId());
    }

    @Test
    public void scanChecksExcludedFolderItselfButNotItsSubtree() {
        // A project that happens to be named like a build directory is still found…
        String namedLikeBuild = folderWithManifest(STORAGE_TREE, "build", "ws-named", 1);
        // …but the walk keeps out of heavy/hidden subtrees.
        String modules = storage.getOrCreateDirectory(STORAGE_TREE, "node_modules");
        String hidden = storage.getOrCreateDirectory(STORAGE_TREE, ".cache");
        folderWithManifest(modules, "Dep", "ws-dep", 2);
        folderWithManifest(hidden, "Cached", "ws-hidden", 3);

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(1, found.size());
        assertEquals(namedLikeBuild, found.get(0).getFolderUri());
        assertFalse(WorkspaceDiscovery.isExcluded("My Project"));
        assertTrue(WorkspaceDiscovery.isExcluded("node_modules"));
        assertTrue(WorkspaceDiscovery.isExcluded(".git"));
    }

    @Test
    public void scanSkipsMalformedAndUnsupportedManifests() {
        String malformed = storage.getOrCreateDirectory(STORAGE_TREE, "Broken");
        storage.writeFileAtomic(malformed, WorkspaceManifest.FILE_NAME, "{ not json");
        String newer = storage.getOrCreateDirectory(STORAGE_TREE, "Newer");
        storage.writeFileAtomic(newer, WorkspaceManifest.FILE_NAME,
                "{\"schemaVersion\":99,\"workspace\":{\"id\":\"ws-x\"}}");

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertTrue(found.isEmpty());
        // The damaged documents are left exactly as they were: discovery never repairs.
        assertEquals("{ not json",
                storage.fileContent(malformed, WorkspaceManifest.FILE_NAME));
        assertEquals("{\"schemaVersion\":99,\"workspace\":{\"id\":\"ws-x\"}}",
                storage.fileContent(newer, WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void scanReturnsEmptyWhenTreeIsRevokedOrMissing() {
        folderWithManifest(STORAGE_TREE, "Hidden", "ws-h", 1);
        storage.revokePermission(STORAGE_TREE);

        assertTrue(WorkspaceDiscovery.scan(storage, STORAGE_TREE).isEmpty());

        storage.grantPermission(STORAGE_TREE);
        storage.removeDirectory(STORAGE_TREE);

        assertTrue(WorkspaceDiscovery.scan(storage, STORAGE_TREE).isEmpty());
    }

    @Test
    public void scanNeverWritesOrDeletesAnything() {
        String folder = folderWithManifest(STORAGE_TREE, "Keep", "ws-k", 1);
        storage.writeFileAtomic(folder, "index.html", "<h1>original</h1>");
        String manifestBefore = storage.fileContent(folder, WorkspaceManifest.FILE_NAME);
        int directoriesBefore = storage.directoryCount();

        WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertEquals(manifestBefore, storage.fileContent(folder, WorkspaceManifest.FILE_NAME));
        assertEquals("<h1>original</h1>", storage.fileContent(folder, "index.html"));
        assertEquals(directoriesBefore, storage.directoryCount());
    }

    @Test
    public void scanBoundsTheNumberOfVisitedDirectories() {
        for (int i = 0; i < WorkspaceDiscovery.MAX_VISITS + 20; i++) {
            folderWithManifest(STORAGE_TREE, "Project " + i, "ws-" + i, i + 1);
        }

        List<WorkspaceDiscovery.Candidate> found = WorkspaceDiscovery.scan(storage, STORAGE_TREE);

        assertTrue("walk must stay bounded, got " + found.size(),
                found.size() <= WorkspaceDiscovery.MAX_VISITS);
    }

    // ---------------------------------------------------------- walk: identity

    @Test
    public void normalizeUriIgnoresTrailingSlashesAndWhitespace() {
        assertEquals("", WorkspaceDiscovery.normalizeUri(null));
        assertEquals("", WorkspaceDiscovery.normalizeUri("   "));
        assertEquals("content://a/b", WorkspaceDiscovery.normalizeUri("content://a/b"));
        assertEquals("content://a/b", WorkspaceDiscovery.normalizeUri("content://a/b/"));
        assertEquals("content://a/b", WorkspaceDiscovery.normalizeUri("content://a/b//"));
        assertEquals("content://a/b", WorkspaceDiscovery.normalizeUri("  content://a/b/  "));
        // The authority part must survive even when it ends in a slash.
        assertEquals("content://", WorkspaceDiscovery.normalizeUri("content://"));
    }

    // ------------------------------------------------------ manager: restore

    @Test
    public void reconcileRebuildsRegistryForExistingProjectAfterRegistryWipe() {
        String nxRoot = storage.getOrCreateDirectory(STORAGE_TREE, "NX Code");
        String folder = folderWithManifest(nxRoot, "Survivor", "ws-legacy", 7);

        manager.reconcile();

        WorkspaceRecord restored = repository.getById("ws-legacy");
        assertNotNull(restored);
        assertEquals(folder, restored.getRootUri());
        assertEquals("Survivor", restored.getName());
        assertEquals(7, restored.getNumber());
        assertEquals(WorkspaceRecord.TYPE_WEBSITE, restored.getType());
        assertEquals(WorkspaceStatus.READY, restored.getStatus());
    }

    @Test
    public void reconcileRestoresOriginalIdentityFromRealCreatedWorkspace() {
        WorkspaceRecord original = create("My App");

        // Simulate uninstall: the app-private registry is wiped, the folder survives.
        InMemoryWorkspaceRepository wiped = InMemoryWorkspaceRepository.empty();
        String manifestBefore = storage.fileContent(original.getRootUri(),
                WorkspaceManifest.FILE_NAME);
        manager = newManager(wiped, () -> STORAGE_TREE);
        manager.reconcile();

        WorkspaceRecord restored = wiped.getById(original.getId());
        assertNotNull(restored);
        assertEquals(original.getId(), restored.getId());
        assertEquals(original.getNumber(), restored.getNumber());
        assertEquals(original.getName(), restored.getName());
        assertEquals(original.getRootUri(), restored.getRootUri());
        assertEquals(WorkspaceStatus.READY, restored.getStatus());
        // Rebuilding the record must not touch the surviving metadata.
        assertEquals(manifestBefore,
                storage.fileContent(original.getRootUri(), WorkspaceManifest.FILE_NAME));
    }

    @Test
    public void reconcileIsRepeatableWithoutCreatingDuplicates() {
        storage.getOrCreateDirectory(STORAGE_TREE, "NX Code");
        folderWithManifest(storage.getOrCreateDirectory(STORAGE_TREE, "NX Code"),
                "Twice", "ws-twice", 1);

        manager.reconcile();
        manager.reconcile();
        manager.reconcile();

        assertEquals(1, repository.getAll().size());
        assertNotNull(repository.getById("ws-twice"));
    }

    @Test
    public void reconcileDoesNotDuplicateWhenExistingRootUriDiffersOnlyBySlash() {
        // A registry record spells the same folder with a trailing slash; discovery must
        // treat both spellings as one location instead of inserting a second record.
        String folder = folderWithManifest(STORAGE_TREE, "Slashed", "ws-real", 1);
        repository.insert(new WorkspaceRecord(4, "ws-other", "Other", "",
                WorkspaceRecord.TYPE_WEBSITE, folder + "/", NOW, NOW, NOW, NOW,
                Collections.emptyMap(), Collections.emptyMap(), null, null,
                WorkspaceStatus.READY));

        manager.reconcile();

        assertEquals(1, repository.getAll().size());
        assertNotNull(repository.getById("ws-other"));
        assertNull(repository.getById("ws-real"));
    }

    @Test
    public void reconcileKeepsRegistryRecordWhenAnotherFolderHoldsTheSameManifestId() {
        WorkspaceRecord existing = create("Original");
        String copy = folderWithManifest(STORAGE_TREE, "Copy", existing.getId(), 99);

        manager.reconcile();

        assertEquals(1, repository.getAll().size());
        WorkspaceRecord stored = repository.getById(existing.getId());
        assertNotNull(stored);
        assertEquals(existing.getRootUri(), stored.getRootUri());
        assertEquals(existing.getName(), stored.getName());
        assertNull(repository.getByRootUri(copy));
    }

    @Test
    public void reconcileRegistersSimilarNamedFoldersAsSeparateWorkspaces() {
        String nxRoot = storage.getOrCreateDirectory(STORAGE_TREE, "NX Code");
        folderWithManifest(nxRoot, "App", "ws-app-1", 1);
        folderWithManifest(nxRoot, "App Copy", "ws-app-2", 2);

        manager.reconcile();

        assertEquals(2, repository.getAll().size());
        assertNotNull(repository.getById("ws-app-1"));
        assertNotNull(repository.getById("ws-app-2"));
    }

    @Test
    public void reconcileAllocatesANewNumberOnlyWhenTheManifestNumberCollides() {
        WorkspaceRecord existing = create("First");   // registry owns number 1
        String colliding = folderWithManifest(STORAGE_TREE, "Late", "ws-late", 1);
        String manifestBefore = storage.fileContent(colliding, WorkspaceManifest.FILE_NAME);

        manager.reconcile();

        WorkspaceRecord restored = repository.getById("ws-late");
        assertNotNull(restored);
        assertEquals(existing.getNumber() + 1, restored.getNumber());
        // Discovery never rewrites the manifest to "fix" the number.
        assertEquals(manifestBefore, storage.fileContent(colliding, WorkspaceManifest.FILE_NAME));
    }

    // ------------------------------------------------ manager: safety rails

    @Test
    public void reconcileNeverRegistersGenericFoldersOrWritesMetadataIntoThem() {
        String generic = storage.getOrCreateDirectory(STORAGE_TREE, "Plain Folder");
        storage.writeFileAtomic(generic, "notes.md", "# notes");
        String nested = storage.getOrCreateDirectory(generic, "src");
        storage.writeFileAtomic(nested, "app.py", "print('hi')");

        manager.reconcile();

        assertTrue(repository.getAll().isEmpty());
        assertNull(storage.fileContent(generic, WorkspaceManifest.FILE_NAME));
        assertNull(storage.fileContent(nested, WorkspaceManifest.FILE_NAME));
        assertEquals("# notes", storage.fileContent(generic, "notes.md"));
        assertEquals("print('hi')", storage.fileContent(nested, "app.py"));
    }

    @Test
    public void reconcileSkipsDiscoveryWhenNoStorageFolderIsConfigured() {
        folderWithManifest(STORAGE_TREE, "Somewhere", "ws-s", 1);
        WorkspaceManager withoutStorage = newManager(repository, () -> null);

        withoutStorage.reconcile();

        assertTrue(repository.getAll().isEmpty());
    }

    @Test
    public void reconcileSkipsDiscoveryWhenPermissionIsRevoked() {
        folderWithManifest(STORAGE_TREE, "Locked", "ws-l", 1);
        storage.revokePermission(STORAGE_TREE);
        storage.failPermissionTakes = true;

        manager.reconcile();

        assertTrue(repository.getAll().isEmpty());
    }

    @Test
    public void reconcileToleratesProviderReadFailuresWithoutRegistering() {
        folderWithManifest(STORAGE_TREE, "Flaky", "ws-f", 1);
        storage.failReads = true;

        manager.reconcile();   // must not throw and must not invent records

        assertTrue(repository.getAll().isEmpty());
    }

    @Test
    public void reconcileLeavesExistingRecordStatusToTheReconcilerWhileDiscovering() {
        WorkspaceRecord existing = create("Healthy");
        folderWithManifest(STORAGE_TREE + "/NX Code", "Newcomer", "ws-new", 5);

        manager.reconcile();

        assertEquals(2, repository.getAll().size());
        assertNotNull(repository.getById(existing.getId()));
        assertEquals(WorkspaceStatus.READY, repository.getById(existing.getId()).getStatus());
        assertEquals(WorkspaceStatus.READY, repository.getById("ws-new").getStatus());
    }

    // ------------------------------------------------------------------ helpers

    private WorkspaceRecord create(String name) {
        Result<WorkspaceRecord> result = new Result<>();
        manager.createWorkspace(
                new WorkspaceDraft(name, "", WorkspaceRecord.TYPE_WEBSITE,
                        Collections.emptyMap()), result);
        if (result.error != null) {
            fail("createWorkspace failed: " + result.error);
        }
        return result.value;
    }

    private String folderWithManifest(String parent, String name, String id, int number) {
        String uri = storage.getOrCreateDirectory(parent, name);
        storage.writeFileAtomic(uri, WorkspaceManifest.FILE_NAME,
                manifestJson(id, number, name, uri));
        return uri;
    }

    private static String manifestJson(String id, int number, String name, String rootUri) {
        return WorkspaceManifest.create(id, number, name, "",
                WorkspaceRecord.TYPE_WEBSITE, rootUri, null, null,
                Collections.emptyMap(), Collections.emptyMap(), NOW, NOW).toJson();
    }

    private static boolean containsCandidate(List<WorkspaceDiscovery.Candidate> found,
                                             String folderUri, String id) {
        for (WorkspaceDiscovery.Candidate candidate : found) {
            if (folderUri.equals(candidate.getFolderUri())
                    && id.equals(candidate.getManifest().getId())) {
                return true;
            }
        }
        return false;
    }

    private WorkspaceManager newManager(InMemoryWorkspaceRepository repo,
                                        Supplier<String> storageRoot) {
        return new WorkspaceManager(repo, storage, storageRoot::get,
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
