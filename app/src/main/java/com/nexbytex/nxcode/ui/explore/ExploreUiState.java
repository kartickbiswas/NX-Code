package com.nexbytex.nxcode.ui.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.explore.ExploreSnapshot;

/** Loading, failure, or a ready Store snapshot. Never all three. */
public final class ExploreUiState {

    private final boolean loading;
    private final boolean failed;
    private final ExploreSnapshot snapshot;

    private ExploreUiState(boolean loading, boolean failed, @Nullable ExploreSnapshot snapshot) {
        this.loading = loading;
        this.failed = failed;
        this.snapshot = snapshot;
    }

    @NonNull
    public static ExploreUiState loading() {
        return new ExploreUiState(true, false, null);
    }

    @NonNull
    public static ExploreUiState failure() {
        return new ExploreUiState(false, true, null);
    }

    @NonNull
    public static ExploreUiState content(@NonNull ExploreSnapshot snapshot) {
        return new ExploreUiState(false, false, snapshot);
    }

    public boolean isLoading() {
        return loading;
    }

    public boolean hasFailed() {
        return failed;
    }

    @Nullable
    public ExploreSnapshot getSnapshot() {
        return snapshot;
    }

    public boolean hasContent() {
        return snapshot != null;
    }
}
