package com.nexbytex.nxcode.data.backup;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Remembers the last user-chosen backup destination and the last successful backup.
 * Purely local; nothing is synced or uploaded.
 */
public final class BackupPrefs {

    private static final String PREFS = "nx_backup_prefs";
    private static final String KEY_DESTINATION = "destination";
    private static final String KEY_LAST_FILE = "last_file";
    private static final String KEY_LAST_TIME = "last_time";
    private static final String KEY_LAST_COUNT = "last_count";

    private BackupPrefs() {
    }

    @Nullable
    public static String getDestination(@NonNull Context context) {
        return prefs(context).getString(KEY_DESTINATION, null);
    }

    public static void setDestination(@NonNull Context context, @NonNull String treeUri) {
        prefs(context).edit().putString(KEY_DESTINATION, treeUri).apply();
    }

    public static void recordBackup(@NonNull Context context, @NonNull String fileName,
                                    long createdAt, int workspaceCount) {
        prefs(context).edit()
                .putString(KEY_LAST_FILE, fileName)
                .putLong(KEY_LAST_TIME, createdAt)
                .putInt(KEY_LAST_COUNT, workspaceCount)
                .apply();
    }

    @Nullable
    public static String getLastFile(@NonNull Context context) {
        return prefs(context).getString(KEY_LAST_FILE, null);
    }

    public static long getLastTime(@NonNull Context context) {
        return prefs(context).getLong(KEY_LAST_TIME, 0L);
    }

    public static int getLastCount(@NonNull Context context) {
        return prefs(context).getInt(KEY_LAST_COUNT, 0);
    }

    @NonNull
    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
