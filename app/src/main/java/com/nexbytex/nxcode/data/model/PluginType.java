package com.nexbytex.nxcode.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Origin of a plugin: shipped with NX Code or installed separately. */
public enum PluginType {
    BUILT_IN("builtin"),
    COMMUNITY("community");

    private final String manifestValue;

    PluginType(@NonNull String manifestValue) {
        this.manifestValue = manifestValue;
    }

    @NonNull
    public String getManifestValue() {
        return manifestValue;
    }

    /** Parses a manifest "type" value; null when unknown or missing. */
    @Nullable
    public static PluginType fromManifestValue(@Nullable String value) {
        if (value == null) {
            return null;
        }
        for (PluginType type : values()) {
            if (type.manifestValue.equals(value)) {
                return type;
            }
        }
        return null;
    }
}
