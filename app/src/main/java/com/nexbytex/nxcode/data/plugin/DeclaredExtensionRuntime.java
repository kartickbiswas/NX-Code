package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.List;

/**
 * The production {@link PluginRuntime}: activation registers declared data-only
 * contributions through a {@link ContributionSource} and never executes plugin code.
 *
 * <p>Built-in contributions come from {@link BuiltinPluginCatalog}; community
 * contributions come from the plugin's validated package manifest
 * ({@link PluginContributionSource}). The manifest entry point is intentionally not
 * executed.
 *
 * <p>Failure isolation: a failing source for one plugin produces an
 * {@link PluginError#ACTIVATION_FAILED} result for that plugin only; already-registered
 * contributions of other plugins are untouched.
 */
public final class DeclaredExtensionRuntime implements PluginRuntime {

    /** Supplies the declared contributions for a plugin id (built-in catalog lookup). */
    public interface ContributionSource {
        @NonNull
        List<ExtensionContribution> contributionsFor(@NonNull String pluginId);
    }

    private final ExtensionRegistry extensionRegistry;
    private final ContributionSource contributionSource;

    public DeclaredExtensionRuntime(@NonNull ExtensionRegistry extensionRegistry,
                                    @NonNull ContributionSource contributionSource) {
        this.extensionRegistry = extensionRegistry;
        this.contributionSource = contributionSource;
    }

    @NonNull
    @Override
    public PluginResult<Void> activate(@NonNull PluginRecord record) {
        try {
            List<ExtensionContribution> contributions =
                    contributionSource.contributionsFor(record.getId());
            // Clean slate first so re-activation can never duplicate contributions.
            extensionRegistry.unregisterPlugin(record.getId());
            extensionRegistry.registerAll(contributions);
            return PluginResult.ok(null);
        } catch (RuntimeException e) {
            return PluginResult.error(PluginError.ACTIVATION_FAILED,
                    "contributions for " + record.getId() + " failed: " + e.getMessage());
        }
    }

    @NonNull
    @Override
    public PluginResult<Void> deactivate(@NonNull String pluginId) {
        try {
            extensionRegistry.unregisterPlugin(pluginId);
            return PluginResult.ok(null);
        } catch (RuntimeException e) {
            return PluginResult.error(PluginError.ACTIVATION_FAILED,
                    "cleanup for " + pluginId + " failed: " + e.getMessage());
        }
    }
}
