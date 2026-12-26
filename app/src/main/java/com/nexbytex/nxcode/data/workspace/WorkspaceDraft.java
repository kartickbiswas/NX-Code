package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Input for creating a brand-new workspace through Create Project. */
public final class WorkspaceDraft {

    private final String name;
    private final String description;
    private final String type;
    private final Map<String, String> configuration;

    public WorkspaceDraft(@NonNull String name, @Nullable String description,
                          @NonNull String type, @NonNull Map<String, String> configuration) {
        this.name = name == null ? "" : name.trim();
        this.description = description == null ? "" : description.trim();
        this.type = type;
        this.configuration = Collections.unmodifiableMap(new LinkedHashMap<>(configuration));
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getDescription() {
        return description;
    }

    @NonNull
    public String getType() {
        return type;
    }

    @NonNull
    public Map<String, String> getConfiguration() {
        return configuration;
    }
}
