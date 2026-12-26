package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.AgentProvider;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.CountingTool;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.Harness;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The approval boundary: WAITING_FOR_APPROVAL, first-wins, safe denial. */
public class AgentApprovalTest {

    /** Scriptable approval handler used across the tests. */
    private static final class CapturingHandler implements AgentApprovalHandler {

        final List<AgentApprovalRequest> requests = new CopyOnWriteArrayList<>();
        volatile AgentApprovalDecision decision;
        volatile boolean autoGrant;
        volatile boolean autoDeny;
        volatile boolean throwOnRequest;

        @Override
        public void onApprovalRequest(AgentApprovalRequest request,
                                      AgentApprovalDecision decision) {
            requests.add(request);
            this.decision = decision;
            if (throwOnRequest) {
                throw new IllegalStateException("handler boom");
            }
            if (autoDeny) {
                decision.deny();
            } else if (autoGrant) {
                decision.grant();
            }
        }
    }

    /** The completed task the tools run against (set by {@link #harnessWithTool}). */
    private AgentTask task;

    private Harness harnessWithTool(CapturingHandler handler, CountingTool tool) {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), handler, null, null);
        h.toolRegistry.register(tool);
        task = h.session.submitTask("go", null, null, h.listener);
        return h;
    }

    private List<AiToolResult> toolResults(Harness h) {
        List<AiToolResult> results = new java.util.ArrayList<>();
        for (AgentUpdate update : h.listener.ofKind(AgentUpdate.Kind.TOOL_RESULT)) {
            assertNotNull(update.getToolResult());
            results.add(update.getToolResult());
        }
        return results;
    }

    @Test
    public void approvalRequestSurfacesWaitingStateAndListsMissingPermissions() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            // The handler was asked, but nothing ran and nothing was granted.
            assertEquals(1, handler.requests.size());
            assertEquals(0, tool.executions);
            assertFalse(h.policy.isGranted(AiToolPermission.WORKSPACE_READ));
            AgentApprovalRequest request = handler.requests.get(0);
            assertEquals(task.getId(), request.getTaskId());
            assertEquals("t1", request.getToolId());
            assertTrue(request.getMissingPermissionIds().contains("workspace.read"));
            assertTrue(request.toString().contains("t1"));

            // While pending, the session reports WAITING_FOR_APPROVAL.
            assertTrue(h.listener.states().contains(AgentState.WAITING_FOR_APPROVAL));
            assertTrue(h.listener.countKind(AgentUpdate.Kind.APPROVAL_REQUEST) > 0);
        } finally {
            h.close();
        }
    }

    @Test
    public void grantExecutesToolAndGrantsExactlyTheMissingPermissions() {
        CapturingHandler handler = new CapturingHandler();
        handler.autoGrant = true;
        CountingTool tool = new CountingTool("t1",
                AiToolPermission.WORKSPACE_READ, AiToolPermission.WORKSPACE_DELETE);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            assertEquals(1, tool.executions);
            assertTrue(h.policy.isGranted(AiToolPermission.WORKSPACE_READ));
            assertTrue(h.policy.isGranted(AiToolPermission.WORKSPACE_DELETE));
            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertTrue(results.get(0).isSuccess());
            // States: task run, then the waiting overlay, then back to the task state.
            assertEquals(java.util.Arrays.asList(AgentState.RUNNING, AgentState.COMPLETED,
                    AgentState.WAITING_FOR_APPROVAL, AgentState.COMPLETED),
                    h.listener.states());
            assertEquals(AgentUpdate.Kind.TOOL_RESULT, h.listener.last().getKind());
        } finally {
            h.close();
        }
    }

    @Test
    public void firstDecisionWinsAndLaterCallsAreIgnored() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AgentApprovalDecision decision = handler.decision;
            assertNotNull(decision);
            decision.grant();
            decision.grant();
            decision.deny(); // ignored: grant already decided

            assertEquals(1, tool.executions);
            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertTrue(results.get(0).isSuccess());
        } finally {
            h.close();
        }
    }

    @Test
    public void denyNeverExecutesTheTool() {
        CapturingHandler handler = new CapturingHandler();
        handler.autoDeny = true;
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            assertEquals(0, tool.executions);
            assertFalse(h.policy.isGranted(AiToolPermission.WORKSPACE_READ));
            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertFalse(results.get(0).isSuccess());
            assertEquals(AiErrorCode.PERMISSION_DENIED, results.get(0).getError().getCode());
        } finally {
            h.close();
        }
    }

    @Test
    public void secondApprovalWhileOneIsPendingIsRejected() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertEquals(AiErrorCode.INVALID_REQUEST, results.get(0).getError().getCode());
            assertEquals("Another approval is already waiting for a decision",
                    results.get(0).getError().getMessage());

            // Resolving the first approval still works and runs the tool once.
            handler.decision.grant();
            assertEquals(1, tool.executions);
            results = toolResults(h);
            assertEquals(2, results.size());
            assertTrue(results.get(1).isSuccess());
        } finally {
            h.close();
        }
    }

    @Test
    public void cancelDuringApprovalDeniesWithCancelled() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);
            assertEquals(AgentState.WAITING_FOR_APPROVAL, h.session.getState());

            h.session.cancel();

            assertEquals(0, tool.executions);
            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertEquals(AiErrorCode.CANCELLED, results.get(0).getError().getCode());
            assertEquals("The agent task was cancelled",
                    results.get(0).getError().getMessage());
            // The overlay is cleared; cancel is idempotent on the resolved decision.
            assertEquals(AgentState.IDLE, h.session.getState());
            h.session.cancel();
            assertEquals(1, toolResults(h).size());
        } finally {
            h.close();
        }
    }

    @Test
    public void closeDuringApprovalDeniesSafelyAndRunsNothing() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            h.close();

            assertEquals(0, tool.executions);
            assertFalse(h.policy.isGranted(AiToolPermission.WORKSPACE_READ));
            // The terminal denial update still went out before shutdown completed.
            assertFalse(toolResults(h).isEmpty());
        } finally {
            // already closed
        }
    }

    @Test
    public void throwingHandlerDeniesSafely() {
        CapturingHandler handler = new CapturingHandler();
        handler.throwOnRequest = true;
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            assertEquals(0, tool.executions);
            List<AiToolResult> results = toolResults(h);
            assertEquals(1, results.size());
            assertEquals(AiErrorCode.PERMISSION_DENIED, results.get(0).getError().getCode());
            assertEquals("The approval handler failed to respond",
                    results.get(0).getError().getMessage());
        } finally {
            h.close();
        }
    }

    @Test
    public void approvalRequestToStringNeverLeaksArguments() {
        CapturingHandler handler = new CapturingHandler();
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        Harness h = harnessWithTool(handler, tool);
        try {
            h.session.executeTool(task,
                    new AiToolInvocation("t1",
                            java.util.Collections.singletonMap("file", "secret.txt")),
                    h.listener);

            assertFalse(handler.requests.get(0).toString().contains("secret"));
        } finally {
            h.close();
        }
    }
}
