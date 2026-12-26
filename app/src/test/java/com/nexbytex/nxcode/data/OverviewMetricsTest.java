package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class OverviewMetricsTest {

    private static final long HOUR = 3_600_000L;

    @Test
    public void seedsCountTotalProjectsAndPassThroughStatuses() {
        long now = 1_700_000_000_000L;
        OverviewMetrics metrics = OverviewMetrics.from(
                InMemoryWorkspaceRepository.seedWorkspaces(now),
                "Not configured", "Local", "My Website");
        assertEquals(4, metrics.getTotalProjects());
        assertEquals("Not configured", metrics.getBackupStatus());
        assertEquals("Local", metrics.getStorageStatus());
        assertEquals("My Website", metrics.getActiveProject());
    }

    @Test
    public void emptyRepositoryGivesZeroTotalProjects() {
        OverviewMetrics metrics = OverviewMetrics.from(Collections.emptyList(),
                "Not configured", "Local", "No active project");
        assertEquals(0, metrics.getTotalProjects());
        assertEquals("No active project", metrics.getActiveProject());
    }

    @Test
    public void totalCountsEveryRecordRegardlessOfStatus() {
        long now = 1_700_000_000_000L;
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(record(1, "ws-001", WorkspaceStatus.READY, now - HOUR));
        records.add(record(2, "ws-002", WorkspaceStatus.MISSING, now - 2 * HOUR));
        OverviewMetrics metrics = OverviewMetrics.from(records,
                "Not configured", "Local", "Project ws-001");
        assertEquals(2, metrics.getTotalProjects());
    }

    @Test
    public void statusValuesComeFromCallerNotHardcoded() {
        OverviewMetrics metrics = OverviewMetrics.from(Collections.emptyList(),
                "Nightly", "Cloud", "Second Project");
        assertEquals("Nightly", metrics.getBackupStatus());
        assertEquals("Cloud", metrics.getStorageStatus());
        assertEquals("Second Project", metrics.getActiveProject());
    }

    private static WorkspaceRecord record(int number, String id, WorkspaceStatus status,
                                          long modifiedAt) {
        return new WorkspaceRecord(number, id, "Project " + id, null, "Website",
                modifiedAt - HOUR, modifiedAt, modifiedAt, status);
    }
}
