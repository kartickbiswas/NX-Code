package com.nexbytex.nxcode.ui.home;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.TreeState;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.WorkspaceResumeDecider;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Checks once per cold launch whether the last workspace can be reopened. Runs the
 * registry and SAF lookups off the main thread; emits a single decision that the activity
 * turns into navigation. A missing registry record also clears the stale pointer.
 */
public class WorkspaceResumeViewModel extends AndroidViewModel {

    public static final class Decision {
        private final WorkspaceResumeDecider.Action action;
        @Nullable
        private final String workspaceId;

        private Decision(@NonNull WorkspaceResumeDecider.Action action,
                         @Nullable String workspaceId) {
            this.action = action;
            this.workspaceId = workspaceId;
        }

        @NonNull
        public WorkspaceResumeDecider.Action getAction() {
            return action;
        }

        @Nullable
        public String getWorkspaceId() {
            return workspaceId;
        }
    }

    private final MutableLiveData<Decision> decision = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "workspace-resume-check");
        thread.setDaemon(true);
        return thread;
    });
    private boolean started;

    public WorkspaceResumeViewModel(@NonNull Application application) {
        super(application);
    }

    @NonNull
    public LiveData<Decision> getDecision() {
        return decision;
    }

    /** Starts the background check; repeated calls (e.g. rotation) are ignored. */
    public void checkOnce(@Nullable String rememberedWorkspaceId) {
        if (started) {
            return;
        }
        started = true;
        if (rememberedWorkspaceId == null || rememberedWorkspaceId.isEmpty()) {
            decision.setValue(new Decision(WorkspaceResumeDecider.Action.NONE, null));
            return;
        }
        NxCodeApplication app = getApplication();
        WorkspaceRepository repository = app.getWorkspaceRepository();
        WorkspaceStorage storage = app.getWorkspaceStorage();
        executor.execute(() -> {
            WorkspaceRecord record = repository.getById(rememberedWorkspaceId);
            boolean treeAccessible = record != null && isTreeAccessible(storage, record);
            WorkspaceResumeDecider.Action action =
                    WorkspaceResumeDecider.decide(rememberedWorkspaceId, record, treeAccessible);
            if (action == WorkspaceResumeDecider.Action.CLEAR_POINTER) {
                LaunchPrefs.clearLastWorkspaceId(app);
            } else if (action == WorkspaceResumeDecider.Action.RESUME) {
                app.getWorkspaceManager().markOpened(rememberedWorkspaceId);
            }
            String target = action == WorkspaceResumeDecider.Action.RESUME
                    ? rememberedWorkspaceId : null;
            Decision result = new Decision(action, target);
            new Handler(Looper.getMainLooper()).post(() -> decision.setValue(result));
        });
    }

    private static boolean isTreeAccessible(@NonNull WorkspaceStorage storage,
                                            @NonNull WorkspaceRecord record) {
        String root = record.getRootUri();
        if (root == null || root.isEmpty()) {
            return false;
        }
        if (storage.checkTree(root) == TreeState.OK) {
            return true;
        }
        // A persisted grant normally survives restarts; re-taking it covers providers that
        // dropped the grant without the folder actually becoming unreachable.
        return storage.takePersistablePermission(root)
                && storage.checkTree(root) == TreeState.OK;
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
    }
}
