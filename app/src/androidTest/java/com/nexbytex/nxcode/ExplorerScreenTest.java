package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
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
import com.nexbytex.nxcode.ui.home.HomeAdapter;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class ExplorerScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void filesTabShowsEmptyStateAndAddAction() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario, "My Website");

            awaitViewVisible(scenario, R.id.files_empty_title);
            assertEquals(context().getString(R.string.files_empty_title),
                    textOf(scenario, R.id.files_empty_title));
            assertEquals(context().getString(R.string.files_empty_state),
                    textOf(scenario, R.id.files_empty_state));
            assertTrue(visibleOf(scenario, R.id.files_add));
            assertTrue(visibleOf(scenario, R.id.files_list));
        }
    }

    @Test
    public void newFileDialogRejectsInvalidNameAndAcceptsValidName() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario, "My Website");
            awaitViewVisible(scenario, R.id.files_empty_title);

            onView(withId(R.id.files_add)).perform(click());
            onView(withText(R.string.menu_new_file)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_new_folder)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_new_file)).perform(click());

            onView(withText(R.string.explorer_new_file_title)).check(matches(isDisplayed()));
            onView(withId(R.id.create_item_input)).perform(replaceText("bad/name"));
            onView(withText(R.string.explorer_action_create)).perform(click());

            // Invalid names keep the dialog open and surface the error in place.
            onView(withText(R.string.explorer_new_file_title)).check(matches(isDisplayed()));
            onView(withText(R.string.explorer_error_name_invalid))
                    .check(matches(isDisplayed()));

            onView(withId(R.id.create_item_input)).perform(replaceText("notes.js"));
            onView(withText(R.string.explorer_action_create)).perform(click());
            onView(withText(R.string.explorer_new_file_title)).check(doesNotExist());
        }
    }

    @Test
    public void newFolderActionOpensFolderDialogAndCancelClosesIt() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario, "My Website");
            awaitViewVisible(scenario, R.id.files_empty_title);

            onView(withId(R.id.files_add)).perform(click());
            onView(withText(R.string.menu_new_folder)).perform(click());

            onView(withText(R.string.explorer_new_folder_title)).check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).perform(click());
            onView(withText(R.string.explorer_new_folder_title)).check(doesNotExist());
        }
    }

    // ----------------------------------------------------------------- helpers

    private void openWorkspace(ActivityScenario<MainActivity> scenario, String rowName) {
        awaitDestination(scenario, R.id.homeFragment);
        awaitRows(scenario);
        assertTrue(clickRow(scenario, rowName));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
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
                if (list.getAdapter().getItemViewType(i) == HomeAdapter.TYPE_WORKSPACE) {
                    rows++;
                }
            }
            count.set(rows);
        });
        return count.get();
    }

    private boolean clickRow(ActivityScenario<MainActivity> scenario, String label) {
        AtomicBoolean clicked = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            androidx.recyclerview.widget.RecyclerView list =
                    activity.findViewById(R.id.home_list);
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (child.findViewById(R.id.row_name) != null
                        && containsText(child, label)) {
                    child.performClick();
                    clicked.set(true);
                    return;
                }
            }
        });
        return clicked.get();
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
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(viewId);
            if (view != null && view.getText() != null) {
                value.set(view.getText().toString());
            }
        });
        return value.get();
    }

    private boolean visibleOf(ActivityScenario<MainActivity> scenario, int viewId) {
        return visibilityOf(scenario, viewId) == View.VISIBLE;
    }

    private int visibilityOf(ActivityScenario<MainActivity> scenario, int viewId) {
        final int[] value = {View.GONE};
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            value[0] = view == null ? View.GONE : view.getVisibility();
        });
        return value[0];
    }

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (visibilityOf(scenario, viewId) == View.VISIBLE) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals("view not visible: " + viewId, View.VISIBLE,
                visibilityOf(scenario, viewId));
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
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destinationOf(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, destinationOf(scenario));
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
