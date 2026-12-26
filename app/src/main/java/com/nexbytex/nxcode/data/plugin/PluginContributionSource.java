package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Production contribution source: built-ins come from {@link BuiltinPluginCatalog};
 * installed community plugins are read from their validated package manifest.
 *
 * <p>Reading the package (instead of trusting in-memory state) means activation always
 * reflects what is actually installed on disk. A missing, tampered or invalid package
 * throws, which the runtime turns into {@link PluginError#ACTIVATION_FAILED} for that
 * plugin only.
 */
public final class PluginContributionSource implements DeclaredExtensionRuntime.ContributionSource {

    private final Map<String, List<ExtensionContribution>> builtins;
    private final PluginStorage storage;
    private final ManifestValidator validator = new ManifestValidator();

    public PluginContributionSource(@NonNull Map<String, List<ExtensionContribution>> builtins,
                                    @NonNull PluginStorage storage) {
        this.builtins = builtins;
        this.storage = storage;
    }

    @NonNull
    @Override
    public List<ExtensionContribution> contributionsFor(@NonNull String pluginId) {
        List<ExtensionContribution> builtIn = builtins.get(pluginId);
        if (builtIn != null) {
            return builtIn;
        }
        String manifestJson = storage.readPackage(pluginId);
        if (manifestJson == null) {
            return Collections.emptyList();
        }
        PluginResult<PluginManifest> parsed = validator.parseAndValidate(manifestJson);
        if (!parsed.isSuccess()) {
            throw new IllegalStateException("installed manifest for " + pluginId
                    + " is invalid: " + parsed.getDetail());
        }
        PluginManifest manifest = parsed.getData();
        if (!pluginId.equals(manifest.getId())) {
            throw new IllegalStateException("installed manifest id " + manifest.getId()
                    + " does not match package " + pluginId);
        }
        List<ExtensionContribution> contributions = new ArrayList<>();
        for (PluginManifest.Extension extension : manifest.getExtensions()) {
            ExtensionPoint point = ExtensionPoint.fromId(extension.getPointId());
            if (point == null) {
                throw new IllegalStateException("unknown extension point "
                        + extension.getPointId());
            }
            contributions.add(new ExtensionContribution(pluginId, point,
                    extension.getExtensionId(), extension.getData()));
        }
        return contributions;
    }
}
