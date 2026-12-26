package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;

/** Store filter. {@link #ALL} is the default; the others map one-to-one to item types. */
public enum ExploreCategory {
    ALL,
    PLUGINS,
    WEBSITE_SCRIPTS,
    APPS,
    RESOURCES;

    public boolean matches(@NonNull ExploreItem item) {
        switch (this) {
            case PLUGINS:
                return item.getType() == ExploreItemType.PLUGIN;
            case WEBSITE_SCRIPTS:
                return item.getType() == ExploreItemType.WEBSITE_SCRIPT;
            case APPS:
                return item.getType() == ExploreItemType.APP;
            case RESOURCES:
                return item.getType() == ExploreItemType.RESOURCE;
            case ALL:
            default:
                return true;
        }
    }

    /** Installed plugins are only meaningful while browsing all entries or plugins. */
    public boolean showsInstalledPlugins() {
        return this == ALL || this == PLUGINS;
    }
}
