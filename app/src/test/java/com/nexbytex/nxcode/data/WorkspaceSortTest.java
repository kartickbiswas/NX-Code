package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;

import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class WorkspaceSortTest {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 86_400_000L;
    private static final long NOW = 1_700_000_000_000L;

    private static List<WorkspaceRecord> fixture() {
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(new WorkspaceRecord(1, "ws-001", "My Website", null, "Website",
                NOW - 30 * DAY, NOW - 12 * MINUTE, NOW - 12 * MINUTE,
                com.nexbytex.nxcode.data.model.WorkspaceStatus.READY));
        records.add(new WorkspaceRecord(2, "ws-002", "NX Code App", null, "Android",
                NOW - 60 * DAY, NOW - 2 * HOUR, NOW - 3 * HOUR,
                com.nexbytex.nxcode.data.model.WorkspaceStatus.READY));
        records.add(new WorkspaceRecord(3, "ws-003", "Portfolio Website", "desc", "Website",
                NOW - 10 * DAY, NOW - 26 * HOUR, NOW - 26 * HOUR,
                com.nexbytex.nxcode.data.model.WorkspaceStatus.READY));
        records.add(new WorkspaceRecord(4, "ws-004", "Old Site", null, "Website",
                NOW - 200 * DAY, NOW - 5 * DAY, NOW - 5 * DAY,
                com.nexbytex.nxcode.data.model.WorkspaceStatus.MISSING));
        return records;
    }

    private static List<String> ids(List<WorkspaceRecord> records) {
        List<String> ids = new ArrayList<>();
        for (WorkspaceRecord record : records) {
            ids.add(record.getId());
        }
        return ids;
    }

    @Test
    public void sortsByRecentlyOpened() {
        List<String> ids = ids(WorkspaceSort.sort(fixture(), SortMode.RECENTLY_OPENED));
        assertEquals(List.of("ws-001", "ws-002", "ws-003", "ws-004"), ids);
    }

    @Test
    public void sortsByRecentlyModified() {
        List<String> ids = ids(WorkspaceSort.sort(fixture(), SortMode.RECENTLY_MODIFIED));
        assertEquals(List.of("ws-001", "ws-002", "ws-003", "ws-004"), ids);
    }

    @Test
    public void sortsByNameCaseInsensitive() {
        List<WorkspaceRecord> records = fixture();
        Collections.reverse(records);
        List<String> names = new ArrayList<>();
        for (WorkspaceRecord record : WorkspaceSort.sort(records, SortMode.NAME)) {
            names.add(record.getName());
        }
        assertEquals(List.of("My Website", "NX Code App", "Old Site", "Portfolio Website"), names);
    }

    @Test
    public void sortsByCreated() {
        List<String> ids = ids(WorkspaceSort.sort(fixture(), SortMode.CREATED));
        assertEquals(List.of("ws-003", "ws-001", "ws-002", "ws-004"), ids);
    }

    @Test
    public void tieBreakFallsBackToNumber() {
        long t = NOW - HOUR;
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(new WorkspaceRecord(9, "ws-009", "Bravo", null, "Website",
                t, t, t, com.nexbytex.nxcode.data.model.WorkspaceStatus.READY));
        records.add(new WorkspaceRecord(2, "ws-002", "alpha", null, "Website",
                t, t, t, com.nexbytex.nxcode.data.model.WorkspaceStatus.READY));
        List<String> ids = ids(WorkspaceSort.sort(records, SortMode.NAME));
        assertEquals(List.of("ws-002", "ws-009"), ids);
    }

    @Test
    public void sortsByStatusWithUsableWorkspacesFirst() {
        long t = NOW - HOUR;
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(record(5, "ws-005", WorkspaceStatus.MISSING, t));
        records.add(record(4, "ws-004", WorkspaceStatus.INVALID, t));
        records.add(record(3, "ws-003", WorkspaceStatus.RECOVERABLE, t));
        records.add(record(2, "ws-002", WorkspaceStatus.UNVERIFIED, t));
        records.add(record(9, "ws-009", WorkspaceStatus.READY, t));
        records.add(record(1, "ws-001", WorkspaceStatus.READY, t));

        List<String> ids = ids(WorkspaceSort.sort(records, SortMode.STATUS));

        assertEquals(List.of("ws-001", "ws-009", "ws-002", "ws-003", "ws-004", "ws-005"),
                ids);
    }

    @Test
    public void doesNotMutateInput() {
        List<WorkspaceRecord> records = fixture();
        WorkspaceSort.sort(records, SortMode.NAME);
        assertEquals(4, records.size());
        assertEquals("My Website", records.get(0).getName());
    }

    private static WorkspaceRecord record(int number, String id, WorkspaceStatus status,
                                          long timestamp) {
        return new WorkspaceRecord(number, id, id, null, "Website",
                timestamp, timestamp, timestamp, status);
    }
}
