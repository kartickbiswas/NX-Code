package com.nexbytex.nxcode.data.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class WorkspaceRecordTest {

    private static final long NOW = 1_700_000_000_000L;

    private static WorkspaceRecord record(int number) {
        return new WorkspaceRecord(number, "ws-" + number, "Name", null, "Website",
                NOW, NOW, NOW, WorkspaceStatus.READY);
    }

    @Test
    public void formatsNumbersAsThreeDigitLabels() {
        assertEquals("#001", WorkspaceRecord.formatNumber(1));
        assertEquals("#002", WorkspaceRecord.formatNumber(2));
        assertEquals("#010", WorkspaceRecord.formatNumber(10));
        assertEquals("#100", WorkspaceRecord.formatNumber(100));
        assertEquals("#000", WorkspaceRecord.formatNumber(0));
    }

    @Test
    public void numberLabelMatchesFormat() {
        assertEquals("#007", record(7).getNumberLabel());
    }

    @Test
    public void equalsComparesAllFields() {
        WorkspaceRecord a = new WorkspaceRecord(1, "ws-001", "My Website", null, "Website",
                NOW, NOW, NOW, WorkspaceStatus.READY);
        WorkspaceRecord b = new WorkspaceRecord(1, "ws-001", "My Website", null, "Website",
                NOW, NOW, NOW, WorkspaceStatus.READY);
        WorkspaceRecord c = new WorkspaceRecord(1, "ws-001", "My Website", null, "Website",
                NOW, NOW, NOW, WorkspaceStatus.MISSING);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }
}
