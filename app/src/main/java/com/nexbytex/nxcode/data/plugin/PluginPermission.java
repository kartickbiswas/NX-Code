package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The known plugin permission set. Plugins declare permissions in their manifest; each
 * permission must be granted explicitly before a plugin operation can use it. Unknown
 * permission identifiers in a manifest fail validation.
 *
 * <p>Grants are stored per plugin as identifier strings so the persisted record stays
 * forward-compatible; conversion happens through {@link #fromId(String)}.
 */
public enum PluginPermission {
    WORKSPACE_READ("workspace.read"),
    WORKSPACE_WRITE("workspace.write"),
    WORKSPACE_CREATE("workspace.create"),
    TERMINAL_EXECUTE("terminal.execute"),
    NETWORK_ACCESS("network.access");

    private final String id;

    PluginPermission(@NonNull String id) {
        this.id = id;
    }

    @NonNull
    public String getId() {
        return id;
    }

    /** Parses a permission identifier; null when the identifier is unknown. */
    @Nullable
    public static PluginPermission fromId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (PluginPermission permission : values()) {
            if (permission.id.equals(id)) {
                return permission;
            }
        }
        return null;
    }

    public static boolean isKnownId(@Nullable String id) {
        return fromId(id) != null;
    }
}
