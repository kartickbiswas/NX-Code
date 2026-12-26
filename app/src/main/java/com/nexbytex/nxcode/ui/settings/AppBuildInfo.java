package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.pm.PackageInfoCompat;

/**
 * The metadata of the package actually installed on this device. Settings
 * screens read version and build information through this instead of keeping
 * their own copy, so nothing on screen can drift from the built APK.
 */
public final class AppBuildInfo {

    @Nullable
    private final String label;
    @Nullable
    private final String versionName;
    @Nullable
    private final String buildNumber;

    private AppBuildInfo(@Nullable String label, @Nullable String versionName,
                         @Nullable String buildNumber) {
        this.label = label;
        this.versionName = versionName;
        this.buildNumber = buildNumber;
    }

    /**
     * Returns a record with unknown values when the package cannot be resolved, so
     * callers render their own "not available" text instead of a guessed number.
     */
    @NonNull
    public static AppBuildInfo read(@NonNull Context context) {
        Context applicationContext = context.getApplicationContext();
        PackageManager manager = applicationContext.getPackageManager();
        try {
            PackageInfo info = manager.getPackageInfo(applicationContext.getPackageName(), 0);
            CharSequence loadedLabel = info.applicationInfo == null
                    ? null : info.applicationInfo.loadLabel(manager);
            return new AppBuildInfo(
                    loadedLabel == null || loadedLabel.length() == 0
                            ? null : loadedLabel.toString(),
                    info.versionName,
                    String.valueOf(PackageInfoCompat.getLongVersionCode(info)));
        } catch (PackageManager.NameNotFoundException e) {
            return new AppBuildInfo(null, null, null);
        }
    }

    @Nullable
    public String getLabel() {
        return label;
    }

    @Nullable
    public String getVersionName() {
        return versionName;
    }

    @Nullable
    public String getBuildNumber() {
        return buildNumber;
    }
}
