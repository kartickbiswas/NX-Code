package com.nexbytex.nxcode.ui.home;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;

import java.util.List;

public class HomeViewModel extends AndroidViewModel {

    private final WorkspaceRepository repository;
    private final AppSettings settings;
    private final MediatorLiveData<HomeUiState> state = new MediatorLiveData<>();
    private final MutableLiveData<String> query = new MutableLiveData<>("");
    private final MutableLiveData<SortMode> sortMode;
    private final MutableLiveData<WorkspaceError> deleteError = new MutableLiveData<>(null);

    private List<WorkspaceRecord> currentRecords;
    private String currentQuery;
    private SortMode currentSortMode;
    private boolean currentShowMissing;

    public HomeViewModel(@NonNull Application application) {
        super(application);
        this.repository = ((NxCodeApplication) application).getWorkspaceRepository();
        this.settings = AppSettings.persisted(application);
        currentRecords = repository.observeWorkspaces().getValue();
        currentQuery = "";
        currentSortMode = settings.workspaceSortMode();
        currentShowMissing = settings.showMissingWorkspaces();
        sortMode = new MutableLiveData<>(currentSortMode);
        emit();

        state.addSource(repository.observeWorkspaces(), records -> {
            currentRecords = records;
            emit();
        });
        state.addSource(query, value -> {
            currentQuery = value;
            emit();
        });
        state.addSource(sortMode, value -> {
            currentSortMode = value;
            emit();
        });
    }

    @NonNull
    public LiveData<HomeUiState> getState() {
        return state;
    }

    public void setQuery(@NonNull String value) {
        if (!value.equals(query.getValue())) {
            query.setValue(value);
        }
    }

    public void setSortMode(@NonNull SortMode mode) {
        if (mode != sortMode.getValue()) {
            settings.workspaceSortMode(mode);
            sortMode.setValue(mode);
        }
    }

    /**
     * Re-reads settings that another screen may have changed while this ViewModel stayed
     * alive. Called when Home or Projects becomes visible again.
     */
    public void syncFromPreferences() {
        SortMode persisted = settings.workspaceSortMode();
        if (persisted != sortMode.getValue()) {
            sortMode.setValue(persisted);
        }
        boolean showMissing = settings.showMissingWorkspaces();
        if (showMissing != currentShowMissing) {
            currentShowMissing = showMissing;
            emit();
        }
    }

    /**
     * Deletes the workspace folder first, then its registry record. Failures surface
     * through {@link #getDeleteError()}; the record is kept whenever the folder survived.
     */
    public void deleteWorkspace(@NonNull String workspaceId) {
        ((NxCodeApplication) getApplication()).getWorkspaceManager()
                .deleteWorkspace(workspaceId, new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord result) {
                        // The list refreshes itself through the registry LiveData.
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        deleteError.setValue(error);
                    }
                });
    }

    /**
     * Removes only the registry entry for a non-READY workspace. The folder and its files
     * are deliberately left on disk.
     */
    public void removeWorkspaceRecord(@NonNull String workspaceId) {
        ((NxCodeApplication) getApplication()).getWorkspaceManager()
                .removeWorkspaceRecord(workspaceId,
                        new WorkspaceManager.Listener<WorkspaceRecord>() {
                            @Override
                            public void onSuccess(@NonNull WorkspaceRecord result) {
                                // The list refreshes through the registry LiveData.
                            }

                            @Override
                            public void onError(@NonNull WorkspaceError error) {
                                deleteError.setValue(error);
                            }
                        });
    }

    /**
     * Re-verifies every registered workspace against its physical folder and persisted
     * permission. The list itself refreshes through the registry LiveData, so statuses
     * (READY / MISSING / INVALID) update in place without removing any record.
     */
    public void refresh() {
        ((NxCodeApplication) getApplication()).getWorkspaceManager().reconcile();
    }

    @NonNull
    public LiveData<WorkspaceError> getDeleteError() {
        return deleteError;
    }

    public void clearDeleteError() {
        if (deleteError.getValue() != null) {
            deleteError.setValue(null);
        }
    }

    private void emit() {
        List<WorkspaceRecord> records = currentRecords;
        if (records == null) {
            records = java.util.Collections.emptyList();
        }
        String activeQuery = currentQuery == null ? "" : currentQuery;
        SortMode activeSort = currentSortMode == null ? SortMode.RECENTLY_OPENED : currentSortMode;
        state.setValue(HomeUiState.from(records, currentShowMissing, activeQuery, activeSort));
    }
}
