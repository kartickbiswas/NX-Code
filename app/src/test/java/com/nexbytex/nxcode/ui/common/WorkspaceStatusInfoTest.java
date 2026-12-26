package com.nexbytex.nxcode.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.junit.Test;

import java.util.Collections;

public class WorkspaceStatusInfoTest {

    @Test
    public void everyStatusHasALabelMessageAndColor() {
        for (WorkspaceStatus status : WorkspaceStatus.values()) {
            assertNotEquals("missing label for " + status, 0,
                    WorkspaceStatusInfo.labelRes(status));
            assertNotEquals("missing message for " + status, 0,
                    WorkspaceStatusInfo.messageRes(status));
            assertNotEquals("missing color for " + status, 0,
                    WorkspaceStatusInfo.colorRes(status));
        }
    }

    @Test
    public void onlyReadyIsPresentedAsHealthy() {
        for (WorkspaceStatus status : WorkspaceStatus.values()) {
            if (status == WorkspaceStatus.READY) {
                assertEquals(R.color.nx_success, WorkspaceStatusInfo.colorRes(status));
                assertEquals(0, WorkspaceStatusInfo.hintRes(status));
                assertEquals(WorkspaceStatusInfo.Action.NONE,
                        WorkspaceStatusInfo.primaryAction(status));
                assertEquals(WorkspaceStatusInfo.Action.NONE,
                        WorkspaceStatusInfo.secondaryAction(status));
            } else {
                assertNotEquals("missing recovery hint for " + status, 0,
                        WorkspaceStatusInfo.hintRes(status));
                assertNotEquals("no recovery action for " + status,
                        WorkspaceStatusInfo.Action.NONE,
                        WorkspaceStatusInfo.primaryAction(status));
            }
        }
    }

    @Test
    public void missingAndOfflineStatesOfferReconnectBeforeRetry() {
        for (WorkspaceStatus status : new WorkspaceStatus[]{
                WorkspaceStatus.MISSING, WorkspaceStatus.RECOVERABLE,
                WorkspaceStatus.OFFLINE, WorkspaceStatus.STORAGE_UNAVAILABLE,
                WorkspaceStatus.NEEDS_ATTENTION}) {
            assertEquals(WorkspaceStatusInfo.Action.LOCATE_FOLDER,
                    WorkspaceStatusInfo.primaryAction(status));
            assertEquals(WorkspaceStatusInfo.Action.RETRY_VERIFICATION,
                    WorkspaceStatusInfo.secondaryAction(status));
        }
    }

    @Test
    public void unverifiedAndInvalidStatesLeadWithTheirRepairAction() {
        assertEquals(WorkspaceStatusInfo.Action.RETRY_VERIFICATION,
                WorkspaceStatusInfo.primaryAction(WorkspaceStatus.UNVERIFIED));
        assertEquals(WorkspaceStatusInfo.Action.LOCATE_FOLDER,
                WorkspaceStatusInfo.secondaryAction(WorkspaceStatus.UNVERIFIED));

        assertEquals(WorkspaceStatusInfo.Action.REPAIR_METADATA,
                WorkspaceStatusInfo.primaryAction(WorkspaceStatus.INVALID));
        assertEquals(WorkspaceStatusInfo.Action.LOCATE_FOLDER,
                WorkspaceStatusInfo.secondaryAction(WorkspaceStatus.INVALID));
    }

    @Test
    public void recoveryActionsHaveVisibleLabels() {
        for (WorkspaceStatusInfo.Action action : WorkspaceStatusInfo.Action.values()) {
            if (action == WorkspaceStatusInfo.Action.NONE) {
                assertEquals(0, WorkspaceStatusInfo.actionLabelRes(action));
            } else {
                assertNotEquals("missing label for " + action, 0,
                        WorkspaceStatusInfo.actionLabelRes(action));
            }
        }
    }

    @Test
    public void fileDeletionRequiresAReadyFolder() {
        assertTrue(WorkspaceStatusInfo.canDeleteFiles(
                record(WorkspaceStatus.READY, "content://nx.test/tree/ready")));
        assertFalse(WorkspaceStatusInfo.canDeleteFiles(
                record(WorkspaceStatus.READY, null)));
        assertFalse(WorkspaceStatusInfo.canDeleteFiles(
                record(WorkspaceStatus.READY, "")));
        assertFalse(WorkspaceStatusInfo.canDeleteFiles(
                record(WorkspaceStatus.MISSING, "content://nx.test/tree/missing")));
        assertFalse(WorkspaceStatusInfo.canDeleteFiles(
                record(WorkspaceStatus.RECOVERABLE, "content://nx.test/tree/locked")));
        assertFalse(WorkspaceStatusInfo.canDeleteFiles(null));
    }

    private static WorkspaceRecord record(WorkspaceStatus status, String rootUri) {
        return new WorkspaceRecord(1, "ws-1", "Project", null,
                WorkspaceRecord.TYPE_WEBSITE, rootUri, 1L, 2L, 3L, 4L,
                Collections.emptyMap(), Collections.emptyMap(), null, null, status);
    }
}
