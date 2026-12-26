package com.nexbytex.nxcode.ui.settings;

import android.app.Application;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.ai.local.LocalAiAvailability;
import com.nexbytex.nxcode.ai.local.LocalAiModelManager;
import com.nexbytex.nxcode.ai.local.LocalAiProvider;
import com.nexbytex.nxcode.ai.local.LocalModelDescriptor;
import com.nexbytex.nxcode.ai.local.LocalModelImportException;
import com.nexbytex.nxcode.data.AppSettings;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Backs the explicit local-model import in AI settings.
 *
 * <p>Import copies the user-picked document into the app-private model store,
 * verifies it and installs the local provider. Hashing a large model can take
 * seconds, so all work runs on one background executor. Nothing is imported
 * without a user-picked document — no scanning, no downloads, no bundled
 * weights. The state carries only sanitized reasons, never file names in error
 * text.</p>
 */
public final class LocalModelViewModel extends AndroidViewModel {

    /** What the import row can currently show or do. */
    public enum Status {
        /** No model manager in this build. */
        UNAVAILABLE,
        /** No model installed; import is possible. */
        NOT_IMPORTED,
        /** An import is copying/hashing; further imports are refused. */
        IMPORTING,
        /** A model is installed. */
        READY,
        /** The last import failed; a previous model may still be installed. */
        ERROR
    }

    /** Immutable UI snapshot; the descriptor and reasons are already sanitized. */
    public static final class State {

        private final Status status;
        @Nullable
        private final LocalModelDescriptor model;
        @Nullable
        private final LocalModelImportException.Reason error;
        @Nullable
        private final LocalAiAvailability.State availability;

        private State(Status status,
                      @Nullable LocalModelDescriptor model,
                      @Nullable LocalModelImportException.Reason error,
                      @Nullable LocalAiAvailability.State availability) {
            this.status = status;
            this.model = model;
            this.error = error;
            this.availability = availability;
        }

        @NonNull
        static State unavailable() {
            return new State(Status.UNAVAILABLE, null, null, null);
        }

        @NonNull
        static State notImported() {
            return new State(Status.NOT_IMPORTED, null, null, null);
        }

        @NonNull
        static State importing(@Nullable LocalModelDescriptor model) {
            return new State(Status.IMPORTING, model, null, null);
        }

        @NonNull
        static State ready(@NonNull LocalModelDescriptor model,
                           @NonNull LocalAiAvailability.State availability) {
            return new State(Status.READY, model, null, availability);
        }

        @NonNull
        static State error(@NonNull LocalModelImportException.Reason reason,
                           @Nullable LocalModelDescriptor model) {
            return new State(Status.ERROR, model, reason, null);
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        @Nullable
        public LocalModelDescriptor getModel() {
            return model;
        }

        @Nullable
        public LocalModelImportException.Reason getError() {
            return error;
        }

        @Nullable
        public LocalAiAvailability.State getAvailability() {
            return availability;
        }

        public boolean isImporting() {
            return status == Status.IMPORTING;
        }

        /** Import is possible unless the manager is gone or already busy. */
        public boolean canImport() {
            return status == Status.NOT_IMPORTED || status == Status.READY
                    || status == Status.ERROR;
        }
    }

    private final LocalAiModelManager manager;
    private final AppSettings settings;
    private final ExecutorService worker;
    private final MutableLiveData<State> state = new MutableLiveData<>(State.unavailable());
    private final MutableLiveData<Boolean> importedEvent = new MutableLiveData<>(false);

    private volatile boolean importing;

    public LocalModelViewModel(@NonNull Application application) {
        super(application);
        Application app = application;
        if (app instanceof NxCodeApplication) {
            NxCodeApplication nxCode = (NxCodeApplication) app;
            manager = nxCode.getLocalAiModelManager();
        } else {
            manager = null;
        }
        settings = AppSettings.persisted(app);
        worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nx-local-model");
            thread.setDaemon(true);
            return thread;
        });
        // The manager's snapshot is cheap (no hashing), so seed the row
        // synchronously and avoid a window where import looks unavailable.
        if (manager == null) {
            state.setValue(State.unavailable());
        } else if (manager.getModel() != null) {
            state.setValue(State.ready(manager.getModel(), manager.availability().getState()));
        } else {
            state.setValue(State.notImported());
        }
    }

    @NonNull
    public LiveData<State> getState() {
        return state;
    }

    /** Fires once per successful import so the screen can confirm it. */
    @NonNull
    public LiveData<Boolean> getImportedEvent() {
        return importedEvent;
    }

    public void clearImportedEvent() {
        if (Boolean.TRUE.equals(importedEvent.getValue())) {
            importedEvent.setValue(false);
        }
    }

    /** Re-reads the installed model off the main thread. Ignored during an import. */
    public void refresh() {
        LocalAiModelManager current = manager;
        if (current == null) {
            state.setValue(State.unavailable());
            return;
        }
        if (importing) {
            return;
        }
        worker.execute(() -> {
            if (importing) {
                return;
            }
            LocalModelDescriptor model = current.getModel();
            LocalAiAvailability.State availability = current.availability().getState();
            state.postValue(model == null
                    ? State.notImported()
                    : State.ready(model, availability));
        });
    }

    /**
     * Copies, verifies and installs the picked document. Duplicate calls while
     * an import runs are ignored; the UI disables the row as well.
     */
    public void importModel(@NonNull Uri document) {
        LocalAiModelManager current = manager;
        if (current == null) {
            state.setValue(State.unavailable());
            return;
        }
        if (importing) {
            return;
        }
        importing = true;
        State previous = state.getValue();
        state.setValue(State.importing(previous == null ? null : previous.getModel()));
        Application app = getApplication();
        worker.execute(() -> {
            try {
                DocumentInfo info = queryDocument(app, document);
                LocalModelDescriptor imported;
                InputStream source = app.getContentResolver().openInputStream(document);
                if (source == null) {
                    throw new LocalModelImportException(
                            LocalModelImportException.Reason.READ_FAILED);
                }
                try (InputStream stream = source) {
                    imported = current.importModel(stream, info.name, info.sizeBytes);
                }
                settings.aiProviderId(LocalAiProvider.ID);
                settings.aiModelId(imported.getId());
                importing = false;
                state.postValue(State.ready(imported, current.availability().getState()));
                importedEvent.postValue(true);
            } catch (LocalModelImportException failure) {
                importing = false;
                state.postValue(State.error(failure.getReason(), current.getModel()));
            } catch (SecurityException denied) {
                importing = false;
                state.postValue(State.error(
                        LocalModelImportException.Reason.READ_FAILED, current.getModel()));
            } catch (IOException readFailed) {
                importing = false;
                state.postValue(State.error(
                        LocalModelImportException.Reason.READ_FAILED, current.getModel()));
            } catch (RuntimeException unexpected) {
                importing = false;
                state.postValue(State.error(
                        LocalModelImportException.Reason.UNKNOWN, current.getModel()));
            }
        });
    }

    @Override
    protected void onCleared() {
        worker.shutdownNow();
    }

    /**
     * Reads the document name/size the picker exposes. A missing name stays
     * {@code null} so the manager can reject the unsupported format instead of
     * inventing an extension. Unknown sizes are reported as {@code -1}.
     */
    @NonNull
    private static DocumentInfo queryDocument(@NonNull Application app, @NonNull Uri document) {
        String name = null;
        long sizeBytes = -1;
        try (Cursor cursor = app.getContentResolver().query(document,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex);
                }
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    sizeBytes = cursor.getLong(sizeIndex);
                }
            }
        } catch (RuntimeException unreadable) {
            // Fall through with whatever the provider did not supply.
        }
        return new DocumentInfo(name, sizeBytes);
    }

    private static final class DocumentInfo {

        @Nullable
        final String name;
        final long sizeBytes;

        DocumentInfo(@Nullable String name, long sizeBytes) {
            this.name = name;
            this.sizeBytes = sizeBytes;
        }
    }
}
