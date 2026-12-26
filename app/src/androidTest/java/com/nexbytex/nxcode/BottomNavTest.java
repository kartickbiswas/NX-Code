package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class BottomNavTest {

    private static final long TIMEOUT_MS = 5000L;

    /** Exactly four destinations carry the top-level selected state. */
    private static final int[] NAV_ITEMS = {
            R.id.nav_home,
            R.id.nav_projects,
            R.id.nav_plugins,
            R.id.nav_settings
    };

    private static final int[] TOP_LEVEL_ITEMS = {
            R.id.nav_projects,
            R.id.nav_plugins,
            R.id.nav_settings
    };

    private static final int[] TOP_LEVEL_DESTINATIONS = {
            R.id.projectsFragment,
            R.id.pluginsFragment,
            R.id.globalSettingsFragment
    };

    @Test
    public void homeIsSelectedAndBottomNavVisibleOnHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_home));
            assertFalse(isSelected(scenario, R.id.nav_projects));
            assertOnlySelected(scenario, R.id.nav_home);
        }
    }

    @Test
    public void projectsItemOpensProjectsScreen() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_projects));
            assertOnlySelected(scenario, R.id.nav_projects);
        }
    }

    @Test
    public void homeSheetCreateOpensNestedScreenAndReturnsHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            HomeActionsSheet.pick(scenario, R.id.home_new_project);
            awaitDestination(scenario, R.id.createProjectFragment);
            assertFalse("Create is content, not a fifth tab", isBottomNavVisible(scenario));
            assertOnlySelected(scenario, View.NO_ID);
            pressBack(scenario);
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertOnlySelected(scenario, R.id.nav_home);
        }
    }

    @Test
    public void projectsContentCreateReturnsToProjects() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            clickView(scenario, R.id.projects_new_project);
            awaitDestination(scenario, R.id.createProjectFragment);
            assertFalse(isBottomNavVisible(scenario));
            assertOnlySelected(scenario, View.NO_ID);
            pressBack(scenario);
            awaitDestination(scenario, R.id.projectsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertOnlySelected(scenario, R.id.nav_projects);
        }
    }

    @Test
    public void pluginsItemOpensPluginsScreen() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_plugins);
            awaitDestination(scenario, R.id.pluginsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_plugins));
            assertOnlySelected(scenario, R.id.nav_plugins);
            assertEquals(context().getString(R.string.explore_title),
                    toolbarTitle(scenario));
            assertNotNull("store list: ", viewOf(scenario, R.id.explore_list));
        }
    }

    @Test
    public void settingsItemOpensGlobalSettings() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_settings));
            assertOnlySelected(scenario, R.id.nav_settings);
        }
    }

    @Test
    public void everyTopLevelDestinationShowsBarAndKeepsSelectionExclusive() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            for (int i = 0; i < TOP_LEVEL_ITEMS.length; i++) {
                clickView(scenario, TOP_LEVEL_ITEMS[i]);
                awaitDestination(scenario, TOP_LEVEL_DESTINATIONS[i]);
                assertTrue("bar visible on " + TOP_LEVEL_DESTINATIONS[i],
                        isBottomNavVisible(scenario));
                assertOnlySelected(scenario, TOP_LEVEL_ITEMS[i]);
            }
            clickView(scenario, R.id.nav_home);
            awaitDestination(scenario, R.id.homeFragment);
            assertOnlySelected(scenario, R.id.nav_home);
        }
    }

    @Test
    public void systemBackFromEveryTopLevelDestinationReturnsHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            for (int i = 0; i < TOP_LEVEL_ITEMS.length; i++) {
                clickView(scenario, TOP_LEVEL_ITEMS[i]);
                awaitDestination(scenario, TOP_LEVEL_DESTINATIONS[i]);
                pressBack(scenario);
                awaitDestination(scenario, R.id.homeFragment);
                assertTrue(isBottomNavVisible(scenario));
                assertOnlySelected(scenario, R.id.nav_home);
            }
        }
    }

    @Test
    public void homeItemReturnsToHomeFromProjects() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            clickView(scenario, R.id.nav_home);
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(isSelected(scenario, R.id.nav_home));
        }
    }

    @Test
    public void settingsPluginsRowStaysNestedUnderSettings() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_plugins);
            awaitDestination(scenario, R.id.pluginsSettingsFragment);
            assertFalse("nested settings screen keeps the bar hidden",
                    isBottomNavVisible(scenario));
            assertFalse(isSelected(scenario, R.id.nav_plugins));

            pressBack(scenario);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_settings));
        }
    }

    @Test
    public void pluginsTabHidesToolbarBackWhileSettingsEntryKeepsIt() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_plugins);
            awaitDestination(scenario, R.id.pluginsFragment);
            assertNullNavigationIcon(scenario);

            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_plugins);
            awaitDestination(scenario, R.id.pluginsSettingsFragment);
            assertNotNullNavigationIcon(scenario);
        }
    }

    @Test
    public void bottomNavIsHiddenOnIdeScreen() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            clickView(scenario, R.id.nav_home);
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(isBottomNavVisible(scenario));
            openIdeFromRow(scenario);
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            assertFalse(isBottomNavVisible(scenario));
        }
    }

    @Test
    public void bottomNavIsVisibleDuringLaunchFlowOnlyAfterHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(isBottomNavVisible(scenario));
        }
    }

    @Test
    public void bottomNavHasFourEqualLabeledItemsInsideInsetSafeGlass() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            scenario.onActivity(activity -> {
                View shell = activity.findViewById(R.id.bottom_nav_shell);
                android.view.ViewGroup items = activity.findViewById(R.id.bottom_nav_items);
                assertNotNull(items.getBackground());
                assertEquals(4, items.getChildCount());
                String[] labels = {"Home", "Project", "Store", "Settings"};
                int width = items.getChildAt(0).getWidth();
                for (int i = 0; i < items.getChildCount(); i++) {
                    android.view.ViewGroup item = (android.view.ViewGroup) items.getChildAt(i);
                    assertEquals(NAV_ITEMS[i], item.getId());
                    assertEquals(labels[i], item.getContentDescription().toString());
                    assertEquals(labels[i], ((TextView) item.getChildAt(1)).getText().toString());
                    assertNotNull(item.getChildAt(0));
                    assertTrue(Math.abs(width - item.getWidth()) <= 1);
                    assertTrue(item.getHeight() >= activity.getResources()
                            .getDimensionPixelSize(R.dimen.nx_touch_target_min));
                }
                androidx.core.view.WindowInsetsCompat insets =
                        androidx.core.view.ViewCompat.getRootWindowInsets(shell);
                assertNotNull(insets);
                int bottom = insets.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
                assertTrue(shell.getPaddingBottom() >= bottom + activity.getResources()
                        .getDimensionPixelSize(R.dimen.nx_spacing_xs));
                assertTrue(shell.getPaddingLeft() > 0);
                int padding = shell.getPaddingBottom();
                androidx.core.view.ViewCompat.dispatchApplyWindowInsets(shell, insets);
                assertEquals("insets are not accumulated", padding, shell.getPaddingBottom());
            });
        }
    }

    private void assertOnlySelected(ActivityScenario<MainActivity> scenario, int activeId) {
        for (int item : NAV_ITEMS) {
            assertEquals("selected state of item " + item, item == activeId,
                    isSelected(scenario, item));
        }
    }

    private void openIdeFromRow(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean clicked = new AtomicBoolean(false);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline && !clicked.get()) {
            scenario.onActivity(activity -> {
                androidx.recyclerview.widget.RecyclerView list =
                        activity.findViewById(R.id.home_list);
                if (list == null) {
                    return;
                }
                for (int i = 0; i < list.getChildCount(); i++) {
                    View child = list.getChildAt(i);
                    if (child.findViewById(R.id.row_name) != null) {
                        child.performClick();
                        clicked.set(true);
                        return;
                    }
                }
            });
            if (!clicked.get()) {
                SystemClock.sleep(100);
            }
        }
        assertTrue(clicked.get());
    }

    private void pressBack(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
    }

    private void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            assertNotNull("view " + viewId, view);
            view.performClick();
        });
    }

    private String toolbarTitle(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            androidx.appcompat.widget.Toolbar toolbar =
                    activity.findViewById(R.id.screen_toolbar);
            CharSequence title = toolbar == null ? null : toolbar.getTitle();
            value.set(title == null ? "" : title.toString());
        });
        return value.get();
    }

    private void assertNullNavigationIcon(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean absent = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            androidx.appcompat.widget.Toolbar toolbar =
                    activity.findViewById(R.id.screen_toolbar);
            absent.set(toolbar != null && toolbar.getNavigationIcon() == null);
        });
        assertTrue("top-level plugins has no toolbar back", absent.get());
    }

    private void assertNotNullNavigationIcon(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean present = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            androidx.appcompat.widget.Toolbar toolbar =
                    activity.findViewById(R.id.screen_toolbar);
            present.set(toolbar != null && toolbar.getNavigationIcon() != null);
        });
        assertTrue("settings plugins keeps toolbar back", present.get());
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private boolean isBottomNavVisible(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean visible = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View shell = activity.findViewById(R.id.bottom_nav_shell);
            visible.set(shell != null && shell.getVisibility() == View.VISIBLE);
        });
        return visible.get();
    }

    private boolean isSelected(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean selected = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View item = activity.findViewById(viewId);
            selected.set(item != null && item.isSelected());
        });
        return selected.get();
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
