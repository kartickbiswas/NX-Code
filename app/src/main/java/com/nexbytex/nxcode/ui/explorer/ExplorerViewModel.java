package com.nexbytex.nxcode.ui.explorer;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspacePathResolver;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Workspace-scoped file explorer: lists folders and files through the storage abstraction,
 * navigates into sub-folders, and creates, renames, deletes, copies and moves entries off
 * the main thread. Every operation is confined to the resolved workspace root, the
 * workspace manifest {@code .nxworkspace.json} is protected from file operations, and a
 * missing/revoked workspace root surfaces as an error state instead of a crash. Failures
 * surface as toast messages through {@link #getMessageEvent()}; stale listings from
 * superseded loads are dropped rather than shown.
 *
 * <p>The registry is observed with {@code observeForever} so the listing also loads when the
 * workspace id arrives after the first registry emission; the observer is removed in
 * {@link #onCleared()}.
 */
public class ExplorerViewModel extends AndroidViewModel {

    private final WorkspaceRepository repository;
    private final LiveData<List<WorkspaceRecord>> registry;
    private final SafWorkspaceStorage storage;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    /** Keeps path-stack reads on the main thread when background ops finish. */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final MutableLiveData<List<WorkspaceStorage.Child>> items =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<String> messageEvent = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<String> error = new MutableLiveData<>(null);
    private final MutableLiveData<String> currentPath = new MutableLiveData<>("");
    /** Resolved identity of the listed folder, shared with the editor for Save As. */
    private final MutableLiveData<CurrentFolder> currentFolder = new MutableLiveData<>(null);
    /** One-shot file-open request consumed by the fragment; null when nothing is pending. */
    private final MutableLiveData<OpenedFile> openFileEvent = new MutableLiveData<>(null);

    private String workspaceId = "";
    @Nullable
    private List<WorkspaceRecord> lastRecords;
    @Nullable
    private String rootUri;

    /** Path segments below the workspace root; empty means the root itself. */
    private final Deque<String> pathStack = new ArrayDeque<>();

    /**
     * Resolved identity of the folder the background load is showing: the exact root and
     * path it was resolved for, plus the provider URI from storage. Main-thread
     * operations read this cache instead of querying the provider; it is refreshed on
     * every load and never reused for a different root or path.
     */
    @Nullable
    private volatile ResolvedFolder resolvedFolder;

    /** Staged copy/move source; operations always run inside this workspace's root. */
    @Nullable
    private String pendingName;
    private boolean pendingCopy;
    /** Folder the staged copy/move started in; the paste can target any other folder. */
    @Nullable
    private String stagedSourceParent;

    /** Bumped on every load so stale async results are dropped instead of shown. */
    private final java.util.concurrent.atomic.AtomicInteger loadGeneration =
            new java.util.concurrent.atomic.AtomicInteger();

    private final androidx.lifecycle.Observer<List<WorkspaceRecord>> registryObserver =
            this::onRecords;

    public ExplorerViewModel(@NonNull Application application) {
        super(application);
        this.repository = ((NxCodeApplication) application).getWorkspaceRepository();
        this.storage = new SafWorkspaceStorage(application);
        this.registry = repository.observeWorkspaces();
        this.registry.observeForever(registryObserver);
    }

    /** Selects the workspace to browse. Empty ids show no files. */
    public void init(@NonNull String id) {
        if (!workspaceId.equals(id)) {
            workspaceId = id;
            pathStack.clear();
            resolvedFolder = null;
            currentPath.setValue("");
            currentFolder.setValue(null);
            if (lastRecords != null) {
                resolve();
            }
        }
    }

    @NonNull
    public LiveData<List<WorkspaceStorage.Child>> getItems() {
        return items;
    }

    /** True while a directory listing is being loaded in the background. */
    @NonNull
    public LiveData<Boolean> getLoading() {
        return loading;
    }

    /** Non-null when the current folder could not be read (revoked permission, missing). */
    @NonNull
    public LiveData<String> getError() {
        return error;
    }

    /** Path of the current folder below the workspace root ("" = root). */
    @NonNull
    public LiveData<String> getCurrentPath() {
        return currentPath;
    }

    /**
     * Folder currently listed, including the provider URI the editor needs to create a
     * file there. Null until the first load resolves; a context with a null URI means the
     * folder is known but unavailable.
     */
    @NonNull
    public LiveData<CurrentFolder> getCurrentFolder() {
        return currentFolder;
    }

    /** True when the explorer is deeper than the workspace root. */
    public boolean canNavigateUp() {
        return !pathStack.isEmpty();
    }

    /** Moves one folder up; no-op at the workspace root. */
    public void navigateUp() {
        if (pathStack.isEmpty()) {
            return;
        }
        pathStack.removeLast();
        load();
    }

    /** Refreshes the current folder listing (also used by pull-to-refresh style actions). */
    public void refresh() {
        load();
    }

    /** One-shot user-facing message (toast); clear after consuming. */
    @NonNull
    public LiveData<String> getMessageEvent() {
        return messageEvent;
    }

    public void clearMessageEvent() {
        if (messageEvent.getValue() != null) {
            messageEvent.setValue(null);
        }
    }

    /** Navigates into a folder, or reports an open-file event for a file. */
    public void openChild(@NonNull WorkspaceStorage.Child child) {
        if (child.isDirectory()) {
            pathStack.addLast(child.getName());
            load();
        } else {
            String parent = currentDirectoryUri();
            if (parent == null) {
                messageEvent.setValue(getApplication().getString(R.string.toast_op_failed));
                return;
            }
            openFileEvent.setValue(new OpenedFile(
                    workspaceId, parent, child.getName()));
        }
    }

    /**
     * A file the user asked to open. Carries the directory URI the file was listed in,
     * which is the only stable handle for reading and writing it through storage.
     */
    @NonNull
    public LiveData<OpenedFile> getOpenFileEvent() {
        return openFileEvent;
    }

    public void clearOpenFileEvent() {
        if (openFileEvent.getValue() != null) {
            openFileEvent.setValue(null);
        }
    }

    /**
     * Immutable identity of the listed folder. The URI always comes from the provider;
     * it is null when the folder is known but cannot be resolved.
     */
    public static final class CurrentFolder {
        private final String workspaceId;
        @Nullable
        private final String uri;
        private final String path;

        public CurrentFolder(@NonNull String workspaceId, @Nullable String uri,
                             @NonNull String path) {
            this.workspaceId = workspaceId;
            this.uri = uri == null || uri.isEmpty() ? null : uri;
            this.path = path;
        }

        @NonNull
        public String getWorkspaceId() {
            return workspaceId;
        }

        @Nullable
        public String getUri() {
            return uri;
        }

        /** Path below the workspace root; empty means the root itself. */
        @NonNull
        public String getPath() {
            return path;
        }
    }

    /** Immutable request to open one file in the editor. */
    public static final class OpenedFile {
        private final String workspaceId;
        private final String parentTreeUri;
        private final String fileName;

        public OpenedFile(@NonNull String workspaceId, @NonNull String parentTreeUri,
                          @NonNull String fileName) {
            this.workspaceId = workspaceId;
            this.parentTreeUri = parentTreeUri;
            this.fileName = fileName;
        }

        @NonNull
        public String getWorkspaceId() {
            return workspaceId;
        }

        @NonNull
        public String getParentTreeUri() {
            return parentTreeUri;
        }

        @NonNull
        public String getFileName() {
            return fileName;
        }
    }

    /** Names currently listed in the folder (used for dialog validation). */
    @NonNull
    public Set<String> existingNames() {
        List<WorkspaceStorage.Child> current = items.getValue();
        if (current == null) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<>();
        for (WorkspaceStorage.Child child : current) {
            names.add(child.getName());
        }
        return names;
    }

    public void createFile(@NonNull String name) {
        create(name, false);
    }

    public void createFolder(@NonNull String name) {
        create(name, true);
    }

    public void rename(@NonNull String currentName, @NonNull String newName) {
        String parent = currentDirectoryUri();
        if (parent == null) {
            messageEvent.setValue(getApplication().getString(R.string.toast_op_failed));
            return;
        }
        if (WorkspaceManifest.FILE_NAME.equals(currentName)) {
            messageEvent.setValue(
                    getApplication().getString(R.string.explorer_error_protected));
            return;
        }
        executor.execute(() -> {
            List<WorkspaceStorage.Child> children = storage.listChildren(parent);
            FileNameValidator.Result check =
                    FileNameValidator.validate(newName, namesOf(children), currentName);
            if (check != FileNameValidator.Result.OK) {
                messageEvent.postValue(getApplication()
                        .getString(FileNameValidator.messageFor(check)));
                return;
            }
            if (storage.renameDocument(parent, currentName, newName) == null) {
                messageEvent.postValue(
                        getApplication().getString(R.string.toast_rename_failed));
                return;
            }
            messageEvent.postValue(getApplication()
                    .getString(R.string.toast_renamed, currentName, newName));
            mainHandler.post(this::load);
        });
    }

    public void delete(@NonNull String name, boolean directory) {
        String parent = currentDirectoryUri();
        if (parent == null) {
            messageEvent.setValue(getApplication().getString(R.string.toast_op_failed));
            return;
        }
        if (WorkspaceManifest.FILE_NAME.equals(name)) {
            messageEvent.setValue(
                    getApplication().getString(R.string.explorer_error_protected));
            return;
        }
        executor.execute(() -> {
            boolean ok;
            if (directory) {
                // A folder's own tree URI must come from the provider; appending its
                // name to the parent URI yields a URI no provider can resolve.
                String directoryUri = storage.resolveChildDirectory(parent, name);
                ok = directoryUri != null && storage.deleteDirectory(directoryUri);
            } else {
                ok = storage.deleteFile(parent, name);
            }
            if (!ok) {
                messageEvent.postValue(
                        getApplication().getString(R.string.toast_delete_failed));
                return;
            }
            messageEvent.postValue(getApplication()
                    .getString(R.string.toast_deleted, name));
            mainHandler.post(this::load);
        });
    }

    public void copy(@NonNull String name) {
        beginPaste(name, true);
    }

    public void move(@NonNull String name) {
        beginPaste(name, false);
    }

    /** Completes a copy/move staged by {@link #copy} or {@link #move}. */
    public void paste() {
        String sourceParent = stagedSourceParent;
        String stagedName = pendingName;
        boolean stagedCopy = pendingCopy;
        pendingName = null;
        stagedSourceParent = null;
        String targetParent = currentDirectoryUri();
        if (sourceParent == null || stagedName == null || targetParent == null) {
            return;
        }
        if (sourceParent.equals(targetParent)) {
            messageEvent.setValue(getApplication()
                    .getString(R.string.explorer_error_paste_same_folder));
            return;
        }
        executor.execute(() -> {
            if (stagedCopy) {
                if (storage.copyChild(sourceParent, stagedName, targetParent) == null) {
                    messageEvent.postValue(
                            getApplication().getString(R.string.toast_op_failed));
                    return;
                }
                messageEvent.postValue(getApplication()
                        .getString(R.string.toast_copied, stagedName));
            } else {
                if (storage.moveChild(sourceParent, stagedName, targetParent) == null) {
                    messageEvent.postValue(
                            getApplication().getString(R.string.toast_op_failed));
                    return;
                }
                messageEvent.postValue(getApplication()
                        .getString(R.string.toast_moved, stagedName));
            }
            // Reload on the main thread, like every other mutation path: load() snapshots
            // pathStack on the caller's thread and must not race the main-thread navigation.
            mainHandler.post(this::load);
        });
    }

    /** Forgets a staged copy/move (user cancelled the paste). */
    public void cancelPaste() {
        pendingName = null;
        stagedSourceParent = null;
    }

    /** True when a copy/move is staged and waiting for a destination folder. */
    public boolean hasPendingPaste() {
        return pendingName != null;
    }

    /** Staged copy/move source name, or null when nothing is staged. */
    @Nullable
    public String getPendingPasteName() {
        return pendingName;
    }

    public boolean isPendingCopy() {
        return pendingCopy;
    }

    private void beginPaste(@NonNull String name, boolean copy) {
        if (currentDirectoryUri() == null) {
            messageEvent.setValue(getApplication().getString(R.string.toast_op_failed));
            return;
        }
        if (WorkspaceManifest.FILE_NAME.equals(name)) {
            messageEvent.setValue(
                    getApplication().getString(R.string.explorer_error_protected));
            return;
        }
        pendingName = name;
        pendingCopy = copy;
        stagedSourceParent = currentDirectoryUri();
        messageEvent.setValue(getApplication().getString(
                copy ? R.string.toast_copy_pending : R.string.toast_move_pending, name));
    }

    private void create(@NonNull String name, boolean directory) {
        String parent = currentDirectoryUri();
        if (parent == null) {
            messageEvent.setValue(getApplication().getString(R.string.toast_create_failed));
            return;
        }
        executor.execute(() -> {
            WorkspaceEntryCreator.Result result = directory
                    ? WorkspaceEntryCreator.createFolder(storage, parent, name)
                    : WorkspaceEntryCreator.createFile(storage, parent, name, "");
            if (!result.isCreated()) {
                messageEvent.postValue(
                        getApplication().getString(result.getMessageRes()));
                return;
            }
            messageEvent.postValue(getApplication()
                    .getString(R.string.toast_file_created, name.trim()));
            mainHandler.post(this::load);
        });
    }

    /** Guards the workspace manifest so file ops cannot corrupt workspace identity. */

    /**
     * Tree URI of the folder currently listed, or null when the workspace has no root or
     * the listed folder has not resolved yet (each load resolves it in the background).
     * Every operation is confined to this workspace's root, so a stale id can never
     * touch another workspace.
     */
    @Nullable
    private String currentDirectoryUri() {
        String root = rootUri;
        if (root == null || root.isEmpty()) {
            return null;
        }
        if (pathStack.isEmpty()) {
            return root;
        }
        ResolvedFolder resolved = resolvedFolder;
        // Only the exact root + path the cache was resolved for may be used; any other
        // combination would operate on the wrong directory.
        if (resolved == null
                || !resolved.root.equals(root)
                || !resolved.path.equals(pathOf())) {
            return null;
        }
        return resolved.uri;
    }

    private void onRecords(@Nullable List<WorkspaceRecord> records) {
        lastRecords = records;
        resolve();
    }

    private void resolve() {
        WorkspaceRecord match = null;
        if (lastRecords != null && !workspaceId.isEmpty()) {
            for (WorkspaceRecord candidate : lastRecords) {
                if (workspaceId.equals(candidate.getId())) {
                    match = candidate;
                    break;
                }
            }
        }
        String nextRoot = match == null ? null : match.getRootUri();
        // Registry emissions also fire for unrelated record updates (rename, last-opened).
        // Only a different root invalidates the path the user navigated to, so routine
        // emissions no longer kick the explorer back to the workspace root.
        if (!Objects.equals(rootUri, nextRoot)) {
            rootUri = nextRoot;
            pathStack.clear();
            resolvedFolder = null;
            currentPath.setValue("");
            currentFolder.setValue(null);
        }
        load();
    }

    private void load() {
        // Snapshotted on the caller's thread: the background task must not read the
        // live stack the main thread keeps mutating between loads.
        List<String> path = new ArrayList<>(pathStack);
        String pathText = pathOf(path);
        String root = rootUri == null ? "" : rootUri;
        String loadWorkspaceId = workspaceId;
        int generation = loadGeneration.incrementAndGet();
        loading.postValue(true);
        error.postValue(null);
        executor.execute(() -> {
            // Child folders resolve through the provider: a name appended to a parent
            // URI is not a valid SAF URI, so the walk runs against storage instead of
            // string concatenation (which made every sub-folder look unreadable).
            String uri = root.isEmpty() ? null
                    : WorkspacePathResolver.resolve(storage, root, path);
            if (generation != loadGeneration.get()) {
                return;
            }
            if (!root.isEmpty() && uri == null) {
                // A folder in the path vanished (renamed or deleted outside the app).
                // Publish it as unavailable so Save As refuses instead of writing to root.
                resolvedFolder = null;
                currentFolder.postValue(new CurrentFolder(loadWorkspaceId, null, pathText));
                error.postValue(getApplication().getString(R.string.explorer_error_unreadable));
                loading.postValue(false);
                return;
            }
            if (uri == null) {
                // No workspace root: there is no folder to share with the editor.
                currentFolder.postValue(null);
            }
            resolvedFolder = uri == null ? null : new ResolvedFolder(root, pathText, uri);
            List<WorkspaceStorage.Child> children = listChildren(uri, generation);
            if (children == null || generation != loadGeneration.get()) {
                if (generation == loadGeneration.get() && uri != null) {
                    // Path resolution passed but the provider refused the listing (for
                    // example revoked access); the editor must not save into it.
                    currentFolder.postValue(new CurrentFolder(loadWorkspaceId, null, pathText));
                }
                return;
            }
            currentPath.postValue(pathText);
            if (uri != null) {
                currentFolder.postValue(new CurrentFolder(loadWorkspaceId, uri, pathText));
            }
            items.postValue(children);
            loading.postValue(false);
        });
    }

    @NonNull
    private String pathOf() {
        return pathOf(new ArrayList<>(pathStack));
    }

    @NonNull
    private static String pathOf(@NonNull List<String> path) {
        StringBuilder builder = new StringBuilder();
        for (String segment : path) {
            if (builder.length() > 0) {
                builder.append('/');
            }
            builder.append(segment);
        }
        return builder.toString();
    }

    /** Sorted listing, or null when the load was superseded or the folder is unreadable. */
    @Nullable
    private List<WorkspaceStorage.Child> listChildren(@Nullable String uri, int generation) {
        if (uri == null || uri.isEmpty()) {
            return Collections.emptyList();
        }
        if (storage.checkTree(uri) != TreeState.OK) {
            if (generation == loadGeneration.get()) {
                error.postValue(getApplication().getString(R.string.explorer_error_unreadable));
            }
            return null;
        }
        List<WorkspaceStorage.Child> children =
                new ArrayList<>(storage.listChildren(uri));
        Collections.sort(children, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });
        return children;
    }

    @NonNull
    private static Set<String> namesOf(@NonNull List<WorkspaceStorage.Child> children) {
        Set<String> names = new LinkedHashSet<>();
        for (WorkspaceStorage.Child child : children) {
            names.add(child.getName());
        }
        return names;
    }

    @Override
    protected void onCleared() {
        registry.removeObserver(registryObserver);
        executor.shutdownNow();
    }

    /** A folder's resolved identity: valid only for the exact root and path it lists. */
    private static final class ResolvedFolder {
        final String root;
        final String path;
        @NonNull
        final String uri;

        ResolvedFolder(@NonNull String root, @NonNull String path, @NonNull String uri) {
            this.root = root;
            this.path = path;
            this.uri = uri;
        }
    }
}
