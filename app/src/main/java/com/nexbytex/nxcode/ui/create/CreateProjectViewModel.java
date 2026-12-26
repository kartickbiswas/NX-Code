package com.nexbytex.nxcode.ui.create;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.workspace.WorkspaceDraft;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;

import java.util.LinkedHashMap;
import java.util.Map;

public class CreateProjectViewModel extends AndroidViewModel {

    public static final String TYPE_BLANK = "Blank";

    private final WorkspaceManager workspaceManager;
    private final SafWorkspaceStorage storage;

    private final MediatorLiveData<CreateProjectUiState> state = new MediatorLiveData<>();
    private final MutableLiveData<String> name = new MutableLiveData<>("");
    private final MutableLiveData<String> description = new MutableLiveData<>("");
    private final MutableLiveData<String> developmentType =
            new MutableLiveData<>(WorkspaceRecord.TYPE_WEBSITE);
    private final MutableLiveData<Boolean> nameTouched = new MutableLiveData<>(false);
    private final MutableLiveData<String> storageLabel = new MutableLiveData<>(null);
    private final MutableLiveData<String> createdWorkspaceId = new MutableLiveData<>(null);
    private final MutableLiveData<WorkspaceError> errorEvent = new MutableLiveData<>(null);

    private String currentName = "";
    private String currentDescription = "";
    private String currentDevelopmentType = WorkspaceRecord.TYPE_WEBSITE;
    private boolean currentNameTouched = false;
    private String currentStorageLabel = null;
    private final Map<String, String> configuration = new LinkedHashMap<>();

    public CreateProjectViewModel(@NonNull Application application) {
        super(application);
        workspaceManager = ((NxCodeApplication) application).getWorkspaceManager();
        storage = new SafWorkspaceStorage(application);
        storageLabel.setValue(describeStoredTree());

        emit();

        state.addSource(name, value -> {
            currentName = value;
            emit();
        });
        state.addSource(description, value -> {
            currentDescription = value;
            emit();
        });
        state.addSource(developmentType, value -> {
            currentDevelopmentType = value;
            emit();
        });
        state.addSource(nameTouched, value -> {
            currentNameTouched = value;
            emit();
        });
        state.addSource(storageLabel, value -> {
            currentStorageLabel = value;
            emit();
        });
    }

    @NonNull
    public LiveData<CreateProjectUiState> getState() {
        return state;
    }

    @NonNull
    public LiveData<String> getCreatedWorkspaceId() {
        return createdWorkspaceId;
    }

    @NonNull
    public LiveData<WorkspaceError> getErrorEvent() {
        return errorEvent;
    }

    public void clearCreatedEvent() {
        if (createdWorkspaceId.getValue() != null) {
            createdWorkspaceId.setValue(null);
        }
    }

    public void clearErrorEvent() {
        if (errorEvent.getValue() != null) {
            errorEvent.setValue(null);
        }
    }

    public void setName(@NonNull String value) {
        if (!value.equals(name.getValue())) {
            name.setValue(value);
            if (!value.trim().isEmpty()) {
                markNameTouched();
            }
        }
    }

    public void setDescription(@NonNull String value) {
        if (!value.equals(description.getValue())) {
            description.setValue(value);
        }
    }

    public void setDevelopmentType(@NonNull String value) {
        if (!value.equals(developmentType.getValue())) {
            developmentType.setValue(value);
        }
    }

    public void setConfigurationValue(@NonNull String key, @Nullable String value) {
        String normalized = value == null ? "" : value;
        String previous = configuration.put(key, normalized);
        if (previous != null && previous.equals(normalized)) {
            return;
        }
        if (previous == null && normalized.isEmpty()) {
            configuration.remove(key);
        }
    }

    /** Drops all configuration values (used when the development type changes). */
    public void clearConfiguration() {
        configuration.clear();
    }

    /** Persists a freshly picked storage tree (permission already taken by the caller). */
    public void setStorageTree(@NonNull String treeUri) {
        StoragePrefs.setStorageTree(getApplication(), treeUri);
        storageLabel.setValue(storage.describeTree(treeUri));
        // A newly granted folder may already contain existing projects: refresh statuses
        // and rebuild any missing registry records right away.
        workspaceManager.reconcile();
    }

    public void create() {
        String trimmed = currentName == null ? "" : currentName.trim();
        if (trimmed.isEmpty()) {
            errorEvent.setValue(WorkspaceError.INVALID_NAME);
            return;
        }
        String type = currentDevelopmentType == null
                ? WorkspaceRecord.TYPE_WEBSITE : currentDevelopmentType;
        WorkspaceDraft draft = new WorkspaceDraft(trimmed,
                currentDescription == null ? "" : currentDescription, type,
                new LinkedHashMap<>(configuration));
        workspaceManager.createWorkspace(draft, new WorkspaceManager.Listener<WorkspaceRecord>() {
            @Override
            public void onSuccess(@NonNull WorkspaceRecord record) {
                createdWorkspaceId.setValue(record.getId());
            }

            @Override
            public void onError(@NonNull WorkspaceError error) {
                errorEvent.setValue(error);
            }
        });
    }

    public void markNameTouched() {
        if (!Boolean.TRUE.equals(nameTouched.getValue())) {
            nameTouched.setValue(true);
        }
    }

    @Nullable
    private String describeStoredTree() {
        String tree = StoragePrefs.getStorageTree(getApplication());
        return tree == null ? null : storage.describeTree(tree);
    }

    private void emit() {
        String activeName = currentName == null ? "" : currentName;
        String activeDescription = currentDescription == null ? "" : currentDescription;
        String activeType = currentDevelopmentType == null
                ? WorkspaceRecord.TYPE_WEBSITE : currentDevelopmentType;
        String trimmed = activeName.trim();
        boolean canCreate = !trimmed.isEmpty();
        boolean nameError = currentNameTouched && trimmed.isEmpty();
        state.setValue(new CreateProjectUiState(activeName, activeDescription, activeType,
                nameError, canCreate, currentStorageLabel));
    }
}
