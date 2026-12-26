package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.open.OpenExistingProjectFragment;
import com.nexbytex.nxcode.ui.open.OpenExistingProjectViewModel;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class OpenExistingProjectScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void openExistingScreenShowsEmptyStateAndHidesBottomNav() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openExistingScreen(scenario);
            awaitDestination(scenario, R.id.openExistingProjectFragment);

            assertFalse(bottomNavVisible(scenario));
            assertEquals(context().getString(R.string.screen_open_existing_project),
                    toolbarTitle(scenario));
            assertNotNull(viewOf(scenario, R.id.open_section_folder));
            assertNotNull(viewOf(scenario, R.id.open_select_folder));
            assertNotNull(viewOf(scenario, R.id.open_section_selected));
            assertNotNull(viewOf(scenario, R.id.open_section_info));
            assertNotNull(viewOf(scenario, R.id.open_section_status));
            assertNotNull(viewOf(scenario, R.id.open_action));

            assertEquals(context().getString(R.string.open_no_folder),
                    textOf(scenario, R.id.open_selected_title));
            assertEquals(context().getString(R.string.open_no_folder_hint),
                    textOf(scenario, R.id.open_selected_hint));
            assertEquals(context().getString(R.string.open_value_empty),
                    textOf(scenario, R.id.open_info_name));
            assertEquals(context().getString(R.string.open_value_empty),
                    textOf(scenario, R.id.open_info_type));
            assertEquals(context().getString(R.string.open_value_empty),
                    textOf(scenario, R.id.open_info_location));
            assertEquals(context().getString(R.string.open_status_empty),
                    textOf(scenario, R.id.open_status_message));
            assertEquals(context().getString(R.string.open_status_hint),
                    textOf(scenario, R.id.open_status_hint));
            assertFalse(enabledOf(scenario, R.id.open_action));
        }
    }

    @Test
    public void selectFolderWithoutPermissionShowsErrorAndKeepsActionDisabled() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openExistingScreen(scenario);
            awaitDestination(scenario, R.id.openExistingProjectFragment);

            // Drives the same path the SAF picker result takes, with a folder that has
            // no persisted permission, so no system picker window is needed.
            scenario.onActivity(activity -> {
                OpenExistingProjectViewModel viewModel = viewModelOf(activity);
                assertNotNull(viewModel);
                viewModel.selectFolder(
                        "content://com.android.externalstorage.documents/tree/fake%3Aungranted");
            });

            awaitText(scenario, R.id.open_status_message,
                    context().getString(R.string.workspace_error_permission));
            assertFalse(enabledOf(scenario, R.id.open_action));
            assertEquals(context().getString(R.string.open_no_folder),
                    textOf(scenario, R.id.open_selected_title));
            assertEquals(context().getString(R.string.open_value_empty),
                    textOf(scenario, R.id.open_info_name));
        }
    }

    @Test
    public void backButtonReturnsToHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openExistingScreen(scenario);
            awaitDestination(scenario, R.id.openExistingProjectFragment);
            onView(withContentDescription(R.string.back_cd)).perform(click());
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(bottomNavVisible(scenario));
            assertTrue(HomeActionsSheet.onScreen(scenario, R.id.home_add_action));
            assertFalse("sheet must not stay raised over Home",
                    HomeActionsSheet.onScreen(scenario, R.id.home_open_existing));
        }
    }

    /** The import screen is reached through the add button's sheet, like a user reaches it. */
    private void openExistingScreen(ActivityScenario<MainActivity> scenario) {
        HomeActionsSheet.pick(scenario, R.id.home_open_existing);
    }

    private boolean enabledOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<Boolean> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            value.set(view != null && view.isEnabled());
        });
        return value.get();
    }

    private String textOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(viewId);
            value.set(view == null || view.getText() == null
                    ? "" : view.getText().toString());
        });
        return value.get();
    }

    private String toolbarTitle(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            Toolbar toolbar = activity.findViewById(R.id.screen_toolbar);
            CharSequence title = toolbar == null ? null : toolbar.getTitle();
            value.set(title == null ? "" : title.toString());
        });
        return value.get();
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private boolean bottomNavVisible(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Boolean> visible = new AtomicReference<>(false);
        scenario.onActivity(activity -> {
            View shell = activity.findViewById(R.id.bottom_nav_shell);
            visible.set(shell != null && shell.getVisibility() == View.VISIBLE);
        });
        return visible.get();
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

    private OpenExistingProjectViewModel viewModelOf(MainActivity activity) {
        NavHostFragment navHost = (NavHostFragment) activity.getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHost == null) {
            return null;
        }
        for (Fragment fragment : navHost.getChildFragmentManager().getFragments()) {
            if (fragment instanceof OpenExistingProjectFragment) {
                return new ViewModelProvider(fragment).get(OpenExistingProjectViewModel.class);
            }
        }
        return null;
    }

    private void awaitText(ActivityScenario<MainActivity> scenario, int viewId,
                           String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (expected.equals(textOf(scenario, viewId))) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, textOf(scenario, viewId));
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destinationOf(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, destinationOf(scenario));
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicInteger current = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }
}
