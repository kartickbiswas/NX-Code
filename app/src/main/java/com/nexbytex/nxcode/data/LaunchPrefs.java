package com.nexbytex.nxcode.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class LaunchPrefs {

    private static final String PREFS_NAME = "nx_launch_prefs";
    // Legacy key: it now records that storage setup finished, so existing installs
    // that completed the old onboarding are not sent back through setup.
    private static final String KEY_SETUP_COMPLETED = "onboarding_completed";
    private static final String KEY_LAST_WORKSPACE_ID = "last_workspace_id";

    private LaunchPrefs() {
    }

    public static boolean isSetupCompleted(Context context) {
        return prefs(context).getBoolean(KEY_SETUP_COMPLETED, false);
    }

    public static void setSetupCompleted(Context context, boolean completed) {
        prefs(context).edit().putBoolean(KEY_SETUP_COMPLETED, completed).apply();
    }

    /** Workspace shown most recently, or null when the user never opened one. */
    @Nullable
    public static String getLastWorkspaceId(@NonNull Context context) {
        String value = prefs(context).getString(KEY_LAST_WORKSPACE_ID, null);
        return value == null || value.isEmpty() ? null : value;
    }

    public static void setLastWorkspaceId(@NonNull Context context, @NonNull String workspaceId) {
        if (!workspaceId.isEmpty()) {
            prefs(context).edit().putString(KEY_LAST_WORKSPACE_ID, workspaceId).apply();
        }
    }

    public static void clearLastWorkspaceId(@NonNull Context context) {
        prefs(context).edit().remove(KEY_LAST_WORKSPACE_ID).apply();
    }

    /** Clears the pointer only when it still names {@code workspaceId}. */
    public static void clearLastWorkspaceIdIf(@NonNull Context context,
                                              @NonNull String workspaceId) {
        if (workspaceId.equals(getLastWorkspaceId(context))) {
            clearLastWorkspaceId(context);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
