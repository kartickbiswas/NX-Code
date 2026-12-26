package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Raised when a manifest document cannot be parsed into a {@link PluginManifest}. */
public class PluginManifestException extends Exception {

    public PluginManifestException(@NonNull String message) {
        super(message);
    }
}
