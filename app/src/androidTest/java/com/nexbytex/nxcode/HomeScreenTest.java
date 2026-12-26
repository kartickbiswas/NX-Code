package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.clearText;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeText;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.recyclerview.widget.RecyclerView;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.ui.home.HomeAdapter;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class HomeScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void homeLoadsWithFourSeededProjectsAndDashboard() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitItemCount(scenario, 4);
            assertTrue(hasRow(scenario, "My Website"));
            assertTrue(hasRow(scenario, "NX Code App"));
            assertTrue(hasRow(scenario, "Portfolio Website"));
            assertTrue(hasRow(scenario, "#001"));
            assertTrue(hasRow(scenario, "#002"));
            assertTrue(hasRow(scenario, "Website"));
            assertTrue(hasRow(scenario, "Android"));
            assertTrue(hasRow(scenario, "Ready"));
            // The header, search, and dashboard items can push the last workspace row
            // off-screen (e.g. in landscape); scroll to the end so it is attached.
            scrollListToEnd(scenario);
            assertTrue(hasRow(scenario, "Old Site"));
            assertTrue(hasRow(scenario, "Missing"));
        }
    }

    @Test
    public void homeShowsWorkspaceHeadingTitle() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_title);
            assertEquals("Your Workspace", textOf(scenario, R.id.home_title));
        }
    }

    @Test
    public void homeShowsWorkspaceHeadingSubtitle() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_subtitle);
            assertEquals("Build, manage, and develop your projects",
                    textOf(scenario, R.id.home_subtitle));
        }
    }

    @Test
    public void homeOverviewShowsTotalProjectsCount() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.metric_total_value);
            int repositoryCount = repositoryCount();
            assertTrue(repositoryCount > 0);
            assertEquals(String.valueOf(repositoryCount),
                    textOf(scenario, R.id.metric_total_value));
            assertTrue(overviewTexts(scenario).contains("Total Projects"));
        }
    }

    @Test
    public void continueCardShowsLastOpenedReadyWorkspace() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.home_overview);
            String expected = expectedContinueProjectName();
            View card = viewOf(scenario, R.id.home_overview);
            assertNotNull(card);
            if (expected == null) {
                assertEquals("Continue must stay hidden without a real opened project",
                        View.GONE, card.getVisibility());
                return;
            }
            assertEquals(View.VISIBLE, card.getVisibility());
            assertEquals(expected, textOf(scenario, R.id.home_continue_name));
            assertTrue(overviewTexts(scenario).contains(context().getString(
                    R.string.home_continue_label)));
            assertFalse(overviewTexts(scenario).contains("Overview"));
        }
    }

    @Test
    public void homeOverviewHasNoPlaceholderStatuses() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.metric_total_value);
            Set<String> texts = overviewTexts(scenario);
            for (String placeholder : new String[]{"Not configured", "Local", "Backup",
                    "Storage", "Active Project", "Active"}) {
                assertFalse("placeholder metric survived: " + placeholder,
                        texts.contains(placeholder));
            }
        }
    }

    @Test
    public void homeOverviewDoesNotShowReadyMetric() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.metric_total_value);
            assertFalse(overviewTexts(scenario).contains("Ready"));
        }
    }

    @Test
    public void homeOverviewDoesNotShowMissingMetric() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.metric_total_value);
            assertFalse(overviewTexts(scenario).contains("Missing"));
        }
    }

    @Test
    public void homeOverviewDoesNotShowRecentMetric() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitViewId(scenario, R.id.metric_total_value);
            assertFalse(overviewTexts(scenario).contains("Recent"));
        }
    }

    @Test
    public void searchFiltersProjectsList() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitItemCount(scenario, 4);
            onView(withId(R.id.home_search_input)).perform(click(), typeText("portfolio"));
            awaitItemCount(scenario, 1);
            assertTrue(hasRow(scenario, "Portfolio Website"));
            onView(withId(R.id.home_search_input)).perform(clearText());
            awaitItemCount(scenario, 4);
            assertTrue(hasRow(scenario, "My Website"));
        }
    }

    @Test
    public void searchWithNoMatchesShowsNoMatchInsideScrollList() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitItemCount(scenario, 4);
            onView(withId(R.id.home_search_input)).perform(click(), typeText("zzzzzz"));
            awaitItemCount(scenario, 0);
            awaitViewId(scenario, R.id.home_no_match);
            View noMatch = viewOf(scenario, R.id.home_no_match);
            assertNotNull(noMatch);
            assertEquals(View.VISIBLE, noMatch.getVisibility());
            assertTrue(isDescendantOf(noMatch, viewOf(scenario, R.id.home_list)));
            onView(withId(R.id.home_search_input)).perform(clearText());
            awaitItemCount(scenario, 4);
        }
    }

    @Test
    public void rowOpensIdeWorkspaceWithSelectedWorkspaceId() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitItemCount(scenario, 4);
            // Target the row title: the dashboard header also renders the active
            // project name, so a text-only match would tap the header instead.
            onView(allOf(withId(R.id.row_name), withText("NX Code App"))).perform(click());
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            assertEquals("ws-002", workspaceIdOf(scenario));
        }
    }

    @Test
    public void overflowOpensProjectSettingsWithSelectedWorkspaceId() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitItemCount(scenario, 4);
            onView(withContentDescription(context().getString(R.string.row_actions_cd,
                    "My Website"))).perform(click());
            onView(withText(R.string.screen_project_settings)).perform(click());
            awaitDestination(scenario, R.id.projectSettingsFragment);
            assertEquals("ws-001", workspaceIdOf(scenario));
        }
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private int repositoryCount() {
        return ((NxCodeApplication) context()).getWorkspaceRepository().getAll().size();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    private boolean hasRow(ActivityScenario<MainActivity> scenario, String label) {
        AtomicBoolean found = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.home_list);
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                if (containsText(list.getChildAt(i), label)) {
                    found.set(true);
                    return;
                }
            }
        });
        return found.get();
    }

    private String expectedContinueProjectName() {
        WorkspaceRecord best = null;
        for (WorkspaceRecord record
                : ((NxCodeApplication) context()).getWorkspaceRepository().getAll()) {
            if (record.getLastOpenedAt() <= 0
                    || record.getStatus() != WorkspaceStatus.READY) {
                continue;
            }
            if (best == null || record.getLastOpenedAt() > best.getLastOpenedAt()) {
                best = record;
            }
        }
        return best == null ? null : best.getName();
    }

    private void scrollListToEnd(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.home_list);
            if (list == null || list.getAdapter() == null) {
                return;
            }
            list.scrollToPosition(list.getAdapter().getItemCount() - 1);
        });
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (lastRowAttached(scenario)) {
                return;
            }
            SystemClock.sleep(100);
        }
    }

    private boolean lastRowAttached(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean attached = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.home_list);
            if (list == null || list.getAdapter() == null || list.getChildCount() == 0) {
                return;
            }
            int lastIndex = list.getAdapter().getItemCount() - 1;
            int lastLaidOut = list.getChildAdapterPosition(
                    list.getChildAt(list.getChildCount() - 1));
            attached.set(lastLaidOut == lastIndex);
        });
        return attached.get();
    }

    private static boolean containsText(View root, String label) {
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.toString().contains(label)) {
                return true;
            }
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), label)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String textOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(viewId);
            if (view != null) {
                value.set(view.getText().toString());
            }
        });
        return value.get();
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private Set<String> overviewTexts(ActivityScenario<MainActivity> scenario) {
        Set<String> texts = new HashSet<>();
        scenario.onActivity(activity -> collectTexts(activity.findViewById(R.id.home_overview),
                texts));
        return texts;
    }

    private static void collectTexts(View view, Set<String> out) {
        if (view == null) {
            return;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null) {
                out.add(text.toString());
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectTexts(group.getChildAt(i), out);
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

    private String workspaceIdOf(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentBackStackEntry() != null
                        && controller.getCurrentBackStackEntry().getArguments() != null) {
                    value.set(controller.getCurrentBackStackEntry().getArguments()
                            .getString(NavArgs.WORKSPACE_ID));
                }
            }
        });
        return value.get();
    }

    private void awaitItemCount(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger count = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
            count.set(workspaceItemCountOf(scenario));
            if (count.get() == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, count.get());
    }

    private int workspaceItemCountOf(ActivityScenario<MainActivity> scenario) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.home_list);
            if (list == null || list.getAdapter() == null) {
                return;
            }
            int workspaceCount = 0;
            for (int i = 0; i < list.getAdapter().getItemCount(); i++) {
                if (list.getAdapter().getItemViewType(i) == HomeAdapter.TYPE_WORKSPACE) {
                    workspaceCount++;
                }
            }
            count.set(workspaceCount);
        });
        return count.get();
    }

    private void awaitViewId(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBoolean present = new AtomicBoolean(false);
            scenario.onActivity(activity ->
                    present.set(activity.findViewById(viewId) != null));
            if (present.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
        AtomicBoolean present = new AtomicBoolean(false);
        scenario.onActivity(activity -> present.set(activity.findViewById(viewId) != null));
        assertTrue("view not found: " + viewId, present.get());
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
        assertEquals(expected, current.get());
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
