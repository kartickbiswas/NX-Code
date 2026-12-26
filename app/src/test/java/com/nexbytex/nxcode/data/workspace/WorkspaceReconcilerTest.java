package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.Test;

public class WorkspaceReconcilerTest {

    @Test
    public void recordWithoutRootUriIsSkipped() {
        assertNull(WorkspaceReconciler.decide(false, TreeState.MISSING,
                WorkspaceManifest.Status.MALFORMED, false));
    }

    @Test
    public void missingPermissionIsRecoverable() {
        assertEquals(WorkspaceStatus.RECOVERABLE, WorkspaceReconciler.decide(
                true, TreeState.NO_PERMISSION, WorkspaceManifest.Status.OK, true));
    }

    @Test
    public void missingTreeIsMissing() {
        assertEquals(WorkspaceStatus.MISSING, WorkspaceReconciler.decide(
                true, TreeState.MISSING, WorkspaceManifest.Status.OK, true));
    }

    @Test
    public void checkErrorIsUnverified() {
        assertEquals(WorkspaceStatus.UNVERIFIED, WorkspaceReconciler.decide(
                true, TreeState.ERROR, WorkspaceManifest.Status.OK, true));
    }

    @Test
    public void malformedManifestIsInvalid() {
        assertEquals(WorkspaceStatus.INVALID, WorkspaceReconciler.decide(
                true, TreeState.OK, WorkspaceManifest.Status.MALFORMED, false));
    }

    @Test
    public void unsupportedSchemaIsInvalid() {
        assertEquals(WorkspaceStatus.INVALID, WorkspaceReconciler.decide(
                true, TreeState.OK, WorkspaceManifest.Status.UNSUPPORTED_SCHEMA, false));
    }

    @Test
    public void foreignManifestIdIsInvalid() {
        assertEquals(WorkspaceStatus.INVALID, WorkspaceReconciler.decide(
                true, TreeState.OK, WorkspaceManifest.Status.OK, false));
    }

    @Test
    public void accessibleTreeWithValidManifestIsReady() {
        assertEquals(WorkspaceStatus.READY, WorkspaceReconciler.decide(
                true, TreeState.OK, WorkspaceManifest.Status.OK, true));
    }

    @Test
    public void everyDecisionIsNullHasRootOrStatus() {
        TreeState[] states = TreeState.values();
        for (TreeState state : states) {
            WorkspaceStatus status = WorkspaceReconciler.decide(
                    true, state, WorkspaceManifest.Status.OK, true);
            assertNotNull(status);
            assertTrue(status == WorkspaceStatus.READY
                    || status == WorkspaceStatus.MISSING
                    || status == WorkspaceStatus.UNVERIFIED
                    || status == WorkspaceStatus.RECOVERABLE
                    || status == WorkspaceStatus.INVALID);
        }
    }
}
