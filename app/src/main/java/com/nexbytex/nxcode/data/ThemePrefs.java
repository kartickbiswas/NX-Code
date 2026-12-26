package com.nexbytex.nxcode.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

public final class ThemePrefs {

    public static final String MODE_SYSTEM = "system";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_DARK = "dark";

    private static final String KEY_THEME_MODE = "theme_mode";

    private ThemePrefs() {
    }

    public static String getThemeMode(Context context) {
        return prefs(context).getString(KEY_THEME_MODE, MODE_SYSTEM);
    }

    public static void setThemeMode(Context context, String mode) {
        prefs(context).edit().putString(KEY_THEME_MODE, sanitizedMode(mode)).apply();
    }

    /** Unknown or missing values fall back to following the system setting. */
    public static String sanitizedMode(String mode) {
        if (MODE_LIGHT.equals(mode)) {
            return MODE_LIGHT;
        }
        if (MODE_DARK.equals(mode)) {
            return MODE_DARK;
        }
        return MODE_SYSTEM;
    }

    public static void apply(Context context) {
        AppCompatDelegate.setDefaultNightMode(toNightMode(getThemeMode(context)));
    }

    public static int toNightMode(String mode) {
        if (MODE_LIGHT.equals(mode)) {
            return AppCompatDelegate.MODE_NIGHT_NO;
        }
        if (MODE_DARK.equals(mode)) {
            return AppCompatDelegate.MODE_NIGHT_YES;
        }
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE);
    }
}
