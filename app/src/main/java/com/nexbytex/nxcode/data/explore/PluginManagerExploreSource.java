package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.plugin.ExtensionContribution;
import com.nexbytex.nxcode.data.plugin.ExtensionPoint;
import com.nexbytex.nxcode.data.plugin.PluginManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only {@link ExplorePluginSource} over the real plugin core. Installed state and
 * project-type availability always come from the live registry, never from the catalogue.
 */
public final class PluginManagerExploreSource implements ExplorePluginSource {

    private static final String DATA_TYPE = "type";

    private final PluginManager plugins;

    public PluginManagerExploreSource(@NonNull PluginManager plugins) {
        this.plugins = plugins;
    }

    @NonNull
    @Override
    public List<PluginRecord> installedPlugins() {
        return new ArrayList<>(plugins.getAll());
    }

    @Nullable
    @Override
    public PluginRecord findPlugin(@NonNull String pluginId) {
        return plugins.find(pluginId);
    }

    @Override
    public boolean isProjectTypeAvailable(@NonNull String projectType) {
        if (projectType.isEmpty()) {
            return false;
        }
        for (ExtensionContribution contribution : plugins.getExtensionRegistry()
                .getEnabled(ExtensionPoint.PROJECT_TYPE)) {
            if (projectType.equals(contribution.getData().get(DATA_TYPE))) {
                return true;
            }
        }
        return false;
    }
}
