package com.nexbytex.nxcode.ui.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.nexbytex.nxcode.data.explore.ExploreCategory;
import com.nexbytex.nxcode.data.explore.ExploreDataSource;
import com.nexbytex.nxcode.data.explore.ExploreSnapshot;

import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/** Loading, failure, retry and newest-request-wins behaviour of the Store view model. */
public class ExploreViewModelTest {

    @Rule
    public final InstantTaskExecutorRule instantExecutorRule = new InstantTaskExecutorRule();

    private final ArrayDeque<Runnable> backgroundTasks = new ArrayDeque<>();
    private final ArrayDeque<Runnable> mainTasks = new ArrayDeque<>();
    private final Executor background = backgroundTasks::add;
    private final Executor main = mainTasks::add;
    private final FakeSource source = new FakeSource();

    @Test
    public void startsLoadingThenPublishesContent() {
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);

        assertTrue(viewModel.getState().getValue().isLoading());

        runAll();

        ExploreUiState state = viewModel.getState().getValue();
        assertNotNull(state);
        assertFalse(state.isLoading());
        assertFalse(state.hasFailed());
        assertEquals("", state.getSnapshot().getQuery());
        assertEquals(1, source.loads);
    }

    @Test
    public void queryAndCategoryArePassedToTheSource() {
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);
        runAll();

        viewModel.setQuery("git");
        viewModel.setCategory(ExploreCategory.APPS);
        runAll();

        assertEquals("git", source.lastQuery);
        assertEquals(ExploreCategory.APPS, source.lastCategory);
        assertEquals(3, source.loads);
    }

    @Test
    public void identicalQueryAndCategoryDoNotReload() {
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);
        runAll();

        viewModel.setQuery("");
        viewModel.setCategory(ExploreCategory.ALL);

        assertEquals(1, source.loads);
    }

    @Test
    public void failurePublishesErrorAndRetryRecovers() {
        source.failure = new IllegalStateException("catalog offline");
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);
        runAll();

        assertTrue(viewModel.getState().getValue().hasFailed());

        source.failure = null;
        viewModel.retry();
        runAll();

        ExploreUiState state = viewModel.getState().getValue();
        assertFalse(state.hasFailed());
        assertTrue(state.hasContent());
    }

    @Test
    public void refreshKeepsVisibleContentWhileReloading() {
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);
        runAll();
        assertTrue(viewModel.getState().getValue().hasContent());

        viewModel.refresh();

        assertFalse("refresh must not flash a spinner",
                viewModel.getState().getValue().isLoading());
        runAll();
        assertTrue(viewModel.getState().getValue().hasContent());
    }

    @Test
    public void olderRequestsNeverOverwriteTheNewest() {
        ExploreViewModel viewModel = new ExploreViewModel(source, background, main);
        drainBackground();
        // The first result is queued on the main executor but not delivered yet.
        viewModel.setQuery("git");
        drainBackground();
        viewModel.setQuery("site");
        drainBackground();

        drainMain();

        assertEquals("site", viewModel.getState().getValue().getSnapshot().getQuery());
        assertEquals("", source.queries.get(0));
        assertEquals("git", source.queries.get(1));
        assertEquals("site", source.queries.get(2));
    }

    private void runAll() {
        drainBackground();
        drainMain();
    }

    private void drainBackground() {
        Runnable task;
        while ((task = backgroundTasks.poll()) != null) {
            task.run();
        }
    }

    private void drainMain() {
        Runnable task;
        while ((task = mainTasks.poll()) != null) {
            task.run();
        }
    }

    private static final class FakeSource implements ExploreDataSource {

        final List<String> queries = new ArrayList<>();
        int loads;
        String lastQuery = "";
        ExploreCategory lastCategory = ExploreCategory.ALL;
        RuntimeException failure;

        @NonNull
        @Override
        public ExploreSnapshot load(@Nullable String query, @NonNull ExploreCategory category) {
            loads++;
            lastQuery = query == null ? "" : query;
            lastCategory = category;
            queries.add(lastQuery);
            if (failure != null) {
                throw failure;
            }
            return new ExploreSnapshot(lastQuery, category, Collections.emptyList(),
                    Collections.emptyList(), 0, 0);
        }
    }
}
