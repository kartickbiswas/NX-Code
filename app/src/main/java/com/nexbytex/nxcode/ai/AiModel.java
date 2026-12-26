package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/** One model a provider can run; ids are provider-specific and never inferred. */
public final class AiModel {

    private final String id;
    private final String displayName;
    private final AiModelCapabilities capabilities;

    public AiModel(@NonNull String id, @NonNull String displayName,
                   @NonNull AiModelCapabilities capabilities) {
        this.id = requireIdentifier(id);
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @NonNull
    public AiModelCapabilities getCapabilities() {
        return capabilities;
    }

    @NonNull
    private static String requireIdentifier(@Nullable String id) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("model id must not be blank");
        }
        return id.trim();
    }

    @NonNull
    @Override
    public String toString() {
        return "AiModel{id=" + id + "}";
    }
}
