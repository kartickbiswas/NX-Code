package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

/**
 * Checks whether a plugin's declared API version can run on this build.
 * See {@link PluginApiVersion} for the supported range.
 */
public final class PluginCompatibilityChecker {

    public enum Compatibility {
        COMPATIBLE,
        TOO_OLD,
        TOO_NEW,
        INVALID
    }

    @NonNull
    public Compatibility check(int apiVersion) {
        if (apiVersion < 1) {
            return Compatibility.INVALID;
        }
        if (apiVersion < PluginApiVersion.MIN_SUPPORTED) {
            return Compatibility.TOO_OLD;
        }
        if (apiVersion > PluginApiVersion.CURRENT) {
            return Compatibility.TOO_NEW;
        }
        return Compatibility.COMPATIBLE;
    }

    /** Fail-fast variant for install/enable pipelines. */
    @NonNull
    public PluginResult<Void> ensureCompatible(int apiVersion) {
        Compatibility compatibility = check(apiVersion);
        if (compatibility == Compatibility.COMPATIBLE) {
            return PluginResult.ok(null);
        }
        return PluginResult.error(PluginError.INCOMPATIBLE_API,
                "plugin targets API v" + apiVersion + " (" + compatibility
                        + "); this build supports v" + PluginApiVersion.MIN_SUPPORTED
                        + "-v" + PluginApiVersion.CURRENT);
    }
}
