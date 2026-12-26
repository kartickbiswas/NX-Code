package com.nexbytex.nxcode.ui.explore;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.nexbytex.nxcode.data.explore.ExploreCategory;
import com.nexbytex.nxcode.data.explore.ExploreDataSource;
import com.nexbytex.nxcode.data.explore.ExploreSnapshot;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds the Store query/category and loads snapshots off the main thread. Only the newest
 * request may publish, so fast typing never lets an older result overwrite a newer one.
 */
public final class ExploreViewModel extends ViewModel {

    private final ExploreDataSource source;
    private final Executor background;
    private final Executor main;
    private final MutableLiveData<ExploreUiState> state =
            new MutableLiveData<>(ExploreUiState.loading());

    private String query = "";
    private ExploreCategory category = ExploreCategory.ALL;
    private int generation;

    public ExploreViewModel(@NonNull ExploreDataSource source,
                            @NonNull Executor background,
                            @NonNull Executor main) {
        this.source = source;
        this.background = background;
        this.main = main;
        load(true);
    }

    @NonNull
    public LiveData<ExploreUiState> getState() {
        return state;
    }

    @NonNull
    public String getQuery() {
        return query;
    }

    @NonNull
    public ExploreCategory getCategory() {
        return category;
    }

    public void setQuery(@Nullable String value) {
        String next = value == null ? "" : value;
        if (query.equals(next)) {
            return;
        }
        query = next;
        load(false);
    }

    public void setCategory(@NonNull ExploreCategory value) {
        if (category == value) {
            return;
        }
        category = value;
        load(false);
    }

    public void retry() {
        load(true);
    }

    /** Reloads without replacing the visible content with a spinner (e.g. on resume). */
    public void refresh() {
        load(false);
    }

    private void load(boolean showLoading) {
        final int request = ++generation;
        final String requestedQuery = query;
        final ExploreCategory requestedCategory = category;
        if (showLoading) {
            state.setValue(ExploreUiState.loading());
        }
        background.execute(() -> {
            ExploreUiState next;
            try {
                ExploreSnapshot snapshot = source.load(requestedQuery, requestedCategory);
                next = ExploreUiState.content(snapshot);
            } catch (RuntimeException e) {
                next = ExploreUiState.failure();
            }
            ExploreUiState result = next;
            main.execute(() -> {
                if (request == generation) {
                    state.setValue(result);
                }
            });
        });
    }

    @Override
    protected void onCleared() {
        if (background instanceof ExecutorService) {
            ((ExecutorService) background).shutdownNow();
        }
    }

    /** Production wiring: background catalogue read, main-thread publishing. */
    public static final class Factory implements ViewModelProvider.Factory {

        private final ExploreDataSource source;

        public Factory(@NonNull ExploreDataSource source) {
            this.source = source;
        }

        @NonNull
        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            if (!modelClass.isAssignableFrom(ExploreViewModel.class)) {
                throw new IllegalArgumentException("Unknown ViewModel: " + modelClass);
            }
            ExecutorService background = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "explore-catalog");
                thread.setDaemon(true);
                return thread;
            });
            Handler handler = new Handler(Looper.getMainLooper());
            return (T) new ExploreViewModel(source, background, handler::post);
        }
    }
}
