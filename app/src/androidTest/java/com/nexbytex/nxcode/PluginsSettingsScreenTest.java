package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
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
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class PluginsSettingsScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String COMMUNITY_ID = "community.formatter";

    private static final String COMMUNITY_MANIFEST = "{"
            + "\"id\":\"" + COMMUNITY_ID + "\","
            + "\"name\":\"Formatter\","
            + "\"version\":\"1.0.0\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"description\":\"Formats files\","
            + "\"extensions\":[{"
            + "\"point\":\"projectType\","
            + "\"id\":\"formatterType\","
            + "\"data\":{\"type\":\"formatter\",\"label\":\"Formatter Project\"}"
            + "}]"
            + "}";

    @Before
    public void removeTestPlugin() {
        PluginManager manager = pluginManager();
        if (manager.find(COMMUNITY_ID) != null) {
            manager.uninstall(COMMUNITY_ID);
        }
    }

    @Test
    public void builtinRowsShowRealRegistryStateWithLockedSwitches() {
        openPluginsScreen(scenario -> {
            SettingsSwitchRowView website =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_website_type);
            assertNotNull(website);
            assertTrue(website.isChecked());
            assertFalse(switchOf(website).isEnabled());
            assertTrue(subtitleOf(website).contains("v"
                    + BuiltinPluginCatalog.BUILTIN_VERSION));
            assertTrue(subtitleOf(website).contains("Enabled"));

            SettingsSwitchRowView themes =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_nx_themes);
            assertNotNull(themes);
            assertTrue(themes.isChecked());
            assertFalse(switchOf(themes).isEnabled());
        });
    }

    @Test
    public void coreLanguageRowsExplainBuiltInSupport() {
        openPluginsScreen(scenario -> {
            SettingsSwitchRowView java =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_java_lang);
            assertNotNull(java);
            assertFalse(java.isChecked());
            assertFalse(switchOf(java).isEnabled());
            assertTrue(subtitleOf(java).contains("core editor"));
            assertTrue(subtitleOf(java).contains("no plugin"));
            assertFalse(subtitleOf(java).contains("Not yet implemented"));

            SettingsSwitchRowView web =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_web_langs);
            assertNotNull(web);
            assertFalse(web.isChecked());
            assertFalse(switchOf(web).isEnabled());
            assertTrue(subtitleOf(web).contains("core editor"));
            assertTrue(subtitleOf(web).contains("no plugin"));
            assertFalse(subtitleOf(web).contains("Not yet implemented"));
        });
    }

    @Test
    public void dynamicRowsListRemainingProjectTypePlugins() {
        openPluginsScreen(scenario -> {
            View container = findViewById(scenario, R.id.plugins_builtin_container);
            assertNotNull(container);
            // Registry holds 6 built-ins; website + themes are bound to static rows.
            assertEquals(4, ((android.view.ViewGroup) container).getChildCount());
            StringBuilder titles = new StringBuilder();
            scenario.onActivity(activity -> {
                android.view.ViewGroup group = activity.findViewById(R.id.plugins_builtin_container);
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    assertTrue(child instanceof SettingsSwitchRowView);
                    SettingsSwitchRowView row = (SettingsSwitchRowView) child;
                    TextView title = row.findViewById(R.id.settings_row_title);
                    titles.append(title.getText()).append("|");
                    assertFalse("built-in rows stay locked", switchOf(row).isEnabled());
                    assertTrue(row.isChecked());
                }
            });
            String all = titles.toString();
            assertTrue(all, all.contains("Blank Workspace"));
            assertTrue(all, all.contains("Android App"));
            assertTrue(all, all.contains("Node.js"));
            assertTrue(all, all.contains("Python"));
        });
    }

    @Test
    public void builtInRowsCannotBeToggled() {
        openPluginsScreen(scenario -> {
            SettingsSwitchRowView website =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_website_type);
            runOnMain(scenario, website::performClick);
            assertTrue(website.isChecked());
            PluginRecord record = pluginManager().find(BuiltinPluginCatalog.ID_WEBSITE);
            assertNotNull(record);
            assertTrue(record.isEnabled());
        });
    }

    @Test
    public void communityCatalogueRowsAreInertPlaceholders() {
        openPluginsScreen(scenario -> {
            SettingsSwitchRowView markdown =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_markdown_row);
            assertNotNull(markdown);
            assertTrue(subtitleOf(markdown).contains("Not yet implemented"));
            assertFalse(markdown.isChecked());
            assertFalse(switchOf(markdown).isEnabled());

            runOnMain(scenario, markdown::performClick);
            assertFalse("catalogue placeholders must not fake an install", markdown.isChecked());

            SettingsSwitchRowView git =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_git_row);
            assertTrue(subtitleOf(git).contains("Not yet implemented"));
            assertFalse(switchOf(git).isEnabled());
            SettingsSwitchRowView rest =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_rest_row);
            assertTrue(subtitleOf(rest).contains("Not yet implemented"));
            assertFalse(switchOf(rest).isEnabled());

            View container = findViewById(scenario, R.id.plugins_community_container);
            assertEquals(0, ((LinearLayout) container).getChildCount());
        });
    }

    @Test
    public void localInstallActionAndFormatHintAreVisible() {
        openPluginsScreen(scenario -> {
            Button install = (Button) findViewById(scenario, R.id.plugins_install_action);
            assertNotNull(install);
            assertTrue(install.isEnabled());
            assertTrue(install.getText().toString().contains("Install"));

            TextView hint = (TextView) findViewById(scenario, R.id.plugins_install_hint);
            assertNotNull(hint);
            String text = hint.getText().toString();
            assertTrue(text, text.contains(".nxplugin"));
            assertTrue(text, text.contains("not executed"));
        });
    }

    @Test
    public void installedCommunityPluginCanBeEnabledAndUninstalled() {
        PluginManager manager = pluginManager();
        try {
            assertTrue(manager.install(COMMUNITY_MANIFEST).isSuccess());
            setSetupCompleted(true);
            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                clickView(scenario, R.id.nav_settings);
                awaitDestination(scenario, R.id.globalSettingsFragment);
                clickView(scenario, R.id.settings_row_plugins);
                awaitDestination(scenario, R.id.pluginsSettingsFragment);

                AtomicReference<SettingsSwitchRowView> rowRef = new AtomicReference<>();
                AtomicReference<View> uninstallRef = new AtomicReference<>();
                scenario.onActivity(activity -> {
                    LinearLayout container =
                            activity.findViewById(R.id.plugins_community_container);
                    assertEquals(1, container.getChildCount());
                    View item = container.getChildAt(0);
                    SettingsSwitchRowView row = item.findViewById(R.id.plugin_row_switch);
                    TextView title = item.findViewById(R.id.settings_row_title);
                    assertEquals("Formatter", title.getText().toString());
                    rowRef.set(row);
                    uninstallRef.set(item.findViewById(R.id.plugin_row_uninstall));
                    assertFalse(row.isChecked());
                    assertTrue(subtitleOf(row).contains("Disabled"));
                });

                runOnMain(scenario, () -> rowRef.get().performClick());
                PluginRecord enabled = manager.find(COMMUNITY_ID);
                assertNotNull(enabled);
                assertTrue(enabled.isEnabled());

                // Uninstall only disappears after the manager confirms removal.
                runOnMain(scenario, () -> uninstallRef.get().performClick());
                onView(withText(R.string.plugins_uninstall_action))
                        .inRoot(isDialog())
                        .perform(click());
                awaitPluginRemoved(manager, COMMUNITY_ID);
                scenario.onActivity(activity -> {
                    LinearLayout container =
                            activity.findViewById(R.id.plugins_community_container);
                    assertEquals(0, container.getChildCount());
                });
            }
        } finally {
            if (manager.find(COMMUNITY_ID) != null) {
                manager.uninstall(COMMUNITY_ID);
            }
        }
    }

    @Test
    public void registryExposesExactlyTheSixBuiltinsOnStartup() {
        PluginManager manager = pluginManager();
        assertEquals(6, manager.getAll().size());
        for (PluginRecord record : manager.getAll()) {
            assertTrue(record.getId(), record.isEnabled());
            assertTrue(record.getId(), record.isEssential());
        }
    }

    // ------------------------------------------------------------------ helpers

    private interface ScenarioAction {
        void run(ActivityScenario<MainActivity> scenario);
    }

    private void openPluginsScreen(ScenarioAction action) {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_plugins);
            awaitDestination(scenario, R.id.pluginsSettingsFragment);
            action.run(scenario);
        }
    }

    private PluginManager pluginManager() {
        return ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getPluginManager();
    }

    private View switchOf(SettingsSwitchRowView row) {
        View switchView = row.findViewById(R.id.settings_row_switch);
        assertNotNull(switchView);
        return switchView;
    }

    private String subtitleOf(SettingsSwitchRowView row) {
        AtomicReference<String> text = new AtomicReference<>("");
        TextView subtitle = row.findViewById(R.id.settings_row_subtitle);
        if (subtitle != null && subtitle.getText() != null) {
            text.set(subtitle.getText().toString());
        }
        return text.get();
    }

    private void runOnMain(ActivityScenario<MainActivity> scenario, Runnable action) {
        scenario.onActivity(activity -> action.run());
    }

    private void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            assertNotNull("view " + viewId, view);
            view.performClick();
        });
    }

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> found = new AtomicReference<>();
        scenario.onActivity(activity -> found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), completed);
    }

    private void awaitPluginRemoved(PluginManager manager, String pluginId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (manager.find(pluginId) == null) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertNull(manager.find(pluginId));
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
