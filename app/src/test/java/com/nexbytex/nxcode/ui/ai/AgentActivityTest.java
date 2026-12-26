package com.nexbytex.nxcode.ui.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

public class AgentActivityTest {

    @Test
    public void storesAllFields() {
        AgentActivity activity = new AgentActivity(
                AgentActivity.Type.READING_FILE,
                "Reading authentication files",
                "src/AuthService.java",
                AgentActivity.Status.RUNNING,
                1234L);
        assertEquals(AgentActivity.Type.READING_FILE, activity.getType());
        assertEquals("Reading authentication files", activity.getTitle());
        assertEquals("src/AuthService.java", activity.getDetail());
        assertEquals(AgentActivity.Status.RUNNING, activity.getStatus());
        assertEquals(1234L, activity.getTimestamp());
    }

    @Test
    public void detailIsOptional() {
        AgentActivity activity = new AgentActivity(
                AgentActivity.Type.STARTED, "Started", null,
                AgentActivity.Status.DONE, 1L);
        assertNull(activity.getDetail());
    }

    @Test
    public void typeCoversSpecifiedAgentEvents() {
        Set<AgentActivity.Type> expected = EnumSet.of(
                AgentActivity.Type.STARTED,
                AgentActivity.Type.INSPECTING,
                AgentActivity.Type.READING_FILE,
                AgentActivity.Type.WRITING_FILE,
                AgentActivity.Type.RUNNING_COMMAND,
                AgentActivity.Type.RUNNING_TEST,
                AgentActivity.Type.ANALYZING_RESULT,
                AgentActivity.Type.WAITING_CONFIRMATION,
                AgentActivity.Type.COMPLETED,
                AgentActivity.Type.FAILED,
                AgentActivity.Type.STOPPED);
        assertEquals(expected, EnumSet.allOf(AgentActivity.Type.class));
        assertEquals(11, AgentActivity.Type.values().length);
    }

    @Test
    public void statusCoversPendingRunningDoneFailed() {
        assertEquals(4, AgentActivity.Status.values().length);
    }

    @Test
    public void equalityUsesAllFields() {
        AgentActivity base = new AgentActivity(
                AgentActivity.Type.INSPECTING, "Inspecting project", null,
                AgentActivity.Status.DONE, 99L);
        AgentActivity same = new AgentActivity(
                AgentActivity.Type.INSPECTING, "Inspecting project", null,
                AgentActivity.Status.DONE, 99L);
        assertEquals(base, same);
        assertEquals(base.hashCode(), same.hashCode());
        assertNotEquals(base, new AgentActivity(
                AgentActivity.Type.INSPECTING, "Inspecting project", null,
                AgentActivity.Status.RUNNING, 99L));
        assertNotEquals(base, new AgentActivity(
                AgentActivity.Type.INSPECTING, "Other title", null,
                AgentActivity.Status.DONE, 99L));
        assertNotEquals(base, new AgentActivity(
                AgentActivity.Type.INSPECTING, "Inspecting project", null,
                AgentActivity.Status.DONE, 100L));
        assertEquals(Arrays.asList(
                AgentActivity.Status.PENDING,
                AgentActivity.Status.RUNNING,
                AgentActivity.Status.DONE,
                AgentActivity.Status.FAILED).size(),
                AgentActivity.Status.values().length);
    }
}
