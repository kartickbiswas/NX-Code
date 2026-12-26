package com.nexbytex.nxcode.ui.run;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.ui.preview.PreviewAssetResolver;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Run workflow I/O for one IDE shell: resolving the workspace record (so the editor can
 * decide what Run supports) and discovering a website's entry point before preview.
 * All lookups run off the main thread through the injected executor; results come back
 * as one-shot events on the main thread.
 *
 * <p>Only discovery lives here — what is <em>runnable</em> is decided by the pure
 * {@link RunTargetResolver}, and saving before run stays with the editor ViewModel.
 */
public final class RunViewModel extends ViewModel {

    /** One-shot workspace record lookup result for entry discovery. */
    public static final class EntryEvent {
        @Nullable
        private final String baseTreeUri;
        @Nullable
        private final String entryPath;
        @StringRes
        private final int errorRes;

        EntryEvent(@Nullable String baseTreeUri, @Nullable String entryPath,
                   @StringRes int errorRes) {
            this.baseTreeUri = baseTreeUri;
            this.entryPath = entryPath;
            this.errorRes = errorRes;
        }

        public boolean isSuccess() {
            return errorRes == 0 && baseTreeUri != null && entryPath != null;
        }

        @Nullable
        public String getBaseTreeUri() {
            return baseTreeUri;
        }

        @Nullable
        public String getEntryPath() {
            return entryPath;
        }

        /** Failure reason when {@link #isSuccess()} is false; 0 on success. */
        @StringRes
        public int getErrorRes() {
            return errorRes;
        }
    }

    /** Marshals results onto the main thread; narrowed for JVM tests without a Looper. */
    interface MainThread {
        void post(@NonNull Runnable work);
    }

    /** Production main thread: hands work to the main Looper's Handler. */
    private static final class LooperMainThread implements MainThread {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public void post(@NonNull Runnable work) {
            handler.post(work);
        }
    }

    private final WorkspaceRepository repository;
    private final WorkspaceStorage storage;
    private final ExecutorService executor;
    private final MainThread mainThread;

    private final MutableLiveData<WorkspaceRecord> record = new MutableLiveData<>(null);
    /** One-shot discovery event; clear after consuming (same contract as message events). */
    private final MutableLiveData<EntryEvent> entryEvent = new MutableLiveData<>(null);

    private boolean recordRequested;

    /**
     * Production wiring used by {@link RunViewModelFactory}: real registry, SAF storage
     * and a background executor, with no Application dependency so JVM tests can
     * construct the class directly.
     */
    @NonNull
    static RunViewModel createFor(@NonNull Context context) {
        NxCodeApplication app = (NxCodeApplication) context.getApplicationContext();
        return new RunViewModel(
                app.getWorkspaceRepository(),
                new SafWorkspaceStorage(app),
                Executors.newSingleThreadExecutor(),
                new LooperMainThread());
    }

    /** Test seam: registry, storage and threading are injected. */
    RunViewModel(@NonNull WorkspaceRepository repository, @NonNull WorkspaceStorage storage,
                 @NonNull ExecutorService executor, @NonNull MainThread mainThread) {
        super();
        this.repository = repository;
        this.storage = storage;
        this.executor = executor;
        this.mainThread = mainThread;
    }

    /** Resolved workspace record, or null until the (single) lookup completes. */
    @NonNull
    public LiveData<WorkspaceRecord> getRecord() {
        return record;
    }

    /**
     * Resolves the shell's workspace record once. Subsequent calls are no-ops, so the
     * editor panel can re-request it across view recreations.
     */
    public void initialize(@NonNull String workspaceId) {
        if (recordRequested || workspaceId.isEmpty()) {
            return;
        }
        recordRequested = true;
        executor.execute(() -> {
            WorkspaceRecord found = repository.getById(workspaceId);
            mainThread.post(() -> {
                if (found != null) {
                    record.setValue(found);
                }
            });
        });
    }

    /** One-shot entry discovery event; clear after consuming. */
    @NonNull
    public LiveData<EntryEvent> getEntryEvent() {
        return entryEvent;
    }

    public void clearEntryEvent() {
        if (entryEvent.getValue() != null) {
            entryEvent.setValue(null);
        }
    }

    /**
     * Finds the website entry point under the workspace root: the configured entry file
     * first, then {@code index.html}, then {@code index.htm}. Posts a failure event
     * (workspace unavailable / no entry point) instead of guessing when none exist.
     */
    public void discoverEntry(@NonNull String workspaceId) {
        executor.execute(() -> {
            WorkspaceRecord found = repository.getById(workspaceId);
            String rootUri = found == null ? null : found.getRootUri();
            if (rootUri == null || rootUri.isEmpty()) {
                mainThread.post(() -> entryEvent.setValue(new EntryEvent(
                        null, null, R.string.run_workspace_unavailable)));
                return;
            }
            String configured = found.getConfiguration().get(RunTargetResolver.KEY_ENTRY);
            String entry = PreviewAssetResolver.firstExistingPath(
                    storage, rootUri, configured, "index.html", "index.htm");
            if (entry == null) {
                mainThread.post(() -> entryEvent.setValue(new EntryEvent(
                        null, null, R.string.run_no_entry)));
                return;
            }
            String foundEntry = entry;
            mainThread.post(() -> entryEvent.setValue(new EntryEvent(rootUri, foundEntry, 0)));
        });
    }

    @Override
    protected void onCleared() {
        executor.shutdownNow();
    }
}
