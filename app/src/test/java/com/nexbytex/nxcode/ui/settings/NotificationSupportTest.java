package com.nexbytex.nxcode.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The Notifications screen must only present controls backed by the real AI
 * notification producer, and it must not regress to the old "not available"
 * placeholder while that producer exists.
 */
public class NotificationSupportTest {

    @Test
    public void aiNotificationProducerExists() throws Exception {
        String sender = read(new File(moduleDir(),
                "src/main/java/com/nexbytex/nxcode/notifications/AiNotifications.java"));
        assertTrue(sender.contains("NotificationChannel"));
        assertTrue(sender.contains("NotificationCompat"));
        assertTrue(sender.contains("NotificationManagerCompat"));
        assertTrue(sender.contains("POST_NOTIFICATIONS"));
        assertTrue(sender.contains("ACTION_OPEN_AI"));

        String policy = read(new File(moduleDir(),
                "src/main/java/com/nexbytex/nxcode/notifications/NotificationPolicy.java"));
        assertTrue(policy.contains("shouldPost"));
        assertTrue(policy.contains("isDuplicate"));
    }

    @Test
    public void assistantNotifiesOnCompletionAndFailure() throws Exception {
        String viewModel = read(new File(moduleDir(),
                "src/main/java/com/nexbytex/nxcode/ui/ai/AiViewModel.java"));
        assertTrue(viewModel.contains("notifyAiCompleted()"));
        assertTrue(viewModel.contains("notifyAiFailed()"));
        assertTrue(viewModel.contains("setScreenVisible"));
    }

    @Test
    public void manifestRequestsNotificationPermission() throws Exception {
        String manifest = read(new File(moduleDir(), "src/main/AndroidManifest.xml"));
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"));
    }

    @Test
    public void settingsScreenWiresRealSwitchesAndPlannedCategories() throws Exception {
        String xml = read(new File(moduleDir(),
                "src/main/res/layout/fragment_settings_notifications.xml"));
        assertTrue(xml.contains("SettingsSwitchRowView"));
        assertTrue(xml.contains("@+id/notifications_master"));
        assertTrue(xml.contains("@+id/notifications_ai"));
        assertTrue(xml.contains("@+id/notifications_status"));

        // Only the master switch and the one real category may be toggles.
        assertTrue("exactly two switch rows expected",
                countOccurrences(xml, "<com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView") == 2);
        // No real event source exists for these yet, so they stay informational.
        assertTrue(xml.contains("@+id/notifications_planned_build"));
        assertTrue(xml.contains("@+id/notifications_planned_downloads"));
        assertTrue(xml.contains("notifications_planned_build_sub"));
        assertTrue(xml.contains("notifications_planned_downloads_sub"));

        assertFalse("the old unavailable placeholder must be gone",
                xml.contains("@string/notifications_unavailable"));
    }

    @Test
    public void notificationTextIsGenericAndResourceBacked() throws Exception {
        String strings = read(new File(moduleDir(), "src/main/res/values/strings.xml"));
        for (String key : new String[]{
                "notification_channel_ai",
                "notification_channel_ai_desc",
                "notification_ai_completed_title",
                "notification_ai_completed_text",
                "notification_ai_failed_title",
                "notification_ai_failed_text"}) {
            assertTrue("missing notification string: " + key, strings.contains(key));
        }

        String sender = read(new File(moduleDir(),
                "src/main/java/com/nexbytex/nxcode/notifications/AiNotifications.java"));
        assertFalse("notification text must not include prompts or replies",
                sender.contains("getString(prompt") || sender.contains("message"));
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private String read(File file) throws IOException {
        assertTrue("missing file: " + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private File moduleDir() {
        File app = new File(".");
        if (!new File(app, "src/main").isDirectory()) {
            app = new File("app");
        }
        assertTrue("module directory not found from " + new File(".").getAbsolutePath(),
                new File(app, "src/main").isDirectory());
        return app;
    }
}
