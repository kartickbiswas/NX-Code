package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.appbar.MaterialToolbar;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.notifications.AiNotifications;
import com.nexbytex.nxcode.ui.settings.SettingsRowView;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Device coverage for the Notifications screen: the master and AI switches are
 * backed by real preferences, the unsupported categories stay informational, and
 * a notification tap lands in the AI panel of the last workspace.
 */
@RunWith(AndroidJUnit4.class)
public class NotificationsSettingsScreenTest {

    private static final long TIMEOUT_MS = 10000L;

    private Context app;
    private boolean originalEnabled;
    private boolean originalAi;
    private boolean originalSetup;
    private String originalPointer;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(app);
        originalEnabled = settings.notificationsEnabled();
        originalAi = settings.notificationsAi();
        settings.notificationsEnabled(true);
        settings.notificationsAi(true);
        originalSetup = LaunchPrefs.isSetupCompleted(app);
        originalPointer = LaunchPrefs.getLastWorkspaceId(app);
        LaunchPrefs.setSetupCompleted(app, true);
        grantNotificationPermission();
    }

    @After
    public void tearDown() {
        AppSettings settings = AppSettings.persisted(app);
        settings.notificationsEnabled(originalEnabled);
        settings.notificationsAi(originalAi);
        LaunchPrefs.setSetupCompleted(app, originalSetup);
        if (originalPointer == null) {
            LaunchPrefs.clearLastWorkspaceId(app);
        } else {
            LaunchPrefs.setLastWorkspaceId(app, originalPointer);
        }
    }

    @Test
    public void screenShowsMasterAndAiSwitchesWithPlannedCategories() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openNotifications(scenario);

            MaterialToolbar toolbar = (MaterialToolbar) findViewById(scenario, R.id.screen_toolbar);
            assertNotNull(toolbar);
            assertEquals(app.getString(R.string.screen_notifications_settings),
                    toolbar.getTitle().toString());

            SettingsSwitchRowView master = (SettingsSwitchRowView)
                    findViewById(scenario, R.id.notifications_master);
            SettingsSwitchRowView ai = (SettingsSwitchRowView)
                    findViewById(scenario, R.id.notifications_ai);
            assertNotNull(master);
            assertNotNull(ai);
            assertTrue(master.isChecked());
            assertTrue(ai.isChecked());
            assertTrue("the category is enabled while the master switch is on", ai.isEnabled());

            SettingsRowView status = (SettingsRowView)
                    findViewById(scenario, R.id.notifications_status);
            assertNotNull(status);
            assertTrue("the status row opens Android settings", status.hasOnClickListeners());
            assertFalse(text(status, R.id.settings_row_subtitle).isEmpty());

            SettingsRowView build = (SettingsRowView)
                    findViewById(scenario, R.id.notifications_planned_build);
            SettingsRowView downloads = (SettingsRowView)
                    findViewById(scenario, R.id.notifications_planned_downloads);
            assertNotNull(build);
            assertNotNull(downloads);
            assertFalse("planned categories must not be actionable",
                    build.isClickable() || build.hasOnClickListeners());
            assertFalse("planned categories must not be actionable",
                    downloads.isClickable() || downloads.hasOnClickListeners());
            assertEquals(0.6f, build.getAlpha(), 0.01f);
        }
    }

    @Test
    public void masterSwitchPersistsAndDisablesTheCategory() {
        AppSettings settings = AppSettings.persisted(app);
        settings.notificationsEnabled(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openNotifications(scenario);

            scenario.onActivity(activity ->
                    activity.findViewById(R.id.notifications_master).performClick());
            assertFalse("the master preference must be written", settings.notificationsEnabled());

            SettingsSwitchRowView ai = (SettingsSwitchRowView)
                    findViewById(scenario, R.id.notifications_ai);
            assertFalse("the category switch follows the master switch", ai.isEnabled());
            SettingsRowView status = (SettingsRowView)
                    findViewById(scenario, R.id.notifications_status);
            assertEquals(app.getString(R.string.notifications_status_master_off),
                    text(status, R.id.settings_row_subtitle));

            scenario.onActivity(activity ->
                    activity.getOnBackPressedDispatcher().onBackPressed());
            awaitDestination(scenario, R.id.globalSettingsFragment);
            scenario.onActivity(activity ->
                    activity.findViewById(R.id.settings_row_notifications).performClick());
            awaitDestination(scenario, R.id.notificationsSettingsFragment);

            SettingsSwitchRowView master = (SettingsSwitchRowView)
                    findViewById(scenario, R.id.notifications_master);
            assertFalse("the saved value survives leaving and reopening", master.isChecked());
        }
    }

    @Test
    public void postsGenericAlertsOnTheAiChannelAndReplacesThePreviousOutcome() {
        NotificationManager manager = (NotificationManager)
                app.getSystemService(Context.NOTIFICATION_SERVICE);
        assertNotNull(manager);
        assertNotNull("the AI channel must be registered at startup",
                manager.getNotificationChannel(AiNotifications.CHANNEL_AI));
        assumeTrue("system notifications are disabled on this device",
                AiNotifications.availability(app) == AiNotifications.Availability.READY);

        AiNotifications sender = ((NxCodeApplication) app.getApplicationContext())
                .getAiNotifications();
        sender.cancelAll();

        sender.notifyCompleted(false);
        Notification completed = findNotification(manager, AiNotifications.ID_AI_COMPLETED);
        assertNotNull(completed);
        assertEquals(app.getString(R.string.notification_ai_completed_title),
                completed.extras.getCharSequence(Notification.EXTRA_TITLE).toString());

        sender.notifyFailed(false);
        assertNull("a new outcome replaces the previous alert",
                findNotification(manager, AiNotifications.ID_AI_COMPLETED));
        Notification failed = findNotification(manager, AiNotifications.ID_AI_FAILED);
        assertNotNull(failed);
        assertEquals(app.getString(R.string.notification_ai_failed_title),
                failed.extras.getCharSequence(Notification.EXTRA_TITLE).toString());

        sender.cancelAll();
        assertNull(findNotification(manager, AiNotifications.ID_AI_FAILED));
    }

    @Test
    public void notificationTapOpensTheAiPanelOfTheLastWorkspace() {
        LaunchPrefs.setLastWorkspaceId(app, "ws-notify-" + UUID.randomUUID());
        Intent intent = new Intent(app, MainActivity.class)
                .setAction(AiNotifications.ACTION_OPEN_AI);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            AtomicReference<Boolean> aiSelected = new AtomicReference<>(false);
            scenario.onActivity(activity ->
                    aiSelected.set(activity.findViewById(R.id.ide_nav_ai).isSelected()));
            assertTrue("the AI panel must be the visible tool", aiSelected.get());
        }
    }

    private static Notification findNotification(NotificationManager manager, int id) {
        for (StatusBarNotification posted : manager.getActiveNotifications()) {
            if (posted.getId() == id) {
                return posted.getNotification();
            }
        }
        return null;
    }

    private static void grantNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        try {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .grantRuntimePermission(ApplicationProvider.getApplicationContext()
                            .getPackageName(), Manifest.permission.POST_NOTIFICATIONS);
        } catch (RuntimeException ignored) {
            // Without the grant the screen simply reports the blocked state.
        }
    }

    private void openNotifications(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.nav_settings).performClick());
        awaitDestination(scenario, R.id.globalSettingsFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.settings_row_notifications).performClick());
        awaitDestination(scenario, R.id.notificationsSettingsFragment);
    }

    private String text(View root, int viewId) {
        TextView view = root.findViewById(viewId);
        assertNotNull("text view " + viewId, view);
        return view.getText().toString();
    }

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> found = new AtomicReference<>();
        scenario.onActivity(activity -> found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        int current = -1;
        while (SystemClock.elapsedRealtime() < deadline) {
            current = destinationOf(scenario);
            if (current == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current);
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> id = new AtomicReference<>(-1);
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
