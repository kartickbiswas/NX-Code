package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.StorageRootSource;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Workspace lifecycle orchestration: create, import, reconnect, reconcile, delete, open.
 *
 * <p>All registry and storage work runs on the injected background executor; listeners are
 * delivered on the callback executor (the main thread in production). The registry is Room in
 * production â€” this class never blocks the main thread, so startup and refresh stay ANR-free.
 */
public final class WorkspaceManager {

    public interface Listener<T> {
        void onSuccess(@NonNull T result);

        void onError(@NonNull WorkspaceError error);
    }

    /** Name of the NX Code root folder created inside the user-selected storage tree. */
    public static final String NX_CODE_DIRECTORY = "NX Code";

    private static final String PLUGIN_VERSION = "1.0.0";

    private final WorkspaceRepository repository;
    private final WorkspaceStorage storage;
    private final StorageRootSource storageRootSource;
    private final Executor workExecutor;
    private final Executor callbackExecutor;
    private final TimeSource timeSource;
    private final WorkspaceIdGenerator idGenerator;
    private final PluginIdentityResolver pluginIdentityResolver;

    public WorkspaceManager(@NonNull WorkspaceRepository repository,
                            @NonNull WorkspaceStorage storage,
                            @NonNull StorageRootSource storageRootSource,
                            @NonNull Executor workExecutor,
                            @NonNull Executor callbackExecutor,
                            @NonNull TimeSource timeSource,
                            @NonNull WorkspaceIdGenerator idGenerator) {
        this(repository, storage, storageRootSource, workExecutor, callbackExecutor,
                timeSource, idGenerator, type -> null);
    }

    public WorkspaceManager(@NonNull WorkspaceRepository repository,
                            @NonNull WorkspaceStorage storage,
                            @NonNull StorageRootSource storageRootSource,
                            @NonNull Executor workExecutor,
                            @NonNull Executor callbackExecutor,
                            @NonNull TimeSource timeSource,
                            @NonNull WorkspaceIdGenerator idGenerator,
                            @NonNull PluginIdentityResolver pluginIdentityResolver) {
        this.repository = repository;
        this.storage = storage;
        this.storageRootSource = storageRootSource;
        this.workExecutor = workExecutor;
        this.callbackExecutor = callbackExecutor;
        this.timeSource = timeSource;
        this.idGenerator = idGenerator;
        this.pluginIdentityResolver = pluginIdentityResolver;
    }

    // --------------------------------------------------------------------- create

    public void createWorkspace(@NonNull WorkspaceDraft draft,
                                @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            if (draft.getName().isEmpty()) {
                fail(listener, WorkspaceError.INVALID_NAME); return;
            }
            String storageTree = storageRootSource.getStorageTree();
            if (storageTree == null || storageTree.isEmpty()) {
                fail(listener, WorkspaceError.NO_STORAGE); return;
            }
            if (!ensurePermission(storageTree)) {
                fail(listener, WorkspaceError.PERMISSION_DENIED); return;
            }
            String storageRoot = resolveStorageRoot(storageTree);
            if (storageRoot == null) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }
            String workspaceDir = storage.createUniqueDirectory(storageRoot, draft.getName());
            if (workspaceDir == null) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            if (!WorkspaceScaffold.write(storage, workspaceDir, draft.getType(),
                    draft.getName(), draft.getConfiguration())) {
                storage.deleteDirectory(workspaceDir);
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            String id = idGenerator.nextId();
            int number = nextNumber();
            long now = timeSource.now();
            PluginIdentityResolver.PluginIdentity identity = identityFor(draft.getType());
            WorkspaceManifest manifest = WorkspaceManifest.create(
                    id, number, draft.getName(), draft.getDescription(), draft.getType(),
                    workspaceDir, identity.getPluginId(), identity.getPluginVersion(),
                    draft.getConfiguration(), Collections.emptyMap(), now, now);
            if (!storage.writeFileAtomic(workspaceDir, WorkspaceManifest.FILE_NAME,
                    manifest.toJson())) {
                storage.deleteDirectory(workspaceDir);
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            WorkspaceRecord record = new WorkspaceRecord(number, id, draft.getName(),
                    draft.getDescription(), draft.getType(), workspaceDir,
                    now, now, now, 0L, draft.getConfiguration(), Collections.emptyMap(),
                    identity.getPluginId(), identity.getPluginVersion(),
                    WorkspaceStatus.UNVERIFIED);
            try {
                repository.insert(record);
            } catch (RuntimeException e) {
                storage.deleteDirectory(workspaceDir);
                fail(listener, WorkspaceError.UNKNOWN); return;
            }

            WorkspaceStatus verified = verify(record);
            WorkspaceRecord result = record;
            if (verified != record.getStatus()) {
                result = record.buildUpon().status(verified)
                        .lastVerifiedAt(timeSource.now()).build();
                repository.update(result);
            }
            deliverSuccess(listener, result);
        });
    }

    // --------------------------------------------------------------------- import

    public void prepareImport(@NonNull String treeUri,
                              @NonNull Listener<ImportPreview> listener) {
        work(listener, () -> {
            ImportPreview preview = inspectForImport(treeUri, listener);
            if (preview != null) {
                deliverSuccess(listener, preview);
            }
        });
    }

    public void importWorkspace(@NonNull String treeUri,
                                @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            ImportPreview preview = inspectForImport(treeUri, listener);
            if (preview == null) {
                return;
            }
            switch (preview.getMode()) {
                case ALREADY_REGISTERED: {
                    WorkspaceRecord existing = repository.getByRootUri(treeUri);
                    if (existing == null) {
                        fail(listener, WorkspaceError.NOT_FOUND); return;
                    }
                    deliverSuccess(listener, existing); return;
                }
                case RECONNECT: {
                    String recordId = preview.getTargetRecordId();
                    if (recordId == null) {
                        fail(listener, WorkspaceError.NOT_FOUND); return;
                    }
                    reconnectInternal(recordId, treeUri, false, listener);
                    return;
                }
                case REGISTER:
                    registerFromManifest(preview, treeUri, listener);
                    return;
                case CREATE:
                default:
                    importFreshFolder(preview, treeUri, listener);
                    return;
            }
        });
    }

    // ----------------------------------------------------------------- reconnect

    public void reconnectWorkspace(@NonNull String workspaceId, @NonNull String treeUri,
                                   @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> reconnectInternal(workspaceId, treeUri, false, listener));
    }

    /**
     * Reconnects a record to a picked folder. A folder without {@code .nxworkspace.json} is
     * only attached when {@code allowUnmarkedFolder} is true, which the UI sets after an
     * explicit confirmation; existing files are never deleted or rewritten during reconnect.
     */
    public void reconnectWorkspace(@NonNull String workspaceId, @NonNull String treeUri,
                                   boolean allowUnmarkedFolder,
                                   @NonNull Listener<WorkspaceRecord> listener) {
        work(listener,
                () -> reconnectInternal(workspaceId, treeUri, allowUnmarkedFolder, listener));
    }

    private void reconnectInternal(@NonNull String workspaceId, @NonNull String treeUri,
                                   boolean allowUnmarkedFolder,
                                   @NonNull Listener<WorkspaceRecord> listener) {
        WorkspaceRecord record = repository.getById(workspaceId);
        if (record == null) {
            fail(listener, WorkspaceError.NOT_FOUND); return;
        }
        if (!ensurePermission(treeUri)) {
            fail(listener, WorkspaceError.PERMISSION_DENIED); return;
        }
        TreeState tree = storage.checkTree(treeUri);
        if (tree == TreeState.NO_PERMISSION && ensurePermission(treeUri)) {
            tree = storage.checkTree(treeUri);
        }
        if (tree == TreeState.NO_PERMISSION) {
            fail(listener, WorkspaceError.PERMISSION_DENIED); return;
        }
        if (tree != TreeState.OK) {
            fail(listener, WorkspaceError.STORAGE_FAILURE); return;
        }

        // Never attach a folder that is already registered to another workspace.
        WorkspaceRecord registered = repository.getByRootUri(treeUri);
        if (registered != null && !workspaceId.equals(registered.getId())) {
            fail(listener, WorkspaceError.DIFFERENT_WORKSPACE); return;
        }

        String json = storage.readFile(treeUri, WorkspaceManifest.FILE_NAME);
        String manifestRoot = null;
        if (json != null) {
            WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
            if (parsed.getStatus() == WorkspaceManifest.Status.UNSUPPORTED_SCHEMA) {
                fail(listener, WorkspaceError.UNSUPPORTED_SCHEMA); return;
            }
            if (parsed.isOk()) {
                if (!workspaceId.equals(parsed.getManifest().getId())) {
                    fail(listener, WorkspaceError.DIFFERENT_WORKSPACE); return;
                }
                manifestRoot = parsed.getManifest().getRootUri();
            } else {
                // Damaged metadata keeps its identity if it still declares one, and is never
                // rewritten here; repairMetadata() is the explicit, backed-up path for that.
                String declaredId = WorkspaceManifest.peekWorkspaceId(json);
                if (declaredId != null && !workspaceId.equals(declaredId)) {
                    fail(listener, WorkspaceError.DIFFERENT_WORKSPACE); return;
                }
                fail(listener, WorkspaceError.INVALID_MANIFEST); return;
            }
        } else if (storage.fileExists(treeUri, WorkspaceManifest.FILE_NAME)) {
            // Present but unreadable: a provider failure, never an unmarked folder.
            fail(listener, WorkspaceError.STORAGE_FAILURE); return;
        } else if (!allowUnmarkedFolder) {
            fail(listener, WorkspaceError.UNMARKED_FOLDER); return;
        }

        long now = timeSource.now();
        if (json != null) {
            if (!treeUri.equals(manifestRoot)) {
                String rewritten = WorkspaceManifest.rewriteLocation(json, treeUri, now);
                if (rewritten == null
                        || !storage.writeFileAtomic(treeUri, WorkspaceManifest.FILE_NAME,
                        rewritten)) {
                    fail(listener, WorkspaceError.STORAGE_FAILURE); return;
                }
            }
        } else {
            WorkspaceManifest manifest = WorkspaceManifest.create(
                    record.getId(), record.getNumber(), record.getName(),
                    record.getDescription(),
                    record.getType() == null ? WorkspaceRecord.TYPE_WEBSITE : record.getType(),
                    treeUri, record.getPluginId(), record.getPluginVersion(),
                    record.getConfiguration(), record.getSettings(),
                    record.getCreatedAt(), now);
            if (!storage.writeFileAtomic(treeUri, WorkspaceManifest.FILE_NAME,
                    manifest.toJson())) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }
        }

        WorkspaceRecord updated = record.buildUpon()
                .rootUri(treeUri)
                .status(WorkspaceStatus.READY)
                .lastVerifiedAt(now)
                .modifiedAt(now)
                .build();
        try {
            repository.update(updated);
        } catch (RuntimeException e) {
            fail(listener, WorkspaceError.UNKNOWN); return;
        }
        deliverSuccess(listener, updated);
    }

    // ----------------------------------------------------------------- reconcile

    /**
     * Verifies every registered workspace against its physical root and persisted permission,
     * then rebuilds registry records for workspace folders found inside the granted storage
     * tree that are not registered yet (the state after an uninstall wipes the app-private
     * registry while the folders survive in shared storage). Records without a rootUri are
     * skipped (registry-only records). Never blocks the caller.
     */
    public void reconcile() {
        work(null, () -> {
            for (WorkspaceRecord record : repository.getAll()) {
                reconcileOne(record);
            }
            discoverAndRegister();
        });
    }

    /**
     * Registers workspace folders found in the granted storage tree that carry a valid
     * {@code .nxworkspace.json} but have no registry record. Strictly additive: existing
     * records are never modified or replaced, folders without metadata are never registered,
     * and no file is ever created or rewritten — discovery only reads.
     *
     * <p>Identity comes from the surviving manifest, so a workspace keeps its original id,
     * number, name, type and settings across a reinstall; only a colliding workspace number
     * is re-allocated, because the registry owns numbering.
     */
    private void discoverAndRegister() {
        String storageTree = storageRootSource.getStorageTree();
        if (storageTree == null || storageTree.isEmpty()) {
            return;
        }
        if (!ensurePermission(storageTree)) {
            return;
        }
        List<WorkspaceDiscovery.Candidate> candidates =
                WorkspaceDiscovery.scan(storage, storageTree);
        if (candidates.isEmpty()) {
            return;
        }

        Set<String> knownIds = new HashSet<>();
        Set<String> knownRoots = new HashSet<>();
        for (WorkspaceRecord record : repository.getAll()) {
            knownIds.add(record.getId());
            String root = record.getRootUri();
            if (root != null && !root.isEmpty()) {
                knownRoots.add(WorkspaceDiscovery.normalizeUri(root));
            }
        }

        long now = timeSource.now();
        for (WorkspaceDiscovery.Candidate candidate : candidates) {
            WorkspaceManifest manifest = candidate.getManifest();
            String folderUri = candidate.getFolderUri();
            // Same manifest id or same folder (any URI spelling) already registered: the
            // registry stays the source of truth and is left untouched.
            if (knownIds.contains(manifest.getId())
                    || knownRoots.contains(WorkspaceDiscovery.normalizeUri(folderUri))) {
                continue;
            }
            int number = manifest.getNumber();
            if (repository.isNumberTaken(number)) {
                number = nextNumber();
            }
            long createdAt = manifest.getCreatedAt() > 0 ? manifest.getCreatedAt() : now;
            WorkspaceRecord record = new WorkspaceRecord(number, manifest.getId(),
                    manifest.getName(), manifest.getDescription(), manifest.getType(),
                    folderUri, createdAt, now, now, now, manifest.getConfiguration(),
                    manifest.getSettings(), manifest.getPluginId(), manifest.getPluginVersion(),
                    WorkspaceStatus.READY);
            try {
                repository.insert(record);
            } catch (RuntimeException e) {
                // One unusable record must not abort discovery of the remaining folders.
                continue;
            }
            knownIds.add(record.getId());
            knownRoots.add(WorkspaceDiscovery.normalizeUri(folderUri));
        }
    }

    private void reconcileOne(@NonNull WorkspaceRecord record) {
        String root = record.getRootUri();
        if (root == null || root.isEmpty()) {
            return;
        }
        WorkspaceStatus status = verifyWithPermission(record);
        long verifiedAt = timeSource.now();
        if (status != record.getStatus() || verifiedAt != record.getLastVerifiedAt()) {
            repository.update(record.buildUpon()
                    .status(status)
                    .lastVerifiedAt(verifiedAt)
                    .build());
        }
    }

    /**
     * Re-checks one workspace without touching its files. Unlike {@link #reconcile()} this
     * reports the outcome to the caller so a recovery action can explain what changed.
     */
    public void revalidateWorkspace(@NonNull String workspaceId,
                                    @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            WorkspaceRecord record = repository.getById(workspaceId);
            if (record == null) {
                fail(listener, WorkspaceError.NOT_FOUND); return;
            }
            WorkspaceStatus status = verifyWithPermission(record);
            long now = timeSource.now();
            WorkspaceRecord updated = record.buildUpon()
                    .status(status)
                    .lastVerifiedAt(now)
                    .build();
            try {
                repository.update(updated);
            } catch (RuntimeException e) {
                fail(listener, WorkspaceError.UNKNOWN); return;
            }
            deliverSuccess(listener, updated);
        });
    }

    // -------------------------------------------------------------- housekeeping

    /**
     * Deletes a workspace: physical folder first, then the registry record. The record is
     * never removed while its folder survives, so a failed folder delete surfaces as an
     * error instead of losing the workspace. A MISSING record has no folder left and is
     * simply unregistered.
     */
    public void deleteWorkspace(@NonNull String workspaceId,
                                @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            WorkspaceRecord record = repository.getById(workspaceId);
            if (record == null) {
                fail(listener, WorkspaceError.NOT_FOUND); return;
            }
            String root = record.getRootUri();
            boolean hasRoot = root != null && !root.isEmpty();
            boolean folderGone = record.getStatus() == WorkspaceStatus.MISSING;
            if (hasRoot && !folderGone) {
                ensurePermission(root);
                if (!storage.deleteDirectory(root)) {
                    fail(listener, WorkspaceError.STORAGE_FAILURE); return;
                }
            }
            try {
                repository.delete(workspaceId);
            } catch (RuntimeException e) {
                fail(listener, WorkspaceError.UNKNOWN); return;
            }
            deliverSuccess(listener, record);
        });
    }

    /**
     * Explicitly repairs damaged {@code .nxworkspace.json} from the registry. The original
     * document is copied to a timestamped backup before the new manifest is written. Refuses
     * when the document belongs to another workspace, uses a newer schema, or cannot be read,
     * so a repair never guesses or silently overwrites recoverable information.
     */
    public void repairMetadata(@NonNull String workspaceId,
                               @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            WorkspaceRecord record = repository.getById(workspaceId);
            if (record == null) {
                fail(listener, WorkspaceError.NOT_FOUND); return;
            }
            String root = record.getRootUri();
            if (root == null || root.isEmpty()) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }
            if (!ensurePermission(root)) {
                fail(listener, WorkspaceError.PERMISSION_DENIED); return;
            }
            TreeState tree = storage.checkTree(root);
            if (tree == TreeState.NO_PERMISSION && ensurePermission(root)) {
                tree = storage.checkTree(root);
            }
            if (tree == TreeState.NO_PERMISSION) {
                fail(listener, WorkspaceError.PERMISSION_DENIED); return;
            }
            if (tree != TreeState.OK) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            String original = storage.readFile(root, WorkspaceManifest.FILE_NAME);
            if (original == null) {
                // Missing or unreadable metadata is never regenerated blindly.
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }
            WorkspaceManifest.Result parsed = WorkspaceManifest.parse(original);
            if (parsed.getStatus() == WorkspaceManifest.Status.UNSUPPORTED_SCHEMA) {
                fail(listener, WorkspaceError.UNSUPPORTED_SCHEMA); return;
            }
            String declaredId = WorkspaceManifest.peekWorkspaceId(original);
            if (declaredId != null && !workspaceId.equals(declaredId)) {
                fail(listener, WorkspaceError.DIFFERENT_WORKSPACE); return;
            }
            if (parsed.isOk() && !workspaceId.equals(parsed.getManifest().getId())) {
                fail(listener, WorkspaceError.DIFFERENT_WORKSPACE); return;
            }

            long now = timeSource.now();
            String backupName = nextBackupName(root, now);
            if (!storage.writeFileAtomic(root, backupName, original)) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            WorkspaceManifest manifest = WorkspaceManifest.create(
                    record.getId(), record.getNumber(), record.getName(),
                    record.getDescription(),
                    record.getType() == null ? WorkspaceRecord.TYPE_WEBSITE : record.getType(),
                    root, record.getPluginId(), record.getPluginVersion(),
                    record.getConfiguration(), record.getSettings(),
                    record.getCreatedAt(), now);
            if (!storage.writeFileAtomic(root, WorkspaceManifest.FILE_NAME,
                    manifest.toJson())) {
                fail(listener, WorkspaceError.STORAGE_FAILURE); return;
            }

            WorkspaceRecord updated = record.buildUpon()
                    .status(WorkspaceStatus.READY)
                    .lastVerifiedAt(now)
                    .modifiedAt(now)
                    .build();
            try {
                repository.update(updated);
            } catch (RuntimeException e) {
                fail(listener, WorkspaceError.UNKNOWN); return;
            }
            deliverSuccess(listener, updated);
        });
    }

    /**
     * Removes only the registry entry. The workspace folder and every file inside it are left
     * untouched; this is the recovery-safe alternative to {@link #deleteWorkspace(String,
     * Listener)}.
     */
    public void removeWorkspaceRecord(@NonNull String workspaceId,
                                      @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            WorkspaceRecord record = repository.getById(workspaceId);
            if (record == null) {
                fail(listener, WorkspaceError.NOT_FOUND); return;
            }
            try {
                repository.delete(workspaceId);
            } catch (RuntimeException e) {
                fail(listener, WorkspaceError.UNKNOWN); return;
            }
            deliverSuccess(listener, record);
        });
    }

    /**
     * Persists edits made in Project Settings (name, description, type, configuration,
     * settings). Identity fields of the stored record are preserved. The manifest is
     * rewritten when the workspace folder is currently readable; otherwise the registry is
     * updated alone and the manifest regenerates on the next reconnect.
     */
    public void updateWorkspace(@NonNull WorkspaceRecord desired,
                                @NonNull Listener<WorkspaceRecord> listener) {
        work(listener, () -> {
            String name = desired.getName() == null ? "" : desired.getName().trim();
            if (name.isEmpty()) {
                fail(listener, WorkspaceError.INVALID_NAME); return;
            }
            WorkspaceRecord existing = repository.getById(desired.getId());
            if (existing == null) {
                fail(listener, WorkspaceError.NOT_FOUND); return;
            }
            String type = desired.getType() == null || desired.getType().trim().isEmpty()
                    ? existing.getType() : desired.getType();
            String pluginId = existing.getPluginId();
            String pluginVersion = existing.getPluginVersion();
            if (type != null && !type.equals(existing.getType())) {
                PluginIdentityResolver.PluginIdentity identity = identityFor(type);
                pluginId = identity.getPluginId();
                pluginVersion = identity.getPluginVersion();
            }
            String description = desired.getDescription() == null
                    ? null : desired.getDescription().trim();
            long now = timeSource.now();
            WorkspaceRecord updated = existing.buildUpon()
                    .name(name)
                    .description(description)
                    .type(type)
                    .configuration(desired.getConfiguration())
                    .settings(desired.getSettings())
                    .pluginId(pluginId)
                    .pluginVersion(pluginVersion)
                    .modifiedAt(now)
                    .build();

            String root = existing.getRootUri();
            if (root != null && !root.isEmpty() && storage.checkTree(root) == TreeState.OK
                    && canRewriteManifest(existing, root)) {
                WorkspaceManifest manifest = WorkspaceManifest.create(
                        existing.getId(), existing.getNumber(), updated.getName(),
                        updated.getDescription(),
                        updated.getType() == null ? WorkspaceRecord.TYPE_WEBSITE
                                : updated.getType(),
                        root, updated.getPluginId(), updated.getPluginVersion(),
                        updated.getConfiguration(), updated.getSettings(),
                        existing.getCreatedAt(), now);
                if (!storage.writeFileAtomic(root, WorkspaceManifest.FILE_NAME,
                        manifest.toJson())) {
                    fail(listener, WorkspaceError.STORAGE_FAILURE); return;
                }
            }
            try {
                repository.update(updated);
            } catch (RuntimeException e) {
                fail(listener, WorkspaceError.UNKNOWN); return;
            }
            deliverSuccess(listener, updated);
        });
    }

    public void markOpened(@NonNull String workspaceId) {
        work(null, () -> {
            WorkspaceRecord record = repository.getById(workspaceId);
            if (record == null) {
                return;
            }
            long now = timeSource.now();
            if (record.getLastOpenedAt() != now) {
                repository.update(record.buildUpon().lastOpenedAt(now).build());
            }
        });
    }

    // ----------------------------------------------------------------- internals

    /**
     * Validates a picked folder and classifies what importing it would do. Returns null after
     * delivering an error to the listener.
     */
    @Nullable
    private ImportPreview inspectForImport(@NonNull String treeUri,
                                           @NonNull Listener<?> listener) {
        if (!ensurePermission(treeUri)) {
            fail(listener, WorkspaceError.PERMISSION_DENIED);
            return null;
        }
        TreeState tree = storage.checkTree(treeUri);
        if (tree == TreeState.NO_PERMISSION && ensurePermission(treeUri)) {
            tree = storage.checkTree(treeUri);
        }
        if (tree == TreeState.NO_PERMISSION) {
            fail(listener, WorkspaceError.PERMISSION_DENIED);
            return null;
        }
        if (tree != TreeState.OK) {
            fail(listener, WorkspaceError.STORAGE_FAILURE);
            return null;
        }

        String path = storage.describeTree(treeUri);
        String folderName = lastSegment(path);

        WorkspaceRecord registered = repository.getByRootUri(treeUri);
        if (registered != null) {
            return ImportPreview.of(ImportPreview.Mode.ALREADY_REGISTERED,
                    registered.getName(), path,
                    registered.getType() == null ? "" : registered.getType());
        }

        String json = storage.readFile(treeUri, WorkspaceManifest.FILE_NAME);
        if (json == null) {
            return ImportPreview.of(ImportPreview.Mode.CREATE, folderName, path,
                    inferProjectType(treeUri));
        }

        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
        if (parsed.getStatus() == WorkspaceManifest.Status.UNSUPPORTED_SCHEMA) {
            fail(listener, WorkspaceError.UNSUPPORTED_SCHEMA);
            return null;
        }
        if (!parsed.isOk()) {
            fail(listener, WorkspaceError.INVALID_MANIFEST);
            return null;
        }

        WorkspaceManifest manifest = parsed.getManifest();
        WorkspaceRecord byId = repository.getById(manifest.getId());
        if (byId != null) {
            return ImportPreview.withRecord(ImportPreview.Mode.RECONNECT,
                    byId.getName(), path,
                    byId.getType() == null ? manifest.getType() : byId.getType(),
                    byId.getId());
        }
        return ImportPreview.withManifest(ImportPreview.Mode.REGISTER,
                manifest.getName(), path, manifest.getType(), manifest);
    }

    private void registerFromManifest(@NonNull ImportPreview preview,
                                      @NonNull String treeUri,
                                      @NonNull Listener<WorkspaceRecord> listener) {
        WorkspaceManifest manifest = preview.getManifest();
        if (manifest == null) {
            fail(listener, WorkspaceError.INVALID_MANIFEST); return;
        }
        int number = manifest.getNumber();
        if (repository.isNumberTaken(number)) {
            number = nextNumber();
        }
        long now = timeSource.now();
        long createdAt = manifest.getCreatedAt() > 0 ? manifest.getCreatedAt() : now;
        WorkspaceRecord record = new WorkspaceRecord(number, manifest.getId(),
                manifest.getName(), manifest.getDescription(), manifest.getType(), treeUri,
                createdAt, now, now, now, manifest.getConfiguration(), manifest.getSettings(),
                manifest.getPluginId(), manifest.getPluginVersion(), WorkspaceStatus.READY);
        try {
            repository.insert(record);
        } catch (RuntimeException e) {
            fail(listener, WorkspaceError.UNKNOWN); return;
        }
        if (!treeUri.equals(manifest.getRootUri())) {
            // The folder was moved; the picked location is the truth. Best-effort sync.
            storage.writeFileAtomic(treeUri, WorkspaceManifest.FILE_NAME,
                    copyWithRootUri(manifest, treeUri, now).toJson());
        }
        deliverSuccess(listener, record);
    }

    private void importFreshFolder(@NonNull ImportPreview preview, @NonNull String treeUri,
                                   @NonNull Listener<WorkspaceRecord> listener) {
        String id = idGenerator.nextId();
        int number = nextNumber();
        long now = timeSource.now();
        String type = preview.getFolderType().isEmpty()
                ? WorkspaceRecord.TYPE_WEBSITE : preview.getFolderType();
        PluginIdentityResolver.PluginIdentity identity = identityFor(type);
        WorkspaceManifest manifest = WorkspaceManifest.create(
                id, number, preview.getFolderName(), "", type, treeUri,
                identity.getPluginId(), identity.getPluginVersion(), Collections.emptyMap(),
                Collections.emptyMap(), now, now);
        if (!storage.writeFileAtomic(treeUri, WorkspaceManifest.FILE_NAME, manifest.toJson())) {
            fail(listener, WorkspaceError.STORAGE_FAILURE); return;
        }
        WorkspaceRecord record = new WorkspaceRecord(number, id, preview.getFolderName(),
                "", type, treeUri, now, now, now, now,
                Collections.emptyMap(), Collections.emptyMap(),
                identity.getPluginId(), identity.getPluginVersion(), WorkspaceStatus.READY);
        try {
            repository.insert(record);
        } catch (RuntimeException e) {
            fail(listener, WorkspaceError.UNKNOWN); return;
        }
        deliverSuccess(listener, record);
    }

    @NonNull
    private WorkspaceStatus verify(@NonNull WorkspaceRecord record) {
        return verifyWithPermission(record);
    }

    /**
     * Classifies a record without modifying storage. Re-taking a persisted grant only works
     * when the platform still holds it; otherwise the record stays RECOVERABLE and the user
     * must reconnect explicitly.
     */
    @NonNull
    private WorkspaceStatus verifyWithPermission(@NonNull WorkspaceRecord record) {
        String root = record.getRootUri();
        if (root == null || root.isEmpty()) {
            return WorkspaceStatus.UNVERIFIED;
        }
        TreeState tree = storage.checkTree(root);
        if (tree == TreeState.NO_PERMISSION && storage.takePersistablePermission(root)) {
            tree = storage.checkTree(root);
        }
        WorkspaceManifest.Status manifestStatus = WorkspaceManifest.Status.MALFORMED;
        boolean idMatches = false;
        if (tree == TreeState.OK) {
            String json = storage.readFile(root, WorkspaceManifest.FILE_NAME);
            if (json == null && storage.fileExists(root, WorkspaceManifest.FILE_NAME)) {
                // Metadata exists but cannot be read right now; that is a provider failure,
                // not malformed content, so the record stays recoverable and untouched.
                return WorkspaceStatus.UNVERIFIED;
            }
            if (json != null) {
                WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
                manifestStatus = parsed.getStatus();
                idMatches = parsed.isOk()
                        && record.getId().equals(parsed.getManifest().getId());
            }
        }
        WorkspaceStatus status =
                WorkspaceReconciler.decide(true, tree, manifestStatus, idMatches);
        return status == null ? WorkspaceStatus.UNVERIFIED : status;
    }

    /**
     * A settings save may create a missing manifest, but it must never replace metadata that
     * is unreadable, damaged, or owned by another workspace. The registry still updates; the
     * explicit repair flow owns any rewrite of damaged metadata.
     */
    private boolean canRewriteManifest(@NonNull WorkspaceRecord record, @NonNull String root) {
        String json = storage.readFile(root, WorkspaceManifest.FILE_NAME);
        if (json == null) {
            return !storage.fileExists(root, WorkspaceManifest.FILE_NAME);
        }
        WorkspaceManifest.Result parsed = WorkspaceManifest.parse(json);
        return parsed.isOk() && record.getId().equals(parsed.getManifest().getId());
    }

    @NonNull
    private String nextBackupName(@NonNull String root, long now) {
        String base = ".nxworkspace.invalid-" + now;
        String candidate = base + ".json";
        int attempt = 1;
        while (storage.fileExists(root, candidate)) {
            attempt++;
            candidate = base + "-" + attempt + ".json";
        }
        return candidate;
    }

    @Nullable
    private String resolveStorageRoot(@NonNull String storageTree) {
        String label = storage.describeTree(storageTree);
        if (NX_CODE_DIRECTORY.equals(lastSegment(label))) {
            return storageTree;
        }
        return storage.getOrCreateDirectory(storageTree, NX_CODE_DIRECTORY);
    }

    private boolean ensurePermission(@NonNull String treeUri) {
        if (storage.hasPersistablePermission(treeUri)) {
            return true;
        }
        return storage.takePersistablePermission(treeUri);
    }

    private int nextNumber() {
        int number = repository.getMaxNumber() + 1;
        while (repository.isNumberTaken(number)) {
            number++;
        }
        return number;
    }

    @NonNull
    private static String lastSegment(@NonNull String path) {
        int slash = path.lastIndexOf('/');
        String segment = slash >= 0 ? path.substring(slash + 1) : path;
        return segment.isEmpty() ? path : segment;
    }

    @NonNull
    private String inferProjectType(@NonNull String treeUri) {
        if (storage.fileExists(treeUri, "build.gradle")
                || storage.fileExists(treeUri, "build.gradle.kts")
                || storage.fileExists(treeUri, "AndroidManifest.xml")) {
            return WorkspaceRecord.TYPE_ANDROID;
        }
        return WorkspaceRecord.TYPE_WEBSITE;
    }

    /**
     * Plugin identity for a type: the plugin layer wins; built-in types fall back to the
     * matching core plugin, and unknown types are honestly left without a provider.
     */
    @NonNull
    private PluginIdentityResolver.PluginIdentity identityFor(@NonNull String type) {
        PluginIdentityResolver.PluginIdentity resolved = pluginIdentityResolver.resolve(type);
        if (resolved != null) {
            return resolved;
        }
        String builtin = builtinPluginIdFor(type);
        return new PluginIdentityResolver.PluginIdentity(builtin,
                builtin == null ? null : PLUGIN_VERSION);
    }

    @Nullable
    private static String builtinPluginIdFor(@NonNull String type) {
        if (WorkspaceRecord.TYPE_ANDROID.equals(type)) {
            return "builtin.android";
        }
        if (WorkspaceRecord.TYPE_BLANK.equals(type)) {
            return "builtin.blank";
        }
        if (WorkspaceRecord.TYPE_NODEJS.equals(type)) {
            return "builtin.nodejs";
        }
        if (WorkspaceRecord.TYPE_PYTHON.equals(type)) {
            return "builtin.python";
        }
        if (WorkspaceRecord.TYPE_WEBSITE.equals(type)) {
            return "builtin.website";
        }
        return null;
    }

    @NonNull
    private static WorkspaceManifest copyWithRootUri(@NonNull WorkspaceManifest source,
                                                     @NonNull String rootUri, long now) {
        return WorkspaceManifest.create(source.getId(), source.getNumber(), source.getName(),
                source.getDescription(), source.getType(), rootUri, source.getPluginId(),
                source.getPluginVersion(), source.getConfiguration(), source.getSettings(),
                source.getCreatedAt(), now);
    }

    private <T> void work(@NonNull Listener<T> fallbackListener, @NonNull Runnable runnable) {
        workExecutor.execute(() -> {
            try {
                runnable.run();
            } catch (RuntimeException e) {
                // Never surface stack traces or raw exceptions to users.
                if (fallbackListener != null) {
                    fail(fallbackListener, WorkspaceError.UNKNOWN);
                }
            }
        });
    }

    private <T> void deliverSuccess(@NonNull Listener<T> listener, @NonNull T result) {
        callbackExecutor.execute(() -> listener.onSuccess(result));
    }

    private <T> void fail(@NonNull Listener<T> listener, @NonNull WorkspaceError error) {
        callbackExecutor.execute(() -> listener.onError(error));
    }
}
