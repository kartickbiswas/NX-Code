package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.common.ProjectTypes;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class ProjectSettingsScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void showsRecordValuesInRows() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openProjectSettings(scenario, "My Website");

            awaitSubtitle(scenario, R.id.project_settings_name, "My Website");
            assertEquals("ws-001", subtitleOf(scenario, R.id.project_settings_id));
            assertEquals("#001", subtitleOf(scenario, R.id.project_settings_number));
            assertEquals(ProjectTypes.labelForType(context().getResources(),
                    WorkspaceRecord.TYPE_WEBSITE), subtitleOf(scenario, R.id.project_settings_type));
            assertEquals(View.VISIBLE,
                    visibilityOf(scenario, R.id.project_settings_config_empty));
            assertEquals(View.VISIBLE,
                    visibilityOf(scenario, R.id.project_settings_settings_empty));
            assertNotNull(viewOf(scenario, R.id.project_settings_location));
        }
    }

    @Test
    public void renameDialogPersistsToRegistry() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openProjectSettings(scenario, "My Website");
            awaitSubtitle(scenario, R.id.project_settings_name, "My Website");

            try {
                onView(withId(R.id.project_settings_name)).perform(click());
                onView(withText(R.string.project_settings_dialog_name))
                        .check(matches(isDisplayed()));
                onView(isAssignableFrom(EditText.class)).perform(replaceText("Renamed Site"));
                onView(withText(R.string.project_settings_save)).perform(click());

                awaitSubtitle(scenario, R.id.project_settings_name, "Renamed Site");
                assertNotNull(((NxCodeApplication) context()).getWorkspaceRepository()
                        .getById("ws-001"));
                assertEquals("Renamed Site",
                        ((NxCodeApplication) context()).getWorkspaceRepository()
                                .getById("ws-001").getName());
                assertEquals("#001", subtitleOf(scenario, R.id.project_settings_number));
                assertEquals("ws-001",
                        ((NxCodeApplication) context()).getWorkspaceRepository()
                                .getById("ws-001").getId());
            } finally {
                WorkspaceRecord current = ((NxCodeApplication) context())
                        .getWorkspaceRepository().getById("ws-001");
                if (current != null && !"My Website".equals(current.getName())) {
                    onView(withId(R.id.project_settings_name)).perform(click());
                    onView(isAssignableFrom(EditText.class)).perform(replaceText("My Website"));
                    onView(withText(R.string.project_settings_save)).perform(click());
                    awaitSubtitle(scenario, R.id.project_settings_name, "My Website");
                }
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    private void openProjectSettings(ActivityScenario<MainActivity> scenario, String rowName) {
        awaitDestination(scenario, R.id.homeFragment);
        awaitRows(scenario);
        onView(withContentDescription(
                context().getString(R.string.row_actions_cd, rowName))).perform(click());
        onView(withText(R.string.screen_project_settings)).perform(click());
        awaitDestination(scenario, R.id.projectSettingsFragment);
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

    private String subtitleOf(ActivityScenario<MainActivity> scenario, int rowId) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            View row = activity.findViewById(rowId);
            TextView subtitle = row == null ? null : row.findViewById(R.id.settings_row_subtitle);
            if (subtitle != null && subtitle.getText() != null) {
                value.set(subtitle.getText().toString());
            }
        });
        return value.get();
    }

    private void awaitSubtitle(ActivityScenario<MainActivity> scenario, int rowId,
                               String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (expected.equals(subtitleOf(scenario, rowId))) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, subtitleOf(scenario, rowId));
    }

    private int visibilityOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<Integer> value = new AtomicReference<>(View.GONE);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            value.set(view == null ? View.GONE : view.getVisibility());
        });
        return value.get();
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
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
