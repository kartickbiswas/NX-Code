package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.List;

public class InMemoryWorkspaceRepositoryTest {

    private static final long NOW = 1_700_000_000_000L;

    @Test
    public void seedsExactlyFourWorkspaces() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        assertEquals(4, seeded.size());
        assertEquals("ws-001", seeded.get(0).getId());
        assertEquals("#001", seeded.get(0).getNumberLabel());
        assertEquals("My Website", seeded.get(0).getName());
        assertEquals("ws-002", seeded.get(1).getId());
        assertEquals("#002", seeded.get(1).getNumberLabel());
        assertEquals("NX Code App", seeded.get(1).getName());
        assertEquals("ws-003", seeded.get(2).getId());
        assertEquals("ws-004", seeded.get(3).getId());
        assertEquals("Old Site", seeded.get(3).getName());
    }

    @Test
    public void missingWorkspaceRemainsVisible() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        boolean missingVisible = false;
        for (WorkspaceRecord record : seeded) {
            if (record.getStatus() == WorkspaceStatus.MISSING) {
                missingVisible = true;
                assertEquals("ws-004", record.getId());
            }
        }
        assertTrue(missingVisible);
    }

    @Test
    public void portfolioHasDescription() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        WorkspaceRecord portfolio = seeded.get(2);
        assertEquals("Portfolio Website", portfolio.getName());
        assertTrue(portfolio.getDescription() != null && !portfolio.getDescription().isEmpty());
    }

    @Test
    public void removeByIdRemovesSingleRecord() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        List<WorkspaceRecord> updated = InMemoryWorkspaceRepository.removeById(seeded, "ws-002");
        assertEquals(3, updated.size());
        for (WorkspaceRecord record : updated) {
            assertTrue(!record.getId().equals("ws-002"));
        }
        assertEquals(4, seeded.size());
    }

    @Test
    public void removeByIdIgnoresUnknownId() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        List<WorkspaceRecord> updated =
                InMemoryWorkspaceRepository.removeById(seeded, "nope");
        assertEquals(4, updated.size());
    }

    @Test
    public void removeByIdCanEmptyTheList() {
        List<WorkspaceRecord> seeded = InMemoryWorkspaceRepository.seedWorkspaces(NOW);
        List<WorkspaceRecord> updated = seeded;
        for (WorkspaceRecord record : seeded) {
            updated = InMemoryWorkspaceRepository.removeById(updated, record.getId());
        }
        assertTrue(updated.isEmpty());
        assertEquals(4, seeded.size());
    }
}
