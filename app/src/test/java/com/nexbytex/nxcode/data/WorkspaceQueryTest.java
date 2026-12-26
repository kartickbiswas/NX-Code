package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.List;

public class WorkspaceQueryTest {

    private static final long MINUTE = 60_000L;
    private static final long NOW = 1_700_000_000_000L;

    private static List<WorkspaceRecord> seed() {
        return InMemoryWorkspaceRepository.seedWorkspaces(NOW);
    }

    @Test
    public void filtersByName() {
        List<WorkspaceRecord> result = WorkspaceQuery.filter(seed(), "portfolio");
        assertEquals(1, result.size());
        assertEquals("Portfolio Website", result.get(0).getName());
    }

    @Test
    public void filtersByNumber() {
        List<WorkspaceRecord> result = WorkspaceQuery.filter(seed(), "#001");
        assertEquals(1, result.size());
        assertEquals("My Website", result.get(0).getName());
    }

    @Test
    public void filtersByType() {
        List<WorkspaceRecord> result = WorkspaceQuery.filter(seed(), "android");
        assertEquals(1, result.size());
        assertEquals("NX Code App", result.get(0).getName());
    }

    @Test
    public void filtersByDescription() {
        List<WorkspaceRecord> result = WorkspaceQuery.filter(seed(), "showcase");
        assertEquals(1, result.size());
        assertEquals("ws-003", result.get(0).getId());
    }

    @Test
    public void matchingIsCaseInsensitive() {
        List<WorkspaceRecord> result = WorkspaceQuery.filter(seed(), "WIDGET");
        assertTrue(result.isEmpty());
        result = WorkspaceQuery.filter(seed(), "OLD site");
        assertEquals(1, result.size());
        assertEquals("Old Site", result.get(0).getName());
    }

    @Test
    public void emptyOrNullQueryReturnsAll() {
        assertEquals(4, WorkspaceQuery.filter(seed(), null).size());
        assertEquals(4, WorkspaceQuery.filter(seed(), "").size());
        assertEquals(4, WorkspaceQuery.filter(seed(), "   ").size());
    }

    @Test
    public void noMatchReturnsEmpty() {
        assertTrue(WorkspaceQuery.filter(seed(), "zzz-missing").isEmpty());
    }

    @Test
    public void nullDescriptionDoesNotCrash() {
        WorkspaceRecord record = new WorkspaceRecord(1, "ws", "Plain", null, "Website",
                NOW, NOW - MINUTE, NOW, WorkspaceStatus.READY);
        List<WorkspaceRecord> result =
                WorkspaceQuery.filter(List.of(record), "plain");
        assertEquals(1, result.size());
    }
}
