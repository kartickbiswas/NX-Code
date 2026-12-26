package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.Collections;

/**
 * Launch-time decision table: only a registered, READY workspace with an accessible folder
 * may reopen automatically; every other state stays on Home for the recovery UI.
 */
public class WorkspaceResumeDeciderTest {

    private static final String ID = "ws-1";
    private static final String ROOT = "content://nx.test/tree/root";

    @Test
    public void launchPreferenceGatesEveryResumeAttempt() {
        assertTrue(WorkspaceResumeDecider.shouldCheck(true, ID));
        assertFalse("the preference off must suppress the stored pointer",
                WorkspaceResumeDecider.shouldCheck(false, ID));
        assertFalse(WorkspaceResumeDecider.shouldCheck(true, null));
        assertFalse(WorkspaceResumeDecider.shouldCheck(true, ""));
        assertFalse(WorkspaceResumeDecider.shouldCheck(false, null));
    }

    @Test
    public void noRememberedWorkspaceDoesNothing() {
        assertEquals(WorkspaceResumeDecider.Action.NONE,
                WorkspaceResumeDecider.decide(null, null, false));
        assertEquals(WorkspaceResumeDecider.Action.NONE,
                WorkspaceResumeDecider.decide("", record(ROOT, WorkspaceStatus.READY), true));
    }

    @Test
    public void missingRecordClearsThePointer() {
        assertEquals(WorkspaceResumeDecider.Action.CLEAR_POINTER,
                WorkspaceResumeDecider.decide(ID, null, false));
    }

    @Test
    public void recordWithAnotherIdClearsThePointer() {
        WorkspaceRecord other = new WorkspaceRecord(2, "ws-2", "Other", null, "Website",
                ROOT, 0L, 0L, 0L, 0L, Collections.emptyMap(), Collections.emptyMap(),
                null, null, WorkspaceStatus.READY);

        assertEquals(WorkspaceResumeDecider.Action.CLEAR_POINTER,
                WorkspaceResumeDecider.decide(ID, other, true));
    }

    @Test
    public void emptyRootStaysHome() {
        assertEquals(WorkspaceResumeDecider.Action.STAY_HOME,
                WorkspaceResumeDecider.decide(ID, record(null, WorkspaceStatus.READY), true));
        assertEquals(WorkspaceResumeDecider.Action.STAY_HOME,
                WorkspaceResumeDecider.decide(ID, record("", WorkspaceStatus.READY), true));
    }

    @Test
    public void nonReadyWorkspacesStayHome() {
        for (WorkspaceStatus status : new WorkspaceStatus[]{
                WorkspaceStatus.MISSING, WorkspaceStatus.OFFLINE,
                WorkspaceStatus.UNVERIFIED, WorkspaceStatus.INVALID,
                WorkspaceStatus.RECOVERABLE, WorkspaceStatus.STORAGE_UNAVAILABLE}) {
            assertEquals("status " + status + " must not auto-open",
                    WorkspaceResumeDecider.Action.STAY_HOME,
                    WorkspaceResumeDecider.decide(ID, record(ROOT, status), true));
        }
    }

    @Test
    public void readyWorkspaceResumesOnlyWithAccessibleFolder() {
        WorkspaceRecord ready = record(ROOT, WorkspaceStatus.READY);

        assertEquals(WorkspaceResumeDecider.Action.RESUME,
                WorkspaceResumeDecider.decide(ID, ready, true));
        assertEquals(WorkspaceResumeDecider.Action.STAY_HOME,
                WorkspaceResumeDecider.decide(ID, ready, false));
    }

    private static WorkspaceRecord record(String root, WorkspaceStatus status) {
        return new WorkspaceRecord(1, ID, "Demo", null, "Website", root,
                0L, 0L, 0L, 0L, Collections.emptyMap(), Collections.emptyMap(),
                null, null, status);
    }
}
