package com.nexbytex.nxcode.ui.settings;

import android.app.Application;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.backup.BackupDocumentReader;
import com.nexbytex.nxcode.data.backup.BackupManifest;
import com.nexbytex.nxcode.data.backup.BackupPrefs;
import com.nexbytex.nxcode.data.backup.BackupService;
import com.nexbytex.nxcode.data.backup.BackupWriter;
import com.nexbytex.nxcode.data.backup.EditorStateSource;
import com.nexbytex.nxcode.data.backup.RestorePlanner;
import com.nexbytex.nxcode.data.backup.RestoreService;
import com.nexbytex.nxcode.data.storage.StorageLocationStatus;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.SystemTimeSource;
import com.nexbytex.nxcode.data.workspace.UuidWorkspaceIdGenerator;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.ui.common.StorageAccess;
import com.nexbytex.nxcode.ui.editor.FileBackupEditorStateSource;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs backup/restore off the main thread and exposes a single explicit UI state. All file
 * and registry work happens on one background executor so a restore cannot interleave with
 * another restore or a backup.
 */
public final class StorageBackupViewModel extends AndroidViewModel {

    private final WorkspaceRepository repository;
    private final WorkspaceStorage storage;
    private final WorkspaceManager workspaceManager;
    private final EditorStateSource editorState;
    private final ExecutorService worker;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<StorageBackupUiState> state =
            new MutableLiveData<>(StorageBackupUiState.idle());
    private final MutableLiveData<StorageLocationUiState> locationState =
            new MutableLiveData<>(StorageLocationUiState.loading());

    private volatile BackupManifest pendingManifest;

    public StorageBackupViewModel(@NonNull Application application) {
        super(application);
        NxCodeApplication app = (NxCodeApplication) application;
        repository = app.getWorkspaceRepository();
        storage = app.getWorkspaceStorage();
        workspaceManager = app.getWorkspaceManager();
        editorState = new FileBackupEditorStateSource(app);
        worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nx-backup");
            thread.setDaemon(true);
            return thread;
        });
    }

    @NonNull
    public LiveData<StorageBackupUiState> getState() {
        return state;
    }

    @NonNull
    public LiveData<StorageLocationUiState> getLocationState() {
        return locationState;
    }

    /** Resolves the configured storage root and its SAF state off the main thread. */
    public void refreshLocation() {
        locationState.setValue(StorageLocationUiState.loading());
        Application application = getApplication();
        worker.execute(() -> {
            String tree = StoragePrefs.getStorageTree(application);
            if (tree == null || tree.trim().isEmpty()) {
                locationState.postValue(StorageLocationUiState.of(
                        StorageLocationStatus.State.NOT_SET, null));
                return;
            }
            TreeState treeState = storage.checkTree(tree);
            String path;
            try {
                path = storage.describeTree(tree);
            } catch (RuntimeException e) {
                path = tree;
            }
            locationState.postValue(StorageLocationUiState.of(
                    StorageLocationStatus.resolve(tree, treeState), path));
        });
    }

    /** Captures the registry and writes a backup into the picked SAF folder. */
    public void backup(@NonNull Uri destination) {
        if (isWorking()) {
            return;
        }
        state.setValue(StorageBackupUiState.backingUp());
        Application application = getApplication();
        worker.execute(() -> {
            if (!StorageAccess.takePersistable(application, destination)) {
                state.postValue(StorageBackupUiState.backupError(
                        BackupWriter.Status.NO_PERMISSION));
                return;
            }
            BackupPrefs.setDestination(application, destination.toString());
            try {
                AppSettingsBackup settingsBackup = AppSettingsBackup.capture(
                        AppSettings.persisted(application),
                        ThemePrefs.getThemeMode(application));
                BackupManifest manifest = new BackupService(repository, storage,
                        editorState, new SystemTimeSource(), settingsBackup)
                        .createBackup(appVersion());
                BackupWriter.Result result = new BackupWriter(storage)
                        .write(destination.toString(), manifest);
                if (result.isOk()) {
                    BackupPrefs.recordBackup(application, result.getFileName(),
                            manifest.getCreatedAt(), manifest.getWorkspaceCount());
                    state.postValue(StorageBackupUiState.backupDone(result, manifest));
                } else {
                    state.postValue(StorageBackupUiState.backupError(result.getStatus()));
                }
            } catch (RuntimeException e) {
                state.postValue(StorageBackupUiState.backupError(
                        BackupWriter.Status.UNAVAILABLE));
            }
        });
    }

    /** Reads and validates a picked backup file, then publishes a conflict preview. */
    public void previewRestore(@NonNull Uri document) {
        if (isWorking()) {
            return;
        }
        state.setValue(StorageBackupUiState.readingBackup());
        pendingManifest = null;
        Application application = getApplication();
        worker.execute(() -> {
            BackupDocumentReader.Result read = BackupDocumentReader.read(application,
                    document);
            if (read.getStatus() == BackupDocumentReader.Status.TOO_LARGE) {
                state.postValue(StorageBackupUiState.documentError(
                        StorageBackupUiState.Error.DOCUMENT_TOO_LARGE));
                return;
            }
            if (read.getStatus() != BackupDocumentReader.Status.OK) {
                state.postValue(StorageBackupUiState.documentError(
                        StorageBackupUiState.Error.DOCUMENT_UNREADABLE));
                return;
            }
            BackupManifest.ParseResult parsed = BackupManifest.parse(read.getContent());
            if (!parsed.isOk()) {
                state.postValue(StorageBackupUiState.invalidBackup(parsed.getStatus()));
                return;
            }
            BackupManifest manifest = parsed.getManifest();
            RestorePlanner plan;
            try {
                plan = RestorePlanner.plan(manifest, repository.getAll());
            } catch (RuntimeException e) {
                state.postValue(StorageBackupUiState.restoreError());
                return;
            }
            pendingManifest = manifest;
            state.postValue(StorageBackupUiState.preview(manifest, plan));
        });
    }

    public void restore(@NonNull RestoreService.Mode mode) {
        restore(mode, false);
    }

    /**
     * Restores workspaces and, only when explicitly requested, the portable app settings
     * section. Settings are applied on the main thread after the registry work so a theme
     * change and its activity recreation happen in a defined order.
     */
    public void restore(@NonNull RestoreService.Mode mode, boolean restoreSettings) {
        BackupManifest manifest = pendingManifest;
        if (manifest == null || isWorking()) {
            state.postValue(StorageBackupUiState.restoreError());
            return;
        }
        state.setValue(StorageBackupUiState.restoring());
        worker.execute(() -> {
            try {
                RestoreService.Result result = new RestoreService(repository, editorState,
                        new UuidWorkspaceIdGenerator(),
                        getApplication().getString(R.string.backup_restored_name_suffix))
                        .restore(manifest, mode);
                // Restored rows keep their recorded status; reconciliation only refreshes
                // folder availability without touching metadata or folders.
                workspaceManager.reconcile();
                mainHandler.post(() -> {
                    int applied = 0;
                    AppSettingsBackup settings = manifest.getAppSettings();
                    if (restoreSettings && settings != null) {
                        applied = settings.applyTo(
                                AppSettings.persisted(getApplication()));
                        String theme = settings.themeMode();
                        if (theme != null) {
                            ThemePrefs.setThemeMode(getApplication(), theme);
                            ThemePrefs.apply(getApplication());
                            applied++;
                        }
                    }
                    pendingManifest = null;
                    state.setValue(StorageBackupUiState.restoreDone(result, applied,
                            restoreSettings));
                });
            } catch (RuntimeException e) {
                state.postValue(StorageBackupUiState.restoreError());
            }
        });
    }

    /** Clears the transient dialog state; a preview cannot survive a cancel. */
    public void dismiss() {
        pendingManifest = null;
        state.setValue(StorageBackupUiState.idle());
    }

    /**
     * Runs after the storage location changed (picked or re-granted): refreshes every
     * workspace status and rebuilds registry records for existing project folders found in
     * the newly granted tree. Read-only with respect to user files.
     */
    public void onStorageTreeChanged() {
        workspaceManager.reconcile();
    }

    private boolean isWorking() {
        StorageBackupUiState current = state.getValue();
        return current != null && current.isWorking();
    }

    @NonNull
    private String appVersion() {
        try {
            String version = getApplication().getPackageManager()
                    .getPackageInfo(getApplication().getPackageName(), 0).versionName;
            return version == null ? "1.0" : version;
        } catch (PackageManager.NameNotFoundException e) {
            return "1.0";
        }
    }

    @Override
    protected void onCleared() {
        worker.shutdownNow();
    }
}
