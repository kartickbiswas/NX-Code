package com.nexbytex.nxcode.notifications;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.nexbytex.nxcode.MainActivity;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;

/**
 * The single notification producer in NX Code. The only real event source today is
 * the AI assistant: a chat or agent turn finishing or failing.
 *
 * <p>Notification text is fixed and generic. It never contains prompts, replies,
 * source code, file names, workspace names or credentials, so a notification shown
 * on the lock screen cannot leak project content.
 */
public final class AiNotifications {

    public static final String CHANNEL_AI = "nx_ai_updates";
    /** Intent action MainActivity uses to open the AI panel of the last workspace. */
    public static final String ACTION_OPEN_AI = "com.nexbytex.nxcode.action.OPEN_AI";

    /** Fixed ids: one notification per outcome, replaced instead of stacked. */
    public static final int ID_AI_COMPLETED = 4101;
    public static final int ID_AI_FAILED = 4102;

    private static final String SIGNATURE_COMPLETED = "ai_completed";
    private static final String SIGNATURE_FAILED = "ai_failed";

    /** Why notifications cannot be shown right now, if they cannot. */
    public enum Availability {
        READY,
        /** Android 13+ runtime permission has not been granted. */
        PERMISSION_REQUIRED,
        /** The app's notifications are turned off system-wide. */
        APP_DISABLED,
        /** The AI channel was turned off in Android settings. */
        CHANNEL_DISABLED
    }

    private final Context context;
    private final AppSettings settings;
    @SuppressWarnings("deprecation")
    private final NotificationManager manager;

    private String lastSignature;
    private long lastPostedAt;

    public AiNotifications(@NonNull Context context, @NonNull AppSettings settings) {
        this.context = context.getApplicationContext();
        this.settings = settings;
        this.manager = (NotificationManager)
                this.context.getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel();
    }

    /** Creates the channel once so system settings can show and manage it. */
    public void ensureChannel() {
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_AI,
                context.getString(R.string.notification_channel_ai),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.notification_channel_ai_desc));
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
    }

    public void notifyCompleted(boolean aiScreenVisible) {
        post(ID_AI_COMPLETED, R.string.notification_ai_completed_title,
                R.string.notification_ai_completed_text, SIGNATURE_COMPLETED,
                aiScreenVisible);
    }

    public void notifyFailed(boolean aiScreenVisible) {
        post(ID_AI_FAILED, R.string.notification_ai_failed_title,
                R.string.notification_ai_failed_text, SIGNATURE_FAILED,
                aiScreenVisible);
    }

    /** Removes anything still posted; used when the user sees the AI panel. */
    public void cancelAll() {
        NotificationManagerCompat.from(context).cancel(ID_AI_COMPLETED);
        NotificationManagerCompat.from(context).cancel(ID_AI_FAILED);
        lastSignature = null;
        lastPostedAt = 0L;
    }

    public static void cancel(@NonNull Context context) {
        NotificationManagerCompat.from(context).cancel(ID_AI_COMPLETED);
        NotificationManagerCompat.from(context).cancel(ID_AI_FAILED);
    }

    private void post(int id, int titleRes, int textRes, @NonNull String signature,
                      boolean aiScreenVisible) {
        if (!canPost(aiScreenVisible)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (NotificationPolicy.isDuplicate(lastSignature, signature, lastPostedAt, now)) {
            return;
        }
        lastSignature = signature;
        lastPostedAt = now;

        // A new outcome replaces the previous one instead of leaving two stale alerts.
        int otherId = id == ID_AI_COMPLETED ? ID_AI_FAILED : ID_AI_COMPLETED;
        NotificationManagerCompat compat = NotificationManagerCompat.from(context);
        compat.cancel(otherId);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_AI)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(titleRes))
                .setContentText(context.getString(textRes))
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(context.getString(textRes)))
                .setContentIntent(openAiIntent(id))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build();
        try {
            compat.notify(id, notification);
        } catch (SecurityException race) {
            // The permission was revoked between the check and the post.
        }
    }

    private boolean canPost(boolean aiScreenVisible) {
        boolean foreground = context instanceof NxCodeApplication
                && ((NxCodeApplication) context).isInForeground();
        return NotificationPolicy.shouldPost(
                settings.notificationsEnabled(),
                settings.notificationsAi(),
                aiScreenVisible,
                foreground,
                availability(context) == Availability.READY);
    }

    @NonNull
    private PendingIntent openAiIntent(int requestCode) {
        Intent intent = new Intent(context, MainActivity.class)
                .setAction(ACTION_OPEN_AI)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Runtime permission, app-level disablement and channel disablement, in that order. */
    @NonNull
    public static Availability availability(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Availability.PERMISSION_REQUIRED;
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return Availability.APP_DISABLED;
        }
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel = manager == null
                ? null : manager.getNotificationChannel(CHANNEL_AI);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return Availability.CHANNEL_DISABLED;
        }
        return Availability.READY;
    }

    /** True when the runtime permission has to be requested before anything can post. */
    public static boolean needsRuntimePermission(@NonNull Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }
}
