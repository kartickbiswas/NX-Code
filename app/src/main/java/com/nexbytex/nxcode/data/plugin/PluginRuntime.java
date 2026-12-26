package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.PluginRecord;

/**
 * Controlled plugin activation lifecycle (API v1).
 *
 * <p><b>Honest runtime limitation:</b> NX Code does not execute plugin code. There is no
 * JavaScript evaluation, shell execution, reflection-based loading, or dex/class loading.
 * "Activation" means validating the plugin, verifying package integrity, and registering
 * its declared <i>data-only</i> extension contributions with {@link ExtensionRegistry};
 * the manifest {@code entryPoint} is recorded for future safe runtimes but is never
 * loaded or invoked. Plugins therefore extend NX Code only through declarative
 * contributions the application chooses to honor.
 */
public interface PluginRuntime {

    /** Activates a plugin: registers its declared extension contributions. */
    @NonNull
    PluginResult<Void> activate(@NonNull PluginRecord record);

    /** Deactivates a plugin: removes every contribution it registered. */
    @NonNull
    PluginResult<Void> deactivate(@NonNull String pluginId);
}
