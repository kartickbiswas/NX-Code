package com.nexbytex.nxcode.ui.open;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class OpenExistingProjectUiState {

    private final String folderName;
    private final String folderPath;
    private final String folderType;
    private final String errorMessage;
    private final boolean canOpen;

    public OpenExistingProjectUiState(@Nullable String folderName, @Nullable String folderPath,
                                      @Nullable String folderType, @Nullable String errorMessage,
                                      boolean canOpen) {
        this.folderName = folderName;
        this.folderPath = folderPath;
        this.folderType = folderType;
        this.errorMessage = errorMessage;
        this.canOpen = canOpen;
    }

    @NonNull
    public static OpenExistingProjectUiState empty() {
        return new OpenExistingProjectUiState(null, null, null, null, false);
    }

    @Nullable
    public String getFolderName() {
        return folderName;
    }

    @Nullable
    public String getFolderPath() {
        return folderPath;
    }

    @Nullable
    public String getFolderType() {
        return folderType;
    }

    @Nullable
    public String getErrorMessage() {
        return errorMessage;
    }

    public boolean isCanOpen() {
        return canOpen;
    }
}
