package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * Resolves the plugin that provides a workspace project type. Implemented by the plugin
 * layer; {@link WorkspaceManager} falls back to built-in ids when no plugin claims a type.
 */
public interface PluginIdentityResolver {

    /** Plugin identity written into workspace records and manifests. */
    final class PluginIdentity {
        private final String pluginId;
        private final String pluginVersion;

        public PluginIdentity(@Nullable String pluginId, @Nullable String pluginVersion) {
            this.pluginId = pluginId;
            this.pluginVersion = pluginVersion;
        }

        @Nullable
        public String getPluginId() {
            return pluginId;
        }

        @Nullable
        public String getPluginVersion() {
            return pluginVersion;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof PluginIdentity)) {
                return false;
            }
            PluginIdentity that = (PluginIdentity) o;
            return Objects.equals(pluginId, that.pluginId)
                    && Objects.equals(pluginVersion, that.pluginVersion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(pluginId, pluginVersion);
        }
    }

    /** Identity for a project type, or null when no plugin provides it. */
    @Nullable
    PluginIdentity resolve(@NonNull String type);
}
