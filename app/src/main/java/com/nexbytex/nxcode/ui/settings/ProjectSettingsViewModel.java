package com.nexbytex.nxcode.ui.settings;

import android.app.Application;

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
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.ui.preview.PreviewAssetResolver;
import com.nexbytex.nxcode.ui.run.RunTargetResolver;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Backs Project Settings: exposes the workspace registry so the screen can render the
 * record for its {@code workspaceId} and persists edits through
 * {@link WorkspaceManager#updateWorkspace}.
 *
 * <p>The website entry file gets the only validated write path: syntax is checked as pure
 * logic, existence is checked against the project folder when it is readable, and a
 * rejected value never reaches the registry.
 */
public class ProjectSettingsViewModel extends AndroidViewModel {

    private final WorkspaceRepository repository;
    private final WorkspaceManager workspaceManager;
    private final SafWorkspaceStorage storage;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private final MutableLiveData<Boolean> savedEvent = new MutableLiveData<>(false);
    private final MutableLiveData<WorkspaceError> errorEvent = new MutableLiveData<>(null);
    private final MutableLiveData<Integer> entryErrorEvent = new MutableLiveData<>(null);

    public ProjectSettingsViewModel(@NonNull Application application) {
        super(application);
        repository = ((NxCodeApplication) application).getWorkspaceRepository();
        workspaceManager = ((NxCodeApplication) application).getWorkspaceManager();
        storage = new SafWorkspaceStorage(application);
    }

    @NonNull
    public LiveData<List<WorkspaceRecord>> getWorkspaces() {
        return repository.observeWorkspaces();
    }

    /** Fires once per successful save; observe to show the confirmation toast. */
    @NonNull
    public LiveData<Boolean> getSavedEvent() {
        return savedEvent;
    }

    @NonNull
    public LiveData<WorkspaceError> getErrorEvent() {
        return errorEvent;
    }

    /** Entry-file rejection reason (a string resource), clear after consuming. */
    @NonNull
    public LiveData<Integer> getEntryErrorEvent() {
        return entryErrorEvent;
    }

    public void clearSavedEvent() {
        if (Boolean.TRUE.equals(savedEvent.getValue())) {
            savedEvent.setValue(false);
        }
    }

    public void clearErrorEvent() {
        if (errorEvent.getValue() != null) {
            errorEvent.setValue(null);
        }
    }

    public void clearEntryErrorEvent() {
        if (entryErrorEvent.getValue() != null) {
            entryErrorEvent.setValue(null);
        }
    }

    /** Persists the edited record; identity fields come from the stored record. */
    public void save(@NonNull WorkspaceRecord desired) {
        workspaceManager.updateWorkspace(desired,
                new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        savedEvent.setValue(true);
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        errorEvent.setValue(error);
                    }
                });
    }

    /**
     * Validates and persists the website entry file. Syntax is validated synchronously;
     * existence is verified against the project folder when that folder is readable, so a
     * value that Run could never honor is never stored. Registry-only records (missing or
     * inaccessible folder) keep the syntax-only rule.
     */
    public void saveEntry(@NonNull WorkspaceRecord current, @Nullable String rawEntry) {
        ProjectSettingsEditor.EntryOutcome outcome =
                ProjectSettingsEditor.validateEntry(rawEntry);
        if (outcome == ProjectSettingsEditor.EntryOutcome.INVALID_PATH) {
            entryErrorEvent.setValue(R.string.project_settings_entry_invalid);
            return;
        }
        if (outcome == ProjectSettingsEditor.EntryOutcome.NOT_HTML) {
            entryErrorEvent.setValue(R.string.project_settings_entry_not_html);
            return;
        }
        Map<String, String> configuration =
                ProjectSettingsEditor.applyEntry(current.getConfiguration(), rawEntry);
        WorkspaceRecord desired = current.buildUpon().configuration(configuration).build();
        if (outcome == ProjectSettingsEditor.EntryOutcome.DEFAULT) {
            save(desired);
            return;
        }
        ioExecutor.execute(() -> {
            String root = current.getRootUri();
            boolean readable = root != null && !root.isEmpty()
                    && storage.checkTree(root) == TreeState.OK;
            String entry = configuration.get(RunTargetResolver.KEY_ENTRY);
            if (readable && entry != null
                    && PreviewAssetResolver.firstExistingPath(storage, root, entry) == null) {
                entryErrorEvent.postValue(R.string.project_settings_entry_missing);
                return;
            }
            save(desired);
        });
    }

    /** Human-readable storage location for a workspace root, or empty when none. */
    @NonNull
    public String describeRoot(@Nullable String rootUri) {
        if (rootUri == null || rootUri.isEmpty()) {
            return "";
        }
        return storage.describeTree(rootUri);
    }

    @Override
    protected void onCleared() {
        ioExecutor.shutdownNow();
    }
}
