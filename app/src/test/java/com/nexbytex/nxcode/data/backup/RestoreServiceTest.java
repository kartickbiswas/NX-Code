package com.nexbytex.nxcode.data.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.lifecycle.LiveData;

import com.nexbytex.nxcode.data.InMemoryWorkspaceRepository;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.workspace.WorkspaceIdGenerator;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RestoreServiceTest {

    private static final class SequentialIds implements WorkspaceIdGenerator {
        private int next;

        SequentialIds() {
            this(1);
        }

        SequentialIds(int start) {
            this.next = start;
        }

        @Override
        public String nextId() {
            return "new-" + next++;
        }
    }

    private static final class FailingInsertRepository implements WorkspaceRepository {
        private final InMemoryWorkspaceRepository delegate = InMemoryWorkspaceRepository.empty();
        private final String failingNamePrefix;

        FailingInsertRepository(String failingNamePrefix) {
            this.failingNamePrefix = failingNamePrefix;
        }

        @Override
        public LiveData<List<WorkspaceRecord>> observeWorkspaces() {
            return delegate.observeWorkspaces();
        }

        @Override
        public List<WorkspaceRecord> getAll() {
            return delegate.getAll();
        }

        @Override
        public WorkspaceRecord getById(String workspaceId) {
            return delegate.getById(workspaceId);
        }

        @Override
        public WorkspaceRecord getByRootUri(String rootUri) {
            return delegate.getByRootUri(rootUri);
        }

        @Override
        public void insert(WorkspaceRecord record) {
            if (record.getName().startsWith(failingNamePrefix)) {
                throw new IllegalStateException("registry unavailable");
            }
            delegate.insert(record);
        }

        @Override
        public void update(WorkspaceRecord record) {
            delegate.update(record);
        }

        @Override
        public void delete(String workspaceId) {
            delegate.delete(workspaceId);
        }

        @Override
        public int getMaxNumber() {
            return delegate.getMaxNumber();
        }

        @Override
        public boolean isNumberTaken(int number) {
            return delegate.isNumberTaken(number);
        }
    }

    private static BackupSession session() {
        return new BackupSession("tab-1", Collections.singletonList(
                new BackupSession.Tab("tab-1", true, "content://root/clean", "index.html",
                        "index.html")));
    }

    private static BackupDraft draft() {
        return new BackupDraft("draft-1", true, "content://root/clean", "app.js", "app.js",
                "const x = 1;", "const x = 0;", 4, 9, BackupTestFixtures.NOW);
    }

    private static BackupWorkspace withEditorState(WorkspaceRecord record) {
        return BackupTestFixtures.workspace(record, BackupWorkspace.RootState.OK,
                BackupWorkspace.ManifestState.PRESENT, "{}", session(),
                Collections.singletonList(draft()), Collections.emptyList(), 0);
    }

    @Test
    public void skipConflictsRestoresCleanEntryAndPreservesMetadata() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/existing");
        WorkspaceRecord clean = BackupTestFixtures.record("clean", 2, "Backup Site",
                "content://root/clean", BackupTestFixtures.map("appName", "Demo"),
                BackupTestFixtures.map("theme", "dark"));
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(clean),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("keep", 3, "Duplicate",
                                "content://root/duplicate")));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);
        FakeEditorStateSource editor = new FakeEditorStateSource();

        RestoreService.Result result = new RestoreService(repository, editor, new SequentialIds())
                .restore(manifest, RestoreService.Mode.SKIP_CONFLICTS);

        assertEquals(1, result.getRestoredCount());
        assertEquals(1, result.getSkipped().size());
        assertTrue(result.getSkipped().get(0).contains("Duplicate"));
        assertEquals(0, result.getFailures().size());

        WorkspaceRecord restored = result.getRestored().get(0).getRecord();
        assertEquals(clean, restored);
        assertEquals("Demo", restored.getConfiguration().get("appName"));
        assertEquals("dark", restored.getSettings().get("theme"));
        assertEquals(WorkspaceStatus.READY, restored.getStatus());

        assertEquals(2, repository.getAll().size());
        WorkspaceRecord untouched = repository.getById("keep");
        assertNotNull(untouched);
        assertEquals("Existing", untouched.getName());
        assertEquals(1, untouched.getNumber());
    }

    @Test
    public void restoreAsCopyKeepsOriginalAndAssignsFreshIdentity() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/existing");
        WorkspaceRecord source = BackupTestFixtures.record("keep", 1, "Restored Site",
                "content://root/copy");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(source));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);
        FakeEditorStateSource editor = new FakeEditorStateSource();

        RestoreService.Result result = new RestoreService(repository, editor,
                new SequentialIds(), " (restored)")
                .restore(manifest, RestoreService.Mode.RESTORE_AS_COPY);

        assertEquals(1, result.getRestoredCount());
        assertEquals(0, result.getSkipped().size());
        RestoreService.RestoredWorkspace restored = result.getRestored().get(0);
        assertEquals("new-1", restored.getRecord().getId());
        assertEquals("keep", restored.getSourceId());
        assertEquals(1, restored.getSourceNumber());
        assertEquals(2, restored.getRecord().getNumber());
        assertEquals("Restored Site (restored)", restored.getRecord().getName());
        assertEquals("content://root/copy", restored.getRecord().getRootUri());
        assertTrue(restored.getWarnings().contains(BackupWorkspace.WARN_RESTORED_AS_COPY));

        assertEquals(2, repository.getAll().size());
        assertEquals("Existing", repository.getById("keep").getName());
        assertNotNull(repository.getById("new-1"));
    }

    @Test
    public void restoreAsCopyDropsConflictingRootAndMarksMissing() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/shared");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("other", 5, "Copied",
                                "content://root/shared")));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);

        RestoreService.RestoredWorkspace restored = new RestoreService(repository,
                new FakeEditorStateSource(), new SequentialIds())
                .restore(manifest, RestoreService.Mode.RESTORE_AS_COPY)
                .getRestored().get(0);

        assertNull(restored.getRecord().getRootUri());
        assertEquals(WorkspaceStatus.MISSING, restored.getRecord().getStatus());
        assertTrue(restored.getWarnings().contains(BackupWorkspace.WARN_RESTORED_AS_COPY));
        assertTrue(restored.getWarnings().contains(BackupWorkspace.WARN_RESTORE_ROOT_DROPPED));
        assertEquals("content://root/shared", repository.getById("keep").getRootUri());
    }

    @Test
    public void copyDoesNotTakeNumberReservedForCleanEntry() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/existing");
        WorkspaceRecord copySource = BackupTestFixtures.record("keep", 1, "Conflicting",
                "content://root/copy");
        WorkspaceRecord clean = BackupTestFixtures.record("clean", 2, "Clean",
                "content://root/clean");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(copySource),
                BackupTestFixtures.workspace(clean));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);

        RestoreService.Result result = new RestoreService(repository,
                new FakeEditorStateSource(), new SequentialIds())
                .restore(manifest, RestoreService.Mode.RESTORE_AS_COPY);

        assertEquals(2, result.getRestoredCount());
        assertEquals(3, result.getRestored().get(0).getRecord().getNumber());
        assertEquals(2, result.getRestored().get(1).getRecord().getNumber());
        assertNotNull(repository.getById("clean"));
        assertEquals(2, repository.getById("clean").getNumber());
    }

    @Test
    public void restoresEditorSessionAndDraftsForNewWorkspace() {
        WorkspaceRecord record = BackupTestFixtures.record("clean", 1, "Clean",
                "content://root/clean");
        BackupManifest manifest = BackupTestFixtures.manifest(withEditorState(record));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        FakeEditorStateSource editor = new FakeEditorStateSource();

        RestoreService.Result result = new RestoreService(repository, editor, new SequentialIds())
                .restore(manifest, RestoreService.Mode.SKIP_CONFLICTS);

        assertEquals(1, result.getRestoredCount());
        assertTrue(editor.wasWritten("clean"));
        assertEquals("tab-1", editor.writtenSession("clean").getSelectedTabId());
        assertEquals(1, editor.writtenDrafts("clean").size());
        assertEquals("const x = 1;", editor.writtenDrafts("clean").get(0).getContent());
    }

    @Test
    public void doesNotOverwriteExistingEditorState() {
        WorkspaceRecord record = BackupTestFixtures.record("clean", 1, "Clean",
                "content://root/clean");
        BackupManifest manifest = BackupTestFixtures.manifest(withEditorState(record));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        FakeEditorStateSource editor = new FakeEditorStateSource();
        editor.markExisting("clean");

        RestoreService.Result result = new RestoreService(repository, editor, new SequentialIds())
                .restore(manifest, RestoreService.Mode.SKIP_CONFLICTS);

        assertTrue(result.getRestored().get(0).getWarnings()
                .contains(BackupWorkspace.WARN_RESTORE_EDITOR_EXISTS));
        assertFalse(editor.wasWritten("clean"));
    }

    @Test
    public void reportsEditorWriteFailureWithoutFailingRestore() {
        WorkspaceRecord record = BackupTestFixtures.record("clean", 1, "Clean",
                "content://root/clean");
        BackupManifest manifest = BackupTestFixtures.manifest(withEditorState(record));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        FakeEditorStateSource editor = new FakeEditorStateSource();
        editor.failWrites = true;

        RestoreService.Result result = new RestoreService(repository, editor, new SequentialIds())
                .restore(manifest, RestoreService.Mode.SKIP_CONFLICTS);

        assertEquals(1, result.getRestoredCount());
        assertTrue(result.getRestored().get(0).getWarnings()
                .contains(BackupWorkspace.WARN_RESTORE_EDITOR_WRITE_FAILED));
        assertNotNull(repository.getById("clean"));
    }

    @Test
    public void reportsInsertFailureAndContinuesWithOthers() {
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("broken", 1, "Broken", "content://root/broken")),
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("good", 2, "Good", "content://root/good")));
        FailingInsertRepository repository = new FailingInsertRepository("Broken");

        RestoreService.Result result = new RestoreService(repository,
                new FakeEditorStateSource(), new SequentialIds())
                .restore(manifest, RestoreService.Mode.SKIP_CONFLICTS);

        assertEquals(1, result.getRestoredCount());
        assertEquals("good", result.getRestored().get(0).getRecord().getId());
        assertEquals(1, result.getFailures().size());
        assertTrue(result.getFailures().get(0).getWorkspaceName().contains("Broken"));
        assertEquals(RestoreService.Failure.REASON_REGISTER_FAILED,
                result.getFailures().get(0).getReason());
        assertNull(repository.getById("broken"));
        assertNotNull(repository.getById("good"));
    }

    @Test
    public void copyNeverReusesAnExistingIdFromTheGenerator() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/existing");
        BackupManifest manifest = BackupTestFixtures.manifest(
                BackupTestFixtures.workspace(
                        BackupTestFixtures.record("keep", 1, "Restored Site",
                                "content://root/copy")));
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);
        WorkspaceIdGenerator colliding = new WorkspaceIdGenerator() {
            private int calls;

            @Override
            public String nextId() {
                return calls++ == 0 ? "keep" : "fresh-id";
            }
        };

        RestoreService.Result result = new RestoreService(repository,
                new FakeEditorStateSource(), colliding)
                .restore(manifest, RestoreService.Mode.RESTORE_AS_COPY);

        assertEquals("fresh-id", result.getRestored().get(0).getRecord().getId());
        assertEquals("Existing", repository.getById("keep").getName());
        assertEquals(2, repository.getAll().size());
    }

    @Test
    public void emptyManifestLeavesRegistryUntouched() {
        WorkspaceRecord existing = BackupTestFixtures.record("keep", 1, "Existing",
                "content://root/existing");
        InMemoryWorkspaceRepository repository = InMemoryWorkspaceRepository.empty();
        repository.insert(existing);
        List<WorkspaceRecord> before = new ArrayList<>(repository.getAll());

        RestoreService.Result result = new RestoreService(repository,
                new FakeEditorStateSource(), new SequentialIds())
                .restore(BackupTestFixtures.manifest(), RestoreService.Mode.RESTORE_AS_COPY);

        assertEquals(0, result.getRestoredCount());
        assertEquals(0, result.getSkipped().size());
        assertEquals(0, result.getFailures().size());
        assertEquals(before, repository.getAll());
    }
}
