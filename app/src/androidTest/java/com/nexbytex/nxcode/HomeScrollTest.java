package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class HomeScrollTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void homeUsesSinglePrimaryScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_list);
            scenario.onActivity(activity -> {
                View content = activity.findViewById(android.R.id.content);
                assertNoExtraScrollContainer(content);
            });
            View list = viewOf(scenario, R.id.home_list);
            assertNotNull(list);
            assertTrue(list instanceof RecyclerView);
            assertTrue(((RecyclerView) list).getLayoutManager() != null);
        }
    }

    @Test
    public void homeHeadingIsInsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_title);
            awaitViewId(scenario, R.id.home_subtitle);
            View list = viewOf(scenario, R.id.home_list);
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_title), list));
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_subtitle), list));
        }
    }

    @Test
    public void homeSearchIsInsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_search_input);
            View list = viewOf(scenario, R.id.home_list);
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_search_field), list));
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_search_input), list));
        }
    }

    @Test
    public void homeOverviewIsInsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_overview);
            View list = viewOf(scenario, R.id.home_list);
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_overview), list));
            assertTrue(isDescendantOf(viewOf(scenario, R.id.metric_total_value), list));
        }
    }

    @Test
    public void homeProjectsHeaderIsInsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_section);
            View list = viewOf(scenario, R.id.home_list);
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_section), list));
            assertTrue(isDescendantOf(viewOf(scenario, R.id.home_sort), list));
        }
    }

    @Test
    public void homeWorkspaceRowsAreInsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.row_name);
            View list = viewOf(scenario, R.id.home_list);
            assertTrue(isDescendantOf(viewOf(scenario, R.id.row_name), list));
        }
    }

    @Test
    public void bottomNavIsFixedOutsideScrollSurface() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.bottom_nav_shell);
            View shell = viewOf(scenario, R.id.bottom_nav_shell);
            assertNotNull(shell);
            assertFalse(isDescendantOf(shell, viewOf(scenario, R.id.home_list)));
        }
    }

    @Test
    public void addButtonIsHomeContentOutsideScrollSurfaceAndNotABottomTab() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_add_action);
            View button = viewOf(scenario, R.id.home_add_action);
            assertNotNull(button);
            View list = viewOf(scenario, R.id.home_list);
            View shell = viewOf(scenario, R.id.bottom_nav_shell);
            assertFalse(isDescendantOf(button, list));
            assertFalse("Add must not live in the bottom bar",
                    isDescendantOf(button, shell));
            ViewGroup items = (ViewGroup) viewOf(scenario, R.id.bottom_nav_items);
            assertEquals(4, items.getChildCount());

            // The sheet is raised by the same gesture, so it inherits the same rule: it is
            // neither a row in the scroll surface nor a tab in the dock.
            HomeActionsSheet.open(scenario);
            View sheet = viewOf(scenario, R.id.home_project_actions);
            assertNotNull(sheet);
            assertFalse(isDescendantOf(sheet, list));
            assertFalse(isDescendantOf(sheet, shell));
        }
    }

    private static void assertNoExtraScrollContainer(View view) {
        if (view instanceof ScrollView
                || view instanceof NestedScrollView
                || view instanceof HorizontalScrollView) {
            throw new AssertionError("unexpected scroll container: " + view.getClass());
        }
        if (view instanceof RecyclerView && view.getId() != R.id.home_list) {
            throw new AssertionError("unexpected RecyclerView: " + view.getId());
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                assertNoExtraScrollContainer(group.getChildAt(i));
            }
        }
    }

    private static boolean isDescendantOf(View child, View ancestor) {
        android.view.ViewParent parent = child.getParent();
        while (parent != null) {
            if (parent == ancestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private void awaitViewId(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (viewOf(scenario, viewId) != null) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertNotNull("view not found: " + viewId, viewOf(scenario, viewId));
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger current = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
            current.set(destinationOf(scenario));
            if (current.get() == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        org.junit.Assert.assertEquals(expected, current.get());
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicInteger id = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    id.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return id.get();
    }
}
