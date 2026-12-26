package com.nexbytex.nxcode.notifications;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure notification decisions, kept free of Android APIs so the rules are testable.
 *
 * <p>A notification is only posted when the user asked for it in NX Code, Android
 * allows it, and the event would otherwise be missed: the AI panel is not on screen
 * while the app is in the foreground. Duplicates are suppressed by comparing the
 * event signature and the elapsed time, not by relying on the system.
 */
public final class NotificationPolicy {

    /** A repeated identical event inside this window is treated as a duplicate. */
    public static final long DUPLICATE_WINDOW_MS = 5_000L;

    private NotificationPolicy() {
    }

    public static boolean shouldPost(boolean masterEnabled, boolean aiEnabled,
                                     boolean screenVisible, boolean appInForeground,
                                     boolean systemUsable) {
        return masterEnabled && aiEnabled && systemUsable
                && !(screenVisible && appInForeground);
    }

    /**
     * True only for the same event signature inside the window. A clock that moved
     * backwards never suppresses an alert.
     */
    public static boolean isDuplicate(@Nullable String lastSignature,
                                      @NonNull String signature,
                                      long lastPostedAt, long now) {
        if (lastSignature == null || !lastSignature.equals(signature)) {
            return false;
        }
        long elapsed = now - lastPostedAt;
        return elapsed >= 0 && elapsed < DUPLICATE_WINDOW_MS;
    }
}
