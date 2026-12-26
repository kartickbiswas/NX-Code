package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.AgentProvider;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.CountingTool;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.Harness;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.ManualExecutor;

import org.junit.Test;

import java.util.Collections;
import java.util.Map;

/** User-invoked tool execution: budgets, permission gates, structured results. */
public class AgentSessionToolTest {

    private static AgentTask completedTask(Harness h) {
        return h.session.submitTask("go", null, null, h.listener);
    }

    @Test
    public void toolWithoutCompletedTaskIsRejected() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1");
        h.toolRegistry.register(tool);
        try {
            // A task that was never submitted stays IDLE — tools must refuse it.
            AgentTask task = new AgentTask();

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
            assertEquals("Tools can run only after a completed task",
                    result.getError().getMessage());
            assertEquals(0, tool.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void toolWhileTaskRunningIsRejected() {
        // Manual AI worker: the provider turn stays in flight, so the task
        // is genuinely RUNNING when the tool call arrives.
        ManualExecutor aiWorker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), null, null, aiWorker);
        CountingTool tool = new CountingTool("t1");
        h.toolRegistry.register(tool);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);
            assertEquals(AgentState.RUNNING, task.getState());

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
            assertEquals(0, tool.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void grantedToolExecutesAndIsRecordedInConversation() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        h.toolRegistry.register(tool);
        h.policy.grant(AiToolPermission.WORKSPACE_READ);
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task,
                    new AiToolInvocation("t1", Collections.singletonMap("file", "a.txt")),
                    h.listener);

            AiToolResult result = lastToolResult(h);
            assertTrue(result.isSuccess());
            assertEquals(1, tool.executions);
            assertEquals("a.txt", tool.lastInvocation.getArgument("file"));
            assertEquals(1, task.getToolCalls());
            // The outcome is fed back into the bounded conversation.
            AiMessage last = lastMessage(h);
            assertEquals(AiRole.TOOL, last.getRole());
            assertTrue(last.getContent().contains("Tool \"t1\" result:"));
        } finally {
            h.close();
        }
    }

    @Test
    public void deniedPermissionNeverExecutesTheTool() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1", AiToolPermission.WORKSPACE_READ);
        h.toolRegistry.register(tool);
        // No handler and no grant: deny by default.
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.PERMISSION_DENIED, result.getError().getCode());
            assertEquals(0, tool.executions);
            assertFalse(h.policy.isGranted(AiToolPermission.WORKSPACE_READ));
            // Early policy denials never reach the runner, so nothing is fed
            // into the conversation — the TOOL_RESULT update carries it.
            assertEquals(1, h.session.getConversation().size());
        } finally {
            h.close();
        }
    }

    @Test
    public void unknownToolReportsToolNotFound() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("nope"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.TOOL_NOT_FOUND, result.getError().getCode());
        } finally {
            h.close();
        }
    }

    @Test
    public void crashingToolIsSanitized() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1");
        tool.crash = new IllegalStateException("leak sk-abcdef123456");
        h.toolRegistry.register(tool);
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.EXECUTION_FAILED, result.getError().getCode());
            assertFalse(result.getError().getMessage().contains("abcdef123456"));
            assertEquals(1, tool.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void toolCallBudgetIsEnforced() {
        AgentConfig config = AgentConfig.builder().maxToolCallsPerTask(1).build();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                config, null, null, null);
        CountingTool tool = new CountingTool("t1");
        h.toolRegistry.register(tool);
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);
            assertTrue(lastToolResult(h).isSuccess());

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult second = lastToolResult(h);
            assertFalse(second.isSuccess());
            assertEquals(AiErrorCode.INVALID_REQUEST, second.getError().getCode());
            assertEquals("This task's tool-call budget is exhausted",
                    second.getError().getMessage());
            assertEquals(1, tool.executions);
            assertEquals(1, task.getToolCalls());
        } finally {
            h.close();
        }
    }

    @Test
    public void toolFailureResultIsRecordedAsFailedConversationEntry() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1");
        tool.forcedResult = AiToolResult.failure(
                com.nexbytex.nxcode.ai.AiError.of(AiErrorCode.TOOL_UNAVAILABLE, "not ready"));
        h.toolRegistry.register(tool);
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
            AiMessage last = lastMessage(h);
            assertEquals(AiRole.TOOL, last.getRole());
            assertTrue(last.getContent().contains("Tool \"t1\" failed: not ready"));
        } finally {
            h.close();
        }
    }

    @Test
    public void unavailableToolReportsToolUnavailable() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1");
        tool.setAvailable(false);
        h.toolRegistry.register(tool);
        try {
            AgentTask task = completedTask(h);

            h.session.executeTool(task, AiToolInvocation.of("t1"), h.listener);

            AiToolResult result = lastToolResult(h);
            assertFalse(result.isSuccess());
            assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
            assertEquals(0, tool.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void argumentMapIsPassedThroughToTheTool() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        CountingTool tool = new CountingTool("t1");
        h.toolRegistry.register(tool);
        try {
            AgentTask task = completedTask(h);
            Map<String, String> args = new java.util.LinkedHashMap<>();
            args.put("file", "Main.java");
            args.put("mode", "read");

            h.session.executeTool(task, new AiToolInvocation("t1", args), h.listener);

            assertTrue(lastToolResult(h).isSuccess());
            assertEquals("Main.java", tool.lastInvocation.getArgument("file"));
            assertEquals("read", tool.lastInvocation.getArgument("mode"));
            assertEquals(2, tool.lastInvocation.getArguments().size());
        } finally {
            h.close();
        }
    }

    // -------------------------------------------------------------- helpers

    private static AiToolResult lastToolResult(Harness h) {
        int count = h.listener.countKind(AgentUpdate.Kind.TOOL_RESULT);
        assertTrue("expected at least one TOOL_RESULT update", count > 0);
        AgentUpdate last = h.listener.ofKind(AgentUpdate.Kind.TOOL_RESULT).get(count - 1);
        assertNotNull(last.getToolResult());
        return last.getToolResult();
    }

    private static AiMessage lastMessage(Harness h) {
        java.util.List<AiMessage> conversation = h.session.getConversation();
        assertFalse(conversation.isEmpty());
        return conversation.get(conversation.size() - 1);
    }
}
