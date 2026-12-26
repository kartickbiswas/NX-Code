package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class HomeContextMenuTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void projectContextMenuMatchesRequiredItemsAndExcludesDescription() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitRows(scenario);
            openMenu(scenario, "My Website");
            onView(withText(R.string.menu_open)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_rename)).check(matches(isDisplayed()));
            onView(withText(R.string.screen_project_settings))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_project_details))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_refresh)).check(matches(isDisplayed()));
            // Seeded demo workspaces are registry-only records: they can be unregistered
            // but never promise to delete files that do not belong to a reachable folder.
            onView(withText(R.string.menu_remove_record)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_delete)).check(doesNotExist());
            onView(withText("Description")).check(doesNotExist());
            pressBack();
        }
    }

    @Test
    public void missingProjectContextMenuMatchesRequiredItemsAndExcludesDescription() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitRows(scenario);
            // The header, search, and dashboard items can push the missing workspace
            // row off-screen (e.g. in landscape); scroll to the end so it is attached.
            scrollListToEnd(scenario);
            openMenu(scenario, "Old Site");
            onView(withText(R.string.screen_project_settings))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_project_details))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_locate_folder)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_refresh)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_remove_record)).check(matches(isDisplayed()));
            onView(withText("Description")).check(doesNotExist());
            pressBack();
        }
    }

    @Test
    public void missingProjectRowOpensRecoveryDialogInsteadOfIde() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            awaitRows(scenario);
            scrollListToEnd(scenario);
            onView(withText("Old Site")).perform(click());
            onView(withText(R.string.recovery_missing_message)).check(matches(isDisplayed()));
            assertEquals(R.id.homeFragment, destinationOf(scenario));
            pressBack();
        }
    }

    private void openMenu(ActivityScenario<MainActivity> scenario, String rowName) {
        Context context = context();
        onView(withContentDescription(context.getString(R.string.row_actions_cd, rowName)))
                .perform(click());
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

    private void awaitRows(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger count = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
            count.set(rowCount(scenario));
            if (count.get() == 4) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(4, count.get());
    }

    private int rowCount(ActivityScenario<MainActivity> scenario) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            androidx.recyclerview.widget.RecyclerView list =
                    activity.findViewById(R.id.home_list);
            if (list == null || list.getAdapter() == null) {
                return;
            }
            int rows = 0;
            for (int i = 0; i < list.getAdapter().getItemCount(); i++) {
                if (list.getAdapter().getItemViewType(i)
                        == com.nexbytex.nxcode.ui.home.HomeAdapter.TYPE_WORKSPACE) {
                    rows++;
                }
            }
            count.set(rows);
        });
        return count.get();
    }

    private void scrollListToEnd(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            androidx.recyclerview.widget.RecyclerView list =
                    activity.findViewById(R.id.home_list);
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
        java.util.concurrent.atomic.AtomicBoolean attached =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        scenario.onActivity(activity -> {
            androidx.recyclerview.widget.RecyclerView list =
                    activity.findViewById(R.id.home_list);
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
