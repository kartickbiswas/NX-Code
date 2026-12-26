package com.nexbytex.nxcode.ui.settings;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.plugin.PluginError;

/**
 * Maps plugin-core error codes to the feedback category the install UI shows. Manifest,
 * package and extension validation failures collapse into one "invalid package" message;
 * compatibility, duplicate-id, reserved-id, permission and storage failures stay distinct
 * because the user can act on them differently.
 */
public final class PluginInstallFeedback {

    public enum Kind {
        INVALID_PACKAGE,
        INCOMPATIBLE,
        ALREADY_INSTALLED,
        RESERVED_ID,
        PROTECTED,
        PACKAGE_STATE,
        DOWNGRADE,
        PERMISSION,
        STORAGE,
        GENERIC
    }

    private PluginInstallFeedback() {
    }

    @NonNull
    public static Kind kindFor(@NonNull PluginError error) {
        switch (error) {
            case INCOMPATIBLE_API:
                return Kind.INCOMPATIBLE;
            case ALREADY_INSTALLED:
                return Kind.ALREADY_INSTALLED;
            case RESERVED_ID:
                return Kind.RESERVED_ID;
            case BUILT_IN_PROTECTED:
                return Kind.PROTECTED;
            case MISSING_PACKAGE:
            case INTEGRITY_FAILED:
                return Kind.PACKAGE_STATE;
            case VERSION_DOWNGRADE:
                return Kind.DOWNGRADE;
            case PERMISSION_DENIED:
                return Kind.PERMISSION;
            case READ_FAILED:
            case STORAGE_FAILED:
                return Kind.STORAGE;
            case NOT_FOUND:
            case ACTIVATION_FAILED:
            case PLUGIN_DISABLED:
            case INVALID_PATH:
                return Kind.GENERIC;
            default:
                return Kind.INVALID_PACKAGE;
        }
    }
}
