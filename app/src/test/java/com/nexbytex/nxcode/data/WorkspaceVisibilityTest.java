package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The Show Missing Projects preference only filters the list. Registry records are never
 * removed or mutated, so hiding a missing workspace can always be undone.
 */
public class WorkspaceVisibilityTest {

    @Test
    public void hidingMissingKeepsReadyAndInvalidRecords() {
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(record("ws-ready", WorkspaceStatus.READY));
        records.add(record("ws-missing", WorkspaceStatus.MISSING));
        records.add(record("ws-invalid", WorkspaceStatus.INVALID));

        List<WorkspaceRecord> visible = WorkspaceVisibility.visible(records, false);

        assertEquals(2, visible.size());
        assertEquals("ws-ready", visible.get(0).getId());
        assertEquals("ws-invalid", visible.get(1).getId());
        assertEquals("the registry list itself must stay untouched", 3, records.size());
    }

    @Test
    public void showingMissingReturnsEveryRecordInOrder() {
        List<WorkspaceRecord> records = new ArrayList<>();
        records.add(record("ws-missing", WorkspaceStatus.MISSING));
        records.add(record("ws-ready", WorkspaceStatus.READY));

        List<WorkspaceRecord> visible = WorkspaceVisibility.visible(records, true);

        assertEquals(2, visible.size());
        assertEquals("ws-missing", visible.get(0).getId());
        assertEquals("ws-ready", visible.get(1).getId());
        assertNotSame("filtering must return a new list", records, visible);
    }

    @Test
    public void emptyRegistryStaysEmpty() {
        assertTrue(WorkspaceVisibility.visible(Collections.emptyList(), false).isEmpty());
        assertTrue(WorkspaceVisibility.visible(Collections.emptyList(), true).isEmpty());
    }

    private static WorkspaceRecord record(String id, WorkspaceStatus status) {
        return new WorkspaceRecord(1, id, id, null, "Website", "content://root/" + id,
                0L, 0L, 0L, 0L, Collections.emptyMap(), Collections.emptyMap(),
                null, null, status);
    }
}
