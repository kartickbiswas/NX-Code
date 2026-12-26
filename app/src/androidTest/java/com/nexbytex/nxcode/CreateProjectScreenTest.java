package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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

import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.ui.create.CreateProjectFragment;
import com.nexbytex.nxcode.ui.create.CreateProjectViewModel;
import com.nexbytex.nxcode.ui.common.ProjectTypes;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class CreateProjectScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String COMMUNITY_TYPE_ID = "community.formatter";
    private static final String COMMUNITY_PROJECT_TYPE = "formatter";

    private static final String COMMUNITY_TYPE_MANIFEST = "{"
            + "\"id\":\"" + COMMUNITY_TYPE_ID + "\","
            + "\"name\":\"Formatter\","
            + "\"version\":\"1.0.0\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"extensions\":[{\"point\":\"projectType\",\"id\":\"formatterType\","
            + "\"data\":{\"type\":\"formatter\",\"label\":\"Formatter Project\"}}]"
            + "}";

    @Test
    public void createProjectScreenShowsFormAsNestedScreen() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openCreateScreen(scenario);
            awaitDestination(scenario, R.id.createProjectFragment);

            assertFalse("Create is content, not a fifth tab", bottomNavVisible(scenario));
            assertFalse(isSelected(scenario, R.id.nav_home));
            assertNotNull(viewOf(scenario, R.id.create_name_input));
            assertNotNull(viewOf(scenario, R.id.create_description_input));
            assertNotNull(viewOf(scenario, R.id.create_type_input));
            assertNotNull(viewOf(scenario, R.id.create_workspace_row));
            assertNotNull(viewOf(scenario, R.id.create_action));
            assertEquals(context().getString(R.string.screen_create_project),
                    toolbarTitle(scenario));
            assertEquals(context().getString(R.string.create_name_required),
                    helperTextOf(scenario, R.id.create_name_field));
            assertEquals(ProjectTypes.labelForType(context().getResources(),
                    WorkspaceRecord.TYPE_WEBSITE), textOf(scenario, R.id.create_type_input));
            assertTrue(visibleOf(scenario, R.id.create_config_website));
            assertFalse(visibleOf(scenario, R.id.create_config_android));
            assertFalse(visibleOf(scenario, R.id.create_config_blank));
            assertTrue(visibleOf(scenario, R.id.create_technology_field));
            assertTrue(visibleOf(scenario, R.id.create_label_technology));
            assertEquals(context().getResources().getStringArray(
                            R.array.create_technology_website)[0],
                    textOf(scenario, R.id.create_technology_input));
            assertFalse(enabledOf(scenario, R.id.create_action));
        }
    }

    @Test
    public void projectNameEnablesCreateButtonAndClearingShowsError() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openCreateScreen(scenario);
            awaitDestination(scenario, R.id.createProjectFragment);

            setTextOf(scenario, R.id.create_name_input,
                    context().getString(R.string.create_hint_name));
            assertTrue(enabledOf(scenario, R.id.create_action));
            assertNull(errorOf(scenario, R.id.create_name_field));

            setTextOf(scenario, R.id.create_name_input, "");
            assertFalse(enabledOf(scenario, R.id.create_action));
            assertNotNull(errorOf(scenario, R.id.create_name_field));
        }
    }

    @Test
    public void developmentTypeSwitchesConfiguration() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openCreateScreen(scenario);
            awaitDestination(scenario, R.id.createProjectFragment);

            driveDevelopmentType(scenario, WorkspaceRecord.TYPE_ANDROID);
            assertTrue(visibleOf(scenario, R.id.create_config_android));
            assertFalse(visibleOf(scenario, R.id.create_config_website));
            assertFalse(visibleOf(scenario, R.id.create_config_blank));
            assertEquals(ProjectTypes.labelForType(context().getResources(),
                    WorkspaceRecord.TYPE_ANDROID), textOf(scenario, R.id.create_type_input));
            assertTrue(visibleOf(scenario, R.id.create_technology_field));
            assertEquals(context().getResources().getStringArray(
                            R.array.create_technology_android)[0],
                    textOf(scenario, R.id.create_technology_input));

            driveDevelopmentType(scenario, CreateProjectViewModel.TYPE_BLANK);
            assertTrue(visibleOf(scenario, R.id.create_config_blank));
            assertFalse(visibleOf(scenario, R.id.create_config_website));
            assertFalse(visibleOf(scenario, R.id.create_config_android));
            assertFalse(visibleOf(scenario, R.id.create_technology_field));
            assertFalse(visibleOf(scenario, R.id.create_label_technology));

            driveDevelopmentType(scenario, WorkspaceRecord.TYPE_NODEJS);
            assertTrue(visibleOf(scenario, R.id.create_config_blank));
            assertTrue(visibleOf(scenario, R.id.create_technology_field));
            assertEquals(context().getResources().getStringArray(
                            R.array.create_technology_node)[0],
                    textOf(scenario, R.id.create_technology_input));

            driveDevelopmentType(scenario, WorkspaceRecord.TYPE_WEBSITE);
            assertTrue(visibleOf(scenario, R.id.create_config_website));
            assertFalse(visibleOf(scenario, R.id.create_config_android));
            assertFalse(visibleOf(scenario, R.id.create_config_blank));
        }
    }

    @Test
    public void backButtonReturnsToHome() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            openCreateScreen(scenario);
            awaitDestination(scenario, R.id.createProjectFragment);
            onView(withContentDescription(R.string.back_cd)).perform(click());
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(bottomNavVisible(scenario));
        }
    }

    @Test
    public void enabledCommunityProjectTypeAppearsAndRendersBlankConfig() {
        PluginManager manager = ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getPluginManager();
        try {
            if (manager.find(COMMUNITY_TYPE_ID) != null) {
                manager.uninstall(COMMUNITY_TYPE_ID);
            }
            assertTrue(manager.install(COMMUNITY_TYPE_MANIFEST).isSuccess());
            assertTrue(manager.enable(COMMUNITY_TYPE_ID).isSuccess());

            setSetupCompleted(true);
            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                openCreateScreen(scenario);
                awaitDestination(scenario, R.id.createProjectFragment);

                AtomicInteger count = new AtomicInteger();
                AtomicReference<String> last = new AtomicReference<>("");
                scenario.onActivity(activity -> {
                    MaterialAutoCompleteTextView input =
                            activity.findViewById(R.id.create_type_input);
                    int size = input.getAdapter().getCount();
                    count.set(size);
                    last.set(input.getAdapter().getItem(size - 1).toString());
                });
                assertEquals(6, count.get());
                assertEquals("Formatter Project", last.get());

                driveDevelopmentType(scenario, COMMUNITY_PROJECT_TYPE);
                assertEquals("Formatter Project", textOf(scenario, R.id.create_type_input));
                assertTrue(visibleOf(scenario, R.id.create_config_blank));
                assertFalse(visibleOf(scenario, R.id.create_config_website));
                assertFalse(visibleOf(scenario, R.id.create_config_android));
                assertFalse(visibleOf(scenario, R.id.create_technology_field));
            }
        } finally {
            if (manager.find(COMMUNITY_TYPE_ID) != null) {
                manager.uninstall(COMMUNITY_TYPE_ID);
            }
        }
    }

    private void openCreateScreen(ActivityScenario<MainActivity> scenario) {
        HomeActionsSheet.pick(scenario, R.id.home_new_project);
    }

    private void driveDevelopmentType(ActivityScenario<MainActivity> scenario, String type) {
        AtomicBoolean driven = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            CreateProjectViewModel viewModel = viewModelOf(activity);
            if (viewModel != null) {
                viewModel.setDevelopmentType(type);
                driven.set(true);
            }
        });
        assertTrue(driven.get());
    }

    private CreateProjectViewModel viewModelOf(MainActivity activity) {
        NavHostFragment navHost = (NavHostFragment) activity.getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHost == null) {
            return null;
        }
        for (Fragment fragment : navHost.getChildFragmentManager().getFragments()) {
            if (fragment instanceof CreateProjectFragment) {
                return new ViewModelProvider(fragment).get(CreateProjectViewModel.class);
            }
        }
        return null;
    }

    private void setTextOf(ActivityScenario<MainActivity> scenario, int viewId, String text) {
        scenario.onActivity(activity -> {
            TextInputEditText input = activity.findViewById(viewId);
            input.setText(text);
        });
    }

    private boolean visibleOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<Boolean> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            value.set(view != null && view.getVisibility() == View.VISIBLE);
        });
        return value.get();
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

    private CharSequence helperTextOf(ActivityScenario<MainActivity> scenario, int fieldId) {
        AtomicReference<CharSequence> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextInputLayout field = activity.findViewById(fieldId);
            value.set(field == null ? null : field.getHelperText());
        });
        return value.get();
    }

    private CharSequence errorOf(ActivityScenario<MainActivity> scenario, int fieldId) {
        AtomicReference<CharSequence> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextInputLayout field = activity.findViewById(fieldId);
            value.set(field == null ? null : field.getError());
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

    private boolean isSelected(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<Boolean> selected = new AtomicReference<>(false);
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
