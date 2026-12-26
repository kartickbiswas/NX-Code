package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class CreateButtonTest {

    private static final long TIMEOUT_MS = 5000L;

    /**
     * Home used to spend a row of height on two stacked buttons. The actions now hang off one
     * floating button, so the button carries the contract: big enough to hit, round, floating
     * over the list rather than inside it, and never a fifth tab in the dock.
     */
    @Test
    public void addButtonIsAFloatingTouchTargetOutsideTheListAndDock() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            View button = HomeActionsSheet.view(scenario, R.id.home_add_action);
            assertNotNull(button);
            assertTrue(button.isShown());
            assertEquals(button.getWidth(), button.getHeight());
            assertTrue(button.getWidth() >= context().getResources()
                    .getDimensionPixelSize(R.dimen.nx_touch_target_min));
            scenario.onActivity(activity -> {
                View fab = activity.findViewById(R.id.home_add_action);
                assertFalse("Add must not live in the bottom bar",
                        isDescendantOf(fab, activity.findViewById(R.id.bottom_nav_shell)));
                assertFalse("Add must float over the list, not scroll inside it",
                        isDescendantOf(fab, activity.findViewById(R.id.home_list)));
            });
        }
    }

    /**
     * The sheet starts closed — an action that is not on screen must not be tappable — and every
     * row in it has to say what it does, carry a glyph, and clear the touch target.
     */
    @Test
    public void sheetRowsAreClosedUntilTheAddButtonRaisesThem() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            assertFalse("sheet must not start open",
                    HomeActionsSheet.onScreen(scenario, R.id.home_new_project));
            HomeActionsSheet.open(scenario);
            assertSheetRow(scenario, R.id.home_new_project, R.string.home_new_project);
            assertSheetRow(scenario, R.id.home_open_existing, R.string.home_open_existing);
            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.home_project_actions);
                assertFalse(isDescendantOf(container, activity.findViewById(R.id.bottom_nav_shell)));
                assertFalse(isDescendantOf(container, activity.findViewById(R.id.home_list)));
            });
        }
    }

    @Test
    public void homeCreateOpensNestedFormAndBackReturnsHome() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            HomeActionsSheet.pick(scenario, R.id.home_new_project);
            awaitDestination(scenario, R.id.createProjectFragment);
            scenario.onActivity(activity -> assertEquals(View.GONE,
                    activity.findViewById(R.id.bottom_nav_shell).getVisibility()));
            back(scenario);
            awaitDestination(scenario, R.id.homeFragment);
            scenario.onActivity(activity -> assertTrue(activity.findViewById(R.id.nav_home).isSelected()));
        }
    }

    @Test
    public void projectsCreateOpensFormAndBackReturnsProjects() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            click(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            click(scenario, R.id.projects_new_project);
            awaitDestination(scenario, R.id.createProjectFragment);
            scenario.onActivity(activity -> assertEquals(View.GONE,
                    activity.findViewById(R.id.bottom_nav_shell).getVisibility()));
            back(scenario);
            awaitDestination(scenario, R.id.projectsFragment);
            scenario.onActivity(activity -> assertTrue(activity.findViewById(R.id.nav_projects).isSelected()));
        }
    }

    @Test
    public void homeOpenExistingStillOpensFolderImport() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            HomeActionsSheet.pick(scenario, R.id.home_open_existing);
            awaitDestination(scenario, R.id.openExistingProjectFragment);
            back(scenario);
            awaitDestination(scenario, R.id.homeFragment);
        }
    }

    @Test
    public void projectsOpenExistingReturnsToProjects() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            click(scenario, R.id.nav_projects);
            awaitDestination(scenario, R.id.projectsFragment);
            click(scenario, R.id.projects_open_existing);
            awaitDestination(scenario, R.id.openExistingProjectFragment);
            back(scenario);
            awaitDestination(scenario, R.id.projectsFragment);
        }
    }

    /** The button replaces the old fixed action block, so it has to stay put while the list moves. */
    @Test
    public void addButtonStaysFixedWhileHomeScrolls() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            scenario.onActivity(activity -> {
                View button = activity.findViewById(R.id.home_add_action);
                int[] before = new int[2];
                button.getLocationOnScreen(before);
                RecyclerView list = activity.findViewById(R.id.home_list);
                list.scrollBy(0, 600);
                int[] after = new int[2];
                button.getLocationOnScreen(after);
                assertEquals(before[0], after[0]);
                assertEquals(before[1], after[1]);
                assertTrue(button.isShown());
            });
            HomeActionsSheet.pick(scenario, R.id.home_new_project);
            awaitDestination(scenario, R.id.createProjectFragment);
        }
    }

    /**
     * A sheet is modal, so both ways out have to close the sheet instead of the screen behind it.
     * Leaving Home on a back press while the sheet was open would be the bug here.
     */
    @Test
    public void backPressAndDimTapCloseTheSheetWithoutLeavingHome() {
        prepare();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            HomeActionsSheet.open(scenario);
            back(scenario);
            HomeActionsSheet.awaitOffScreen(scenario, R.id.home_new_project);
            awaitDestination(scenario, R.id.homeFragment);

            HomeActionsSheet.open(scenario);
            click(scenario, R.id.home_actions_scrim);
            HomeActionsSheet.awaitOffScreen(scenario, R.id.home_new_project);
            awaitDestination(scenario, R.id.homeFragment);
        }
    }

    private void assertSheetRow(ActivityScenario<MainActivity> scenario, int rowId,
                               int labelRes) {
        View row = HomeActionsSheet.view(scenario, rowId);
        assertNotNull(row);
        assertTrue("row " + rowId + " is not on screen",
                HomeActionsSheet.onScreen(scenario, rowId));
        assertTrue(row.getWidth() > row.getHeight());
        assertTrue("row " + rowId + " is under the touch target",
                row.getHeight() >= context().getResources()
                        .getDimensionPixelSize(R.dimen.nx_touch_target_min));
        TextView label = row.findViewById(R.id.settings_row_title);
        assertNotNull(label);
        assertEquals(context().getString(labelRes), label.getText().toString());
        ImageView glyph = row.findViewById(R.id.settings_row_icon);
        assertNotNull(glyph);
        // The glyph is set from the row's own styleable, so only its presence is checkable here.
        assertEquals(View.VISIBLE, glyph.getVisibility());
        assertNotNull(glyph.getDrawable());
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

    private void prepare() {
        Context context = ApplicationProvider.getApplicationContext();
        LaunchPrefs.setSetupCompleted(context, true);
        LaunchPrefs.clearLastWorkspaceId(context);
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void click(ActivityScenario<MainActivity> scenario, int id) {
        HomeActionsSheet.click(scenario, id);
    }

    private void back(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        AtomicInteger current = new AtomicInteger(-1);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager()
                        .findFragmentById(R.id.nav_host_fragment);
                assertNotNull(host);
                if (host.getNavController().getCurrentDestination() != null) {
                    current.set(host.getNavController().getCurrentDestination().getId());
                }
            });
            if (current.get() == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current.get());
    }
}
