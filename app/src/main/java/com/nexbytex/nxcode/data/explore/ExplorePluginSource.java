package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.List;

/**
 * Read-only window onto the plugin core. The Store never mutates plugins; installation
 * and enablement stay in the plugin manager UI.
 */
public interface ExplorePluginSource {

    @NonNull
    List<PluginRecord> installedPlugins();

    @Nullable
    PluginRecord findPlugin(@NonNull String pluginId);

    /** True when an enabled plugin contributes the given workspace project type. */
    boolean isProjectTypeAvailable(@NonNull String projectType);
}
