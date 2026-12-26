package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.List;

public final class OverviewMetrics {

    private final int totalProjects;
    private final String backupStatus;
    private final String storageStatus;
    private final String activeProject;

    private OverviewMetrics(int totalProjects, @NonNull String backupStatus,
                            @NonNull String storageStatus, @NonNull String activeProject) {
        this.totalProjects = totalProjects;
        this.backupStatus = backupStatus;
        this.storageStatus = storageStatus;
        this.activeProject = activeProject;
    }

    @NonNull
    public static OverviewMetrics from(@NonNull List<WorkspaceRecord> records,
                                       @NonNull String backupStatus,
                                       @NonNull String storageStatus,
                                       @NonNull String activeProject) {
        return new OverviewMetrics(records.size(), backupStatus, storageStatus, activeProject);
    }

    public int getTotalProjects() {
        return totalProjects;
    }

    @NonNull
    public String getBackupStatus() {
        return backupStatus;
    }

    @NonNull
    public String getStorageStatus() {
        return storageStatus;
    }

    @NonNull
    public String getActiveProject() {
        return activeProject;
    }
}
