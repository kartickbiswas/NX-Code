package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.plugin.BuiltinPluginCatalog;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.ui.settings.PluginDetailsFragment;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

/** Details screen: identity, live permission grant/revoke, and built-in protection. */
@RunWith(AndroidJUnit4.class)
public class PluginDetailsScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String COMMUNITY_ID = "community.formatter";

    private static final String COMMUNITY_MANIFEST = "{"
            + "\"id\":\"" + COMMUNITY_ID + "\","
            + "\"name\":\"Formatter\","
            + "\"version\":\"1.0.0\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"description\":\"Formats files\","
            + "\"permissions\":[\"workspace.read\"]"
            + "}";

    @Before
    public void removeTestPlugin() {
        PluginManager manager = pluginManager();
        if (manager.find(COMMUNITY_ID) != null) {
            manager.uninstall(COMMUNITY_ID);
        }
    }

    @Test
    public void detailsScreenShowsIdentityAndPermissionSwitchGrantsAndRevokes() {
        PluginManager manager = pluginManager();
        try {
            assertTrue(manager.install(COMMUNITY_MANIFEST).isSuccess());
            openDetails(COMMUNITY_ID, scenario -> {
                scenario.onActivity(activity -> {
                    TextView name = activity.findViewById(R.id.plugin_detail_name);
                    assertEquals("Formatter", name.getText().toString());
                    assertEquals(COMMUNITY_ID, subtitleOf(activity,
                            R.id.plugin_detail_id_row));
                    assertEquals("1.0.0", subtitleOf(activity, R.id.plugin_detail_version_row));
                    assertEquals("Community", subtitleOf(activity, R.id.plugin_detail_type_row));
                    assertTrue(subtitleOf(activity, R.id.plugin_detail_package_row)
                            .contains("Verified"));

                    LinearLayout permissions =
                            activity.findViewById(R.id.plugin_detail_permissions_container);
                    assertEquals(1, permissions.getChildCount());
                    SettingsSwitchRowView row =
                            (SettingsSwitchRowView) permissions.getChildAt(0);
                    assertFalse(row.isChecked());
                    assertTrue(titleOf(row).contains("workspace.read"));
                    assertTrue(row.findViewById(R.id.settings_row_switch).isEnabled());
                });

                scenario.onActivity(activity -> {
                    LinearLayout permissions =
                            activity.findViewById(R.id.plugin_detail_permissions_container);
                    ((SettingsSwitchRowView) permissions.getChildAt(0)).performClick();
                });
                PluginRecord granted = manager.find(COMMUNITY_ID);
                assertNotNull(granted);
                assertTrue(granted.hasGrantedPermission("workspace.read"));

                scenario.onActivity(activity -> {
                    LinearLayout permissions =
                            activity.findViewById(R.id.plugin_detail_permissions_container);
                    SettingsSwitchRowView rebuilt =
                            (SettingsSwitchRowView) permissions.getChildAt(0);
                    assertTrue("switch reflects the persisted grant", rebuilt.isChecked());
                    rebuilt.performClick();
                });
                PluginRecord revoked = manager.find(COMMUNITY_ID);
                assertNotNull(revoked);
                assertFalse(revoked.hasGrantedPermission("workspace.read"));
            });
        } finally {
            if (manager.find(COMMUNITY_ID) != null) {
                manager.uninstall(COMMUNITY_ID);
            }
        }
    }

    @Test
    public void builtinDetailsShowProtectionAndNoMutatingActions() {
        openDetails(BuiltinPluginCatalog.ID_WEBSITE, scenario -> scenario.onActivity(activity -> {
            assertEquals(BuiltinPluginCatalog.ID_WEBSITE,
                    subtitleOf(activity, R.id.plugin_detail_id_row));
            assertEquals("Built-in", subtitleOf(activity, R.id.plugin_detail_type_row));
            assertTrue(subtitleOf(activity, R.id.plugin_detail_package_row)
                    .contains("Bundled"));
            assertTrue(subtitleOf(activity, R.id.plugin_detail_compatibility_row)
                    .contains("Compatible"));

            assertEquals(View.GONE,
                    activity.findViewById(R.id.plugin_detail_community_actions).getVisibility());
            assertEquals(View.VISIBLE,
                    activity.findViewById(R.id.plugin_detail_builtin_note).getVisibility());
            assertEquals(View.VISIBLE,
                    activity.findViewById(R.id.plugin_detail_no_permissions).getVisibility());
            LinearLayout permissions =
                    activity.findViewById(R.id.plugin_detail_permissions_container);
            assertEquals(0, permissions.getChildCount());
        }));
    }

    @Test
    public void detailsScreenForUnknownPluginShowsMissingState() {
        openDetails("community.absent", scenario -> scenario.onActivity(activity -> {
            assertEquals(View.GONE,
                    activity.findViewById(R.id.plugin_detail_content).getVisibility());
            assertEquals(View.VISIBLE,
                    activity.findViewById(R.id.plugin_detail_missing).getVisibility());
        }));
    }

    // ------------------------------------------------------------------ helpers

    private interface ScenarioAction {
        void run(ActivityScenario<MainActivity> scenario);
    }

    private void openDetails(String pluginId, ScenarioAction action) {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_plugins);
            awaitDestination(scenario, R.id.pluginsSettingsFragment);

            scenario.onActivity(activity -> {
                NavController controller = navController(activity);
                Bundle args = new Bundle();
                args.putString(PluginDetailsFragment.ARG_PLUGIN_ID, pluginId);
                controller.navigate(R.id.pluginDetailsFragment, args);
            });
            awaitDestination(scenario, R.id.pluginDetailsFragment);
            action.run(scenario);
        }
    }

    private PluginManager pluginManager() {
        return ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getPluginManager();
    }

    private static String subtitleOf(MainActivity activity, int rowId) {
        View row = activity.findViewById(rowId);
        assertNotNull("row " + rowId, row);
        TextView subtitle = row.findViewById(R.id.settings_row_subtitle);
        assertNotNull(subtitle);
        return subtitle.getText() == null ? "" : subtitle.getText().toString();
    }

    private static String titleOf(SettingsSwitchRowView row) {
        TextView title = row.findViewById(R.id.settings_row_title);
        return title.getText() == null ? "" : title.getText().toString();
    }

    private static NavController navController(MainActivity activity) {
        Fragment fragment = activity.getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        assertTrue(fragment instanceof NavHostFragment);
        return ((NavHostFragment) fragment).getNavController();
    }

    private void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            assertNotNull("view " + viewId, view);
            view.performClick();
        });
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger current = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                NavController controller = navController(activity);
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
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
