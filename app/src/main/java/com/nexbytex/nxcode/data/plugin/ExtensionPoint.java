package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Extension points a plugin can contribute to (versioned plugin API v1):
 * project types, languages/tooling, editor extensions, themes, commands/actions,
 * file actions, and AI integrations.
 *
 * <p>Contributions are data-only descriptors; NX Code decides how (and whether) each
 * descriptor affects its features. See {@link ExtensionRegistry}.
 *
 * <p>Only {@link #PROJECT_TYPE} has a runtime consumer in this build (Create Project's
 * type chooser). The remaining points are reserved identifiers: manifests may not declare
 * them until a real consumer exists, so an installed plugin can never appear to provide a
 * capability the app does not use.
 */
public enum ExtensionPoint {
    PROJECT_TYPE("projectType"),
    LANGUAGE("language"),
    EDITOR("editor"),
    THEME("theme"),
    COMMAND("command"),
    FILE_ACTION("fileAction"),
    AI("ai");

    private final String id;

    ExtensionPoint(@NonNull String id) {
        this.id = id;
    }

    @NonNull
    public String getId() {
        return id;
    }

    /** True when this build actually reads contributions at this point. */
    public boolean isConsumable() {
        return this == PROJECT_TYPE;
    }

    @Nullable
    public static ExtensionPoint fromId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (ExtensionPoint point : values()) {
            if (point.id.equals(id)) {
                return point;
            }
        }
        return null;
    }
}
