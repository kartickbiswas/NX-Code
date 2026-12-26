package com.nexbytex.nxcode.ui.common;

import android.app.Activity;
import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.StyleRes;

import com.google.android.material.color.DynamicColors;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;

/** Applies the persisted accent or wallpaper-based colors to an activity theme. */
public final class AppearanceTheme {

    private AppearanceTheme() {
    }

    public static void apply(@NonNull Activity activity) {
        if (isDynamicColorActive(activity)) {
            DynamicColors.applyToActivityIfAvailable(activity);
        } else {
            activity.getTheme().applyStyle(accentOverlay(activity), true);
        }
    }

    public static boolean isDynamicColorActive(@NonNull Context context) {
        return AppSettings.persisted(context).dynamicColor() && isDynamicColorAvailable();
    }

    public static boolean isDynamicColorAvailable() {
        return isDynamicColorSupported(Build.VERSION.SDK_INT)
                && DynamicColors.isDynamicColorAvailable();
    }

    /** Dynamic Color requires Android 12 (API 31) or later. */
    public static boolean isDynamicColorSupported(int sdkInt) {
        return sdkInt >= Build.VERSION_CODES.S;
    }

    @StyleRes
    static int accentOverlay(@NonNull Context context) {
        return accentOverlay(AppSettings.persisted(context).accentColor());
    }

    @StyleRes
    static int accentOverlay(@NonNull String accent) {
        switch (accent) {
            case AppSettings.ACCENT_TEAL:
                return R.style.ThemeOverlay_NXCode_Accent_Teal;
            case AppSettings.ACCENT_GREEN:
                return R.style.ThemeOverlay_NXCode_Accent_Green;
            case AppSettings.ACCENT_INDIGO:
                return R.style.ThemeOverlay_NXCode_Accent_Indigo;
            case AppSettings.ACCENT_ORANGE:
                return R.style.ThemeOverlay_NXCode_Accent_Orange;
            case AppSettings.ACCENT_BLUE:
            default:
                return R.style.ThemeOverlay_NXCode_Accent_Blue;
        }
    }
}
