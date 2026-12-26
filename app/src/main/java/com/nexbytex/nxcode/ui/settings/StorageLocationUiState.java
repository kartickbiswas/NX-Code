package com.nexbytex.nxcode.ui.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.storage.StorageLocationStatus;

/**
 * One resolved view of the configured storage root. {@code path} is the human-readable
 * location only; it is null while unknown or when no root is configured.
 */
public final class StorageLocationUiState {

    private final boolean loading;
    private final StorageLocationStatus.State state;
    private final String path;

    private StorageLocationUiState(boolean loading, @NonNull StorageLocationStatus.State state,
                                   @Nullable String path) {
        this.loading = loading;
        this.state = state;
        this.path = path;
    }

    @NonNull
    public static StorageLocationUiState loading() {
        return new StorageLocationUiState(true, StorageLocationStatus.State.NOT_SET, null);
    }

    @NonNull
    public static StorageLocationUiState of(@NonNull StorageLocationStatus.State state,
                                            @Nullable String path) {
        return new StorageLocationUiState(false, state, path);
    }

    public boolean isLoading() {
        return loading;
    }

    @NonNull
    public StorageLocationStatus.State getState() {
        return state;
    }

    @Nullable
    public String getPath() {
        return path;
    }

    public boolean hasPath() {
        return path != null && !path.trim().isEmpty();
    }
}
