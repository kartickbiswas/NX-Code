package com.nexbytex.nxcode.ui.open;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.workspace.ImportPreview;
import com.nexbytex.nxcode.data.workspace.WorkspaceError;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.ui.common.WorkspaceErrorText;

public class OpenExistingProjectViewModel extends AndroidViewModel {

    private final WorkspaceManager workspaceManager;

    private final MutableLiveData<OpenExistingProjectUiState> state =
            new MutableLiveData<>(OpenExistingProjectUiState.empty());
    private final MutableLiveData<String> openedWorkspaceId = new MutableLiveData<>(null);
    private final MutableLiveData<WorkspaceError> errorEvent = new MutableLiveData<>(null);

    private String pendingTreeUri;

    public OpenExistingProjectViewModel(@NonNull Application application) {
        super(application);
        workspaceManager = ((NxCodeApplication) application).getWorkspaceManager();
    }

    @NonNull
    public LiveData<OpenExistingProjectUiState> getState() {
        return state;
    }

    @NonNull
    public LiveData<String> getOpenedWorkspaceId() {
        return openedWorkspaceId;
    }

    @NonNull
    public LiveData<WorkspaceError> getErrorEvent() {
        return errorEvent;
    }

    public void clearOpenedEvent() {
        if (openedWorkspaceId.getValue() != null) {
            openedWorkspaceId.setValue(null);
        }
    }

    public void clearErrorEvent() {
        if (errorEvent.getValue() != null) {
            errorEvent.setValue(null);
        }
    }

    /** Validates a picked folder and renders the preview before anything is written. */
    public void selectFolder(@NonNull String treeUri) {
        pendingTreeUri = treeUri;
        workspaceManager.prepareImport(treeUri, new WorkspaceManager.Listener<ImportPreview>() {
            @Override
            public void onSuccess(@NonNull ImportPreview preview) {
                state.setValue(new OpenExistingProjectUiState(
                        preview.getFolderName(), preview.getFolderPath(),
                        preview.getFolderType(), null, true));
            }

            @Override
            public void onError(@NonNull WorkspaceError error) {
                // Rendered inline in the status section; nothing has been written yet.
                pendingTreeUri = null;
                state.setValue(new OpenExistingProjectUiState(null, null, null,
                        getApplication().getString(WorkspaceErrorText.messageOf(error)),
                        false));
            }
        });
    }

    /** Registers (or reconnects) the pending folder and reports the opened workspace id. */
    public void open() {
        String treeUri = pendingTreeUri;
        if (treeUri == null || treeUri.isEmpty()) {
            errorEvent.setValue(WorkspaceError.NOT_FOUND);
            return;
        }
        workspaceManager.importWorkspace(treeUri,
                new WorkspaceManager.Listener<WorkspaceRecord>() {
                    @Override
                    public void onSuccess(@NonNull WorkspaceRecord record) {
                        pendingTreeUri = null;
                        workspaceManager.markOpened(record.getId());
                        openedWorkspaceId.setValue(record.getId());
                    }

                    @Override
                    public void onError(@NonNull WorkspaceError error) {
                        errorEvent.setValue(error);
                    }
                });
    }

    @Nullable
    String getPendingTreeUri() {
        return pendingTreeUri;
    }
}
