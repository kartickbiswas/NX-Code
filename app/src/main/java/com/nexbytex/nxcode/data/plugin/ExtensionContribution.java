package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A data-only extension contribution registered by a plugin: which plugin contributed it,
 * at which extension point, with a stable extension id and string metadata.
 * No code is attached or executed.
 */
public final class ExtensionContribution {

    private final String pluginId;
    private final ExtensionPoint point;
    private final String extensionId;
    private final Map<String, String> data;

    public ExtensionContribution(@NonNull String pluginId, @NonNull ExtensionPoint point,
                                 @NonNull String extensionId,
                                 @Nullable Map<String, String> data) {
        this.pluginId = pluginId;
        this.point = point;
        this.extensionId = extensionId;
        Map<String, String> copy = new LinkedHashMap<>();
        if (data != null) {
            copy.putAll(data);
        }
        this.data = Collections.unmodifiableMap(copy);
    }

    @NonNull
    public String getPluginId() {
        return pluginId;
    }

    @NonNull
    public ExtensionPoint getPoint() {
        return point;
    }

    @NonNull
    public String getExtensionId() {
        return extensionId;
    }

    @NonNull
    public Map<String, String> getData() {
        return data;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ExtensionContribution)) {
            return false;
        }
        ExtensionContribution that = (ExtensionContribution) o;
        return pluginId.equals(that.pluginId)
                && point == that.point
                && extensionId.equals(that.extensionId)
                && data.equals(that.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pluginId, point, extensionId, data);
    }

    @NonNull
    @Override
    public String toString() {
        return "ExtensionContribution{" + pluginId + "/" + point.getId()
                + "/" + extensionId + "}";
    }
}
