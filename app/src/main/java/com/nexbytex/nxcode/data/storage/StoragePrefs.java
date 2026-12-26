package com.nexbytex.nxcode.data.storage;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Persists the user-selected NX Code storage tree (the parent of every created workspace).
 */
public final class StoragePrefs {

    private static final String PREFS_NAME = "nx_storage_prefs";
    private static final String KEY_STORAGE_TREE = "storage_tree_uri";

    private StoragePrefs() {
    }

    @Nullable
    public static String getStorageTree(@NonNull Context context) {
        String value = prefs(context).getString(KEY_STORAGE_TREE, null);
        return value == null || value.isEmpty() ? null : value;
    }

    public static void setStorageTree(@NonNull Context context, @NonNull String treeUri) {
        prefs(context).edit().putString(KEY_STORAGE_TREE, treeUri).apply();
    }

    public static void clearStorageTree(@NonNull Context context) {
        prefs(context).edit().remove(KEY_STORAGE_TREE).apply();
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
