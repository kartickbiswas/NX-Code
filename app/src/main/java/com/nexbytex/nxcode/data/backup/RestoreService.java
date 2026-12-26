package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.workspace.WorkspaceIdGenerator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Applies a validated backup to the registry.
 *
 * <p>Safety rules: existing registry rows are never updated or deleted, workspace folders
 * are never written, and app-private editor snapshots are never overwritten. Conflicting
 * workspaces are either skipped or restored under a fresh ID and number ("restore as
 * copy"), with the original folder dropped when another workspace owns it. Failures are
 * reported per workspace; one failure does not roll back successful restores.
 */
public final class RestoreService {

    public enum Mode {
        /** Restore only workspaces whose ID, number, and folder are unused. */
        SKIP_CONFLICTS,
        /** Restore conflicting workspaces under new IDs/numbers without touching originals. */
        RESTORE_AS_COPY
    }

    public static final class RestoredWorkspace {
        private final WorkspaceRecord record;
        private final String sourceId;
        private final int sourceNumber;
        private final List<String> warnings;

        RestoredWorkspace(@NonNull WorkspaceRecord record, @NonNull String sourceId,
                          int sourceNumber, @NonNull List<String> warnings) {
            this.record = record;
            this.sourceId = sourceId;
            this.sourceNumber = sourceNumber;
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        }

        @NonNull
        public WorkspaceRecord getRecord() {
            return record;
        }

        @NonNull
        public String getSourceId() {
            return sourceId;
        }

        public int getSourceNumber() {
            return sourceNumber;
        }

        @NonNull
        public List<String> getWarnings() {
            return warnings;
        }
    }

    public static final class Failure {
        public static final String REASON_REGISTER_FAILED = "register_failed";

        private final String workspaceName;
        private final String reason;

        Failure(@NonNull String workspaceName, @NonNull String reason) {
            this.workspaceName = workspaceName;
            this.reason = reason;
        }

        @NonNull
        public String getWorkspaceName() {
            return workspaceName;
        }

        @NonNull
        public String getReason() {
            return reason;
        }
    }

    public static final class Result {
        private final List<RestoredWorkspace> restored = new ArrayList<>();
        private final List<String> skipped = new ArrayList<>();
        private final List<Failure> failures = new ArrayList<>();

        @NonNull
        public List<RestoredWorkspace> getRestored() {
            return Collections.unmodifiableList(restored);
        }

        /** Workspace labels skipped because they conflict with the current registry. */
        @NonNull
        public List<String> getSkipped() {
            return Collections.unmodifiableList(skipped);
        }

        @NonNull
        public List<Failure> getFailures() {
            return Collections.unmodifiableList(failures);
        }

        public int getRestoredCount() {
            return restored.size();
        }

        public boolean hasChanges() {
            return !restored.isEmpty();
        }
    }

    private final WorkspaceRepository repository;
    private final EditorStateSource editorState;
    private final WorkspaceIdGenerator idGenerator;
    private final String restoredNameSuffix;

    public RestoreService(@NonNull WorkspaceRepository repository,
                          @NonNull EditorStateSource editorState,
                          @NonNull WorkspaceIdGenerator idGenerator) {
        this(repository, editorState, idGenerator, " (restored)");
    }

    public RestoreService(@NonNull WorkspaceRepository repository,
                          @NonNull EditorStateSource editorState,
                          @NonNull WorkspaceIdGenerator idGenerator,
                          @NonNull String restoredNameSuffix) {
        this.repository = repository;
        this.editorState = editorState;
        this.idGenerator = idGenerator;
        this.restoredNameSuffix = restoredNameSuffix;
    }

    @NonNull
    public Result restore(@NonNull BackupManifest manifest, @NonNull Mode mode) {
        Result result = new Result();
        List<WorkspaceRecord> existing = repository.getAll();
        Set<String> ids = new HashSet<>();
        Set<Integer> numbers = new HashSet<>();
        Set<String> roots = new HashSet<>();
        int nextNumber = 1;
        for (WorkspaceRecord record : existing) {
            ids.add(record.getId());
            numbers.add(record.getNumber());
            if (record.getRootUri() != null) {
                roots.add(record.getRootUri());
            }
            nextNumber = Math.max(nextNumber, record.getNumber() + 1);
        }
        // Reserve numbers that clean backups will keep, so a copy allocated earlier in the
        // loop cannot steal a later workspace's original number.
        Set<Integer> reservedNumbers = new HashSet<>(numbers);
        for (BackupWorkspace workspace : manifest.getWorkspaces()) {
            WorkspaceRecord record = workspace.getRecord();
            boolean idConflict = ids.contains(record.getId());
            boolean numberConflict = numbers.contains(record.getNumber());
            boolean rootConflict = record.getRootUri() != null
                    && roots.contains(record.getRootUri());
            if (!idConflict && !numberConflict && !rootConflict) {
                reservedNumbers.add(record.getNumber());
            }
        }

        for (BackupWorkspace workspace : manifest.getWorkspaces()) {
            WorkspaceRecord source = workspace.getRecord();
            boolean idConflict = ids.contains(source.getId());
            boolean numberConflict = numbers.contains(source.getNumber());
            boolean rootConflict = source.getRootUri() != null
                    && roots.contains(source.getRootUri());
            boolean conflict = idConflict || numberConflict || rootConflict;

            if (conflict && mode == Mode.SKIP_CONFLICTS) {
                result.skipped.add(label(source));
                continue;
            }

            List<String> warnings = new ArrayList<>();
            String targetId = source.getId();
            int targetNumber = source.getNumber();
            String targetRoot = source.getRootUri();
            String targetName = source.getName();
            if (conflict) {
                do {
                    targetId = idGenerator.nextId();
                } while (ids.contains(targetId));
                while (numbers.contains(targetNumber)
                        || reservedNumbers.contains(targetNumber)) {
                    targetNumber = nextNumber++;
                }
                if (rootConflict) {
                    targetRoot = null;
                    warnings.add(BackupWorkspace.WARN_RESTORE_ROOT_DROPPED);
                }
                warnings.add(BackupWorkspace.WARN_RESTORED_AS_COPY);
                targetName = targetName + restoredNameSuffix;
            }

            WorkspaceStatus status = targetRoot == null
                    ? WorkspaceStatus.MISSING : source.getStatus();
            WorkspaceRecord restored = source.buildUpon()
                    .id(targetId)
                    .number(targetNumber)
                    .name(targetName)
                    .rootUri(targetRoot)
                    .status(status)
                    .build();
            try {
                repository.insert(restored);
            } catch (RuntimeException e) {
                result.failures.add(new Failure(label(source),
                        Failure.REASON_REGISTER_FAILED));
                continue;
            }
            ids.add(targetId);
            numbers.add(targetNumber);
            if (targetRoot != null) {
                roots.add(targetRoot);
            }

            restoreEditorState(workspace, targetId, warnings);
            result.restored.add(new RestoredWorkspace(restored, source.getId(),
                    source.getNumber(), warnings));
        }
        return result;
    }

    private void restoreEditorState(@NonNull BackupWorkspace workspace,
                                    @NonNull String targetId,
                                    @NonNull List<String> warnings) {
        if (!workspace.hasRecoverableEditorState()) {
            return;
        }
        if (editorState.hasExistingState(targetId)) {
            warnings.add(BackupWorkspace.WARN_RESTORE_EDITOR_EXISTS);
            return;
        }
        BackupSession session = workspace.getSession() == null
                ? new BackupSession(null, Collections.emptyList())
                : workspace.getSession();
        if (!editorState.writeState(targetId, session, workspace.getDrafts())) {
            warnings.add(BackupWorkspace.WARN_RESTORE_EDITOR_WRITE_FAILED);
        }
    }

    @NonNull
    private static String label(@NonNull WorkspaceRecord record) {
        return record.getNumberLabel() + " " + record.getName();
    }
}
