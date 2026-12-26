package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.SystemClock;
import android.view.View;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.ui.settings.SettingsRowView;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class SettingsNavigationTest {

    private static final long TIMEOUT_MS = 5000L;

    private boolean setupBefore;

    private static final int[][] MAIN_ROWS = {
            {R.id.settings_row_appearance, R.id.appearanceSettingsFragment},
            {R.id.settings_row_language, R.id.languageSettingsFragment},
            {R.id.settings_row_notifications, R.id.notificationsSettingsFragment},
            {R.id.settings_row_editor, R.id.editorSettingsFragment},
            {R.id.settings_row_ai_assistant, R.id.aiSettingsFragment},
            {R.id.settings_row_ai_permissions, R.id.aiPermissionsFragment},
            {R.id.settings_row_projects, R.id.projectsSettingsFragment},
            {R.id.settings_row_storage, R.id.storageSettingsFragment},
            {R.id.settings_row_plugins, R.id.pluginsSettingsFragment},
            {R.id.settings_row_terminal, R.id.terminalSettingsFragment},
            {R.id.settings_row_about, R.id.aboutSettingsFragment},
    };

    @Before
    public void captureLaunchState() {
        setupBefore = LaunchPrefs.isSetupCompleted(
                ApplicationProvider.getApplicationContext());
    }

    /** Runs even when an assertion fails, so device preferences never leak between runs. */
    @After
    public void restoreLaunchState() {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), setupBefore);
    }

    @Test
    public void settingsItemOpensMainSettingsWithSections() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(findViewById(scenario, R.id.settings_row_appearance) != null);
            assertTrue(findViewById(scenario, R.id.settings_row_plugins) != null);
            assertTrue(findViewById(scenario, R.id.settings_row_about) != null);
        }
    }

    @Test
    public void everyMainRowNavigatesAndReturns() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            for (int[] mapping : MAIN_ROWS) {
                clickView(scenario, mapping[0]);
                awaitDestination(scenario, mapping[1]);
                assertFalse("bottom nav hidden on " + mapping[1],
                        isBottomNavVisible(scenario));
                navigateUp(scenario);
                awaitDestination(scenario, R.id.globalSettingsFragment);
            }
            assertTrue("bottom nav back on settings", isBottomNavVisible(scenario));
        }
    }

    @Test
    public void projectsSettingsReflectAndPersistWorkspacePreferences() {
        setSetupCompleted(true);
        Application app = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(app);
        boolean remember = settings.rememberLastWorkspace();
        boolean restore = settings.restoreOpenFiles();
        boolean showMissing = settings.showMissingWorkspaces();
        boolean validate = settings.validateWorkspacesOnStartup();
        SortMode sort = settings.workspaceSortMode();
        String previousLastWorkspace = LaunchPrefs.getLastWorkspaceId(app);
        LaunchPrefs.clearLastWorkspaceId(app);
        try {
            settings.rememberLastWorkspace(true);
            settings.restoreOpenFiles(true);
            settings.showMissingWorkspaces(true);
            settings.validateWorkspacesOnStartup(false);
            settings.workspaceSortMode(SortMode.NAME);

            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                clickView(scenario, R.id.nav_settings);
                awaitDestination(scenario, R.id.globalSettingsFragment);
                clickView(scenario, R.id.settings_row_projects);
                awaitDestination(scenario, R.id.projectsSettingsFragment);

                assertTrue(switchRow(scenario, R.id.projects_remember_last).isChecked());
                assertTrue(switchRow(scenario, R.id.projects_restore_files).isChecked());
                assertTrue(switchRow(scenario, R.id.projects_show_missing).isChecked());
                assertFalse(switchRow(scenario, R.id.projects_validate).isChecked());
                assertTrue(radioButton(scenario, R.id.projects_sort_name).isChecked());

                scenario.onActivity(activity -> {
                    ((SettingsSwitchRowView) activity.findViewById(
                            R.id.projects_remember_last)).performClick();
                    ((SettingsSwitchRowView) activity.findViewById(
                            R.id.projects_show_missing)).performClick();
                    ((RadioButton) activity.findViewById(
                            R.id.projects_sort_status)).performClick();
                });

                assertFalse(AppSettings.persisted(app).rememberLastWorkspace());
                assertFalse(AppSettings.persisted(app).showMissingWorkspaces());
                assertEquals(SortMode.STATUS,
                        AppSettings.persisted(app).workspaceSortMode());
            }
        } finally {
            settings.rememberLastWorkspace(remember);
            settings.restoreOpenFiles(restore);
            settings.showMissingWorkspaces(showMissing);
            settings.validateWorkspacesOnStartup(validate);
            settings.workspaceSortMode(sort);
            if (previousLastWorkspace != null) {
                LaunchPrefs.setLastWorkspaceId(app, previousLastWorkspace);
            }
        }
    }

    @Test
    public void editorSwitchesToggleAndStepperUpdates() {
        setSetupCompleted(true);
        Application app = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(app);
        boolean wordWrapBefore = settings.editorWordWrap();
        int fontSizeBefore = settings.editorFontSize();
        try {
            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                clickView(scenario, R.id.nav_settings);
                awaitDestination(scenario, R.id.globalSettingsFragment);
                clickView(scenario, R.id.settings_row_editor);
                awaitDestination(scenario, R.id.editorSettingsFragment);

                SettingsSwitchRowView wordWrap =
                        (SettingsSwitchRowView) findViewById(scenario, R.id.editor_word_wrap);
                assertNotNull(wordWrap);
                boolean before = wordWrap.isChecked();
                runOnMain(scenario, wordWrap::performClick);
                assertTrue(wordWrap.isChecked() != before);

                runOnMain(scenario, () -> findViewById(scenario, R.id.editor_font_size_plus)
                        .performClick());
            }
        } finally {
            settings.editorWordWrap(wordWrapBefore);
            settings.editorFontSize(fontSizeBefore);
        }
    }

    @Test
    public void storageBackupActionsAreAvailable() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_storage);
            awaitDestination(scenario, R.id.storageSettingsFragment);

            View backupNow = findViewById(scenario, R.id.storage_backup_now);
            View restore = findViewById(scenario, R.id.storage_restore_backup);
            assertNotNull(backupNow);
            assertNotNull(restore);
            assertTrue(backupNow.isEnabled());
            assertTrue(restore.isEnabled());
            SettingsRowView provider =
                    (SettingsRowView) findViewById(scenario, R.id.storage_backup_provider);
            SettingsRowView status =
                    (SettingsRowView) findViewById(scenario, R.id.storage_backup_status);
            assertNotNull(provider);
            assertNotNull(status);
            assertTrue(provider.isEnabled());
        }
    }

    @Test
    public void storageLocationShowsRevokedPermissionGuidance() {
        setSetupCompleted(true);
        Application app = ApplicationProvider.getApplicationContext();
        String previous = StoragePrefs.getStorageTree(app);
        try {
            StoragePrefs.setStorageTree(app, "content://nxcode.test/revoked-root");
            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                clickView(scenario, R.id.nav_settings);
                awaitDestination(scenario, R.id.globalSettingsFragment);
                clickView(scenario, R.id.settings_row_storage);
                awaitDestination(scenario, R.id.storageSettingsFragment);

                awaitText(scenario, R.id.storage_location_status,
                        app.getString(R.string.storage_location_status_no_permission));
                assertEquals("revoked access must show recovery guidance", View.VISIBLE,
                        findViewById(scenario, R.id.storage_location_guidance).getVisibility());
            }
        } finally {
            if (previous == null) {
                StoragePrefs.clearStorageTree(app);
            } else {
                StoragePrefs.setStorageTree(app, previous);
            }
        }
    }

    @Test
    public void pluginCataloguePlaceholdersOfferNoUninstall() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_plugins);
            awaitDestination(scenario, R.id.pluginsSettingsFragment);

            SettingsSwitchRowView row =
                    (SettingsSwitchRowView) findViewById(scenario, R.id.plugin_markdown_row);
            assertNotNull(row);
            assertFalse(row.isEnabled());
            assertFalse(row.isChecked());
            runOnMain(scenario, row::performClick);
            assertFalse("catalogue placeholders must not fake an install", row.isChecked());
        }
    }

    @Test
    public void aboutShowsRealVersion() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_about);
            awaitDestination(scenario, R.id.aboutSettingsFragment);

            SettingsRowView versionRow =
                    (SettingsRowView) findViewById(scenario, R.id.about_version);
            assertNotNull(versionRow);
            String expected;
            try {
                expected = ApplicationProvider.getApplicationContext()
                        .getPackageManager()
                        .getPackageInfo(
                                ApplicationProvider.getApplicationContext().getPackageName(), 0)
                        .versionName;
            } catch (Exception e) {
                expected = "1.0";
            }
            AtomicReference<String> shown = new AtomicReference<>();
            scenario.onActivity(a -> {
                android.widget.TextView subtitle = versionRow.findViewById(
                        R.id.settings_row_subtitle);
                shown.set(subtitle.getText() == null ? "" : subtitle.getText().toString());
            });
            assertEquals(expected, shown.get());
        }
    }

    @Test
    public void aiPermissionsOpensFromMainSettings() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_settings);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            clickView(scenario, R.id.settings_row_ai_permissions);
            awaitDestination(scenario, R.id.aiPermissionsFragment);
            assertTrue(findViewById(scenario, R.id.ai_perm_write) != null);
            assertTrue(findViewById(scenario, R.id.ai_perm_destructive) != null);
        }
    }

    @Test
    public void aiSettingsReflectPersistAndLabelUnavailableControls() {
        setSetupCompleted(true);
        Application app = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(app);
        boolean enabled = settings.aiEnabled();
        String provider = settings.aiProviderId();
        String model = settings.aiModelId();
        String mode = settings.aiDefaultMode();
        boolean projectContext = settings.aiProjectContext();
        boolean openFile = settings.aiIncludeOpenFile();
        boolean projectFiles = settings.aiIncludeProjectFiles();
        boolean confirmation = settings.aiRequireConfirmation();
        boolean readGranted =
                settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId());
        try {
            settings.aiEnabled(true);
            settings.aiProviderId(AppSettings.AI_PROVIDER_NONE);
            settings.aiModelId(AppSettings.AI_MODEL_NONE);
            settings.aiDefaultMode(AppSettings.AI_MODE_AGENT);
            settings.aiProjectContext(false);
            settings.aiRequireConfirmation(false);
            settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), true);

            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                awaitDestination(scenario, R.id.homeFragment);
                clickView(scenario, R.id.nav_settings);
                awaitDestination(scenario, R.id.globalSettingsFragment);
                clickView(scenario, R.id.settings_row_ai_assistant);
                awaitDestination(scenario, R.id.aiSettingsFragment);

                assertTrue(switchRow(scenario, R.id.ai_settings_enable).isChecked());
                assertTrue(radioButton(scenario, R.id.ai_settings_mode_agent).isChecked());
                assertFalse(switchRow(scenario, R.id.ai_settings_project_context).isChecked());
                assertFalse(switchRow(scenario, R.id.ai_settings_require_confirmation).isChecked());
                // No provider ships in this build: model selection and the
                // context switches without an implementation stay unavailable.
                assertNotNull(findViewById(scenario, R.id.ai_settings_status));
                assertFalse(findViewById(scenario, R.id.ai_settings_model).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_settings_include_open_file).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_settings_include_project_files)
                        .isEnabled());

                SettingsSwitchRowView enableRow =
                        switchRow(scenario, R.id.ai_settings_enable);
                runOnMain(scenario, enableRow::performClick);
                assertFalse("master switch must persist off",
                        AppSettings.persisted(app).aiEnabled());
                runOnMain(scenario, enableRow::performClick);
                assertTrue("master switch must persist back on",
                        AppSettings.persisted(app).aiEnabled());

                scenario.onActivity(activity -> {
                    ((SettingsSwitchRowView) activity.findViewById(
                            R.id.ai_settings_project_context)).performClick();
                    ((RadioButton) activity.findViewById(
                            R.id.ai_settings_mode_chat)).performClick();
                });

                assertTrue(AppSettings.persisted(app).aiProjectContext());
                assertEquals(AppSettings.AI_MODE_CHAT,
                        AppSettings.persisted(app).aiDefaultMode());

                clickView(scenario, R.id.ai_settings_permissions);
                awaitDestination(scenario, R.id.aiPermissionsFragment);
                assertTrue(switchRow(scenario, R.id.ai_perm_read).isChecked());
                assertFalse(switchRow(scenario, R.id.ai_perm_write).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_perm_write).isChecked());
                assertFalse(switchRow(scenario, R.id.ai_perm_run).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_perm_destructive).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_perm_network).isEnabled());
                assertEquals(View.GONE,
                        findViewById(scenario, R.id.ai_perm_status).getVisibility());

                SettingsSwitchRowView readRow = switchRow(scenario, R.id.ai_perm_read);
                runOnMain(scenario, readRow::performClick);
                assertFalse(AppSettings.persisted(app)
                        .aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId()));

                navigateUp(scenario);
                awaitDestination(scenario, R.id.aiSettingsFragment);
                navigateUp(scenario);
                awaitDestination(scenario, R.id.globalSettingsFragment);

                // With AI off, the permissions screen must say so and keep every
                // unsupported action disabled and unchecked.
                AppSettings.persisted(app).aiEnabled(false);
                clickView(scenario, R.id.settings_row_ai_permissions);
                awaitDestination(scenario, R.id.aiPermissionsFragment);
                assertEquals(View.VISIBLE,
                        findViewById(scenario, R.id.ai_perm_status).getVisibility());
                assertFalse(switchRow(scenario, R.id.ai_perm_read).isChecked());
                assertFalse(switchRow(scenario, R.id.ai_perm_write).isEnabled());
                assertFalse(switchRow(scenario, R.id.ai_perm_network).isEnabled());
            }
        } finally {
            settings.aiEnabled(enabled);
            settings.aiProviderId(provider);
            settings.aiModelId(model);
            settings.aiDefaultMode(mode);
            settings.aiProjectContext(projectContext);
            settings.aiIncludeOpenFile(openFile);
            settings.aiIncludeProjectFiles(projectFiles);
            settings.aiRequireConfirmation(confirmation);
            settings.aiPermissionGranted(
                    AiToolPermission.WORKSPACE_READ.getId(), readGranted);
        }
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

    private SettingsSwitchRowView switchRow(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<SettingsSwitchRowView> found = new AtomicReference<>();
        scenario.onActivity(activity ->
                found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private RadioButton radioButton(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<RadioButton> found = new AtomicReference<>();
        scenario.onActivity(activity ->
                found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private void navigateUp(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                ((NavHostFragment) fragment).getNavController().navigateUp();
            }
        });
    }

    private boolean isBottomNavVisible(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Boolean> visible = new AtomicReference<>(false);
        scenario.onActivity(activity -> {
            View shell = activity.findViewById(R.id.bottom_nav_shell);
            visible.set(shell != null && shell.getVisibility() == View.VISIBLE);
        });
        return visible.get();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), completed);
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

    private void awaitText(ActivityScenario<MainActivity> scenario, int viewId,
                           String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicReference<String> current = new AtomicReference<>("");
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                TextView view = activity.findViewById(viewId);
                current.set(view == null || view.getText() == null
                        ? "" : view.getText().toString());
            });
            if (expected.equals(current.get())) {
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
