package com.nexbytex.nxcode.ui.create;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class CreateProjectUiState {

    private final String name;
    private final String description;
    private final String developmentType;
    private final boolean nameError;
    private final boolean canCreate;
    private final String storageLabel;

    public CreateProjectUiState(@NonNull String name, @NonNull String description,
                                @NonNull String developmentType, boolean nameError,
                                boolean canCreate, @Nullable String storageLabel) {
        this.name = name;
        this.description = description;
        this.developmentType = developmentType;
        this.nameError = nameError;
        this.canCreate = canCreate;
        this.storageLabel = storageLabel;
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
    public String getDevelopmentType() {
        return developmentType;
    }

    public boolean isNameError() {
        return nameError;
    }

    public boolean isCanCreate() {
        return canCreate;
    }

    /** Human-readable storage path, or null when no storage location is selected yet. */
    @Nullable
    public String getStorageLabel() {
        return storageLabel;
    }
}
