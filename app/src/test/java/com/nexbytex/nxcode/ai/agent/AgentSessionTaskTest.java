package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.AgentProvider;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.CountingTool;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.FakeContextSource;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.Harness;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.ManualExecutor;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Task lifecycle: success, failure, cancellation, timeout, bounds, cleanup. */
public class AgentSessionTaskTest {

    @Test
    public void successfulTaskDeliversOrderedUpdatesAndCompletes() {
        AgentProvider provider = AgentProvider.streaming("fake", "Hello", "Hel", "lo");
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        try {
            AgentTask task = h.session.submitTask("greet", null, null, h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            assertNull(task.getLastError());
            assertEquals(1, task.getIterations());
            assertEquals(Arrays.asList(AgentState.RUNNING, AgentState.COMPLETED),
                    h.listener.states());
            assertEquals(2, h.listener.countKind(AgentUpdate.Kind.TEXT_DELTA));
            assertEquals("Hel",
                    h.listener.ofKind(AgentUpdate.Kind.TEXT_DELTA).get(0).getText());
            assertEquals("lo",
                    h.listener.ofKind(AgentUpdate.Kind.TEXT_DELTA).get(1).getText());
            assertEquals(AgentUpdate.Kind.STATE_CHANGED, h.listener.last().getKind());
            assertEquals(1, provider.executions);
            assertEquals(AgentState.IDLE, h.session.getState());
            assertNull(h.session.getActiveTask());
        } finally {
            h.close();
        }
    }

    @Test
    public void assistantReplyRecordedInConversation() {
        Harness h = new Harness(AgentProvider.responding("fake", "the answer"),
                AgentConfig.defaults());
        try {
            h.session.submitTask("question", null, null, h.listener);

            List<AiMessage> conversation = h.session.getConversation();
            assertEquals(1, conversation.size());
            assertEquals(AiRole.ASSISTANT, conversation.get(0).getRole());
            assertEquals("the answer", conversation.get(0).getContent());
        } finally {
            h.close();
        }
    }

    @Test
    public void secondTurnReceivesPriorConversation() {
        Harness h = new Harness(AgentProvider.responding("fake", "reply"),
                AgentConfig.defaults());
        try {
            h.session.submitTask("first", null, null, h.listener);
            h.session.submitTask("second", null, null, h.listener);

            assertEquals(2, h.provider.requests.size());
            // Turn 2 request: prior assistant reply + the fresh user message.
            List<AiMessage> second = h.provider.requests.get(1).getMessages();
            assertEquals(2, second.size());
            assertEquals(AiRole.ASSISTANT, second.get(0).getRole());
            assertEquals("reply", second.get(0).getContent());
            assertEquals(AiRole.USER, second.get(1).getRole());
            assertEquals("second", second.get(1).getContent());
        } finally {
            h.close();
        }
    }

    @Test
    public void providerFailureFailsTaskWithSanitizedError() {
        AgentProvider provider = AgentProvider.failing("fake",
                AiError.of(AiErrorCode.EXECUTION_FAILED, "provider exploded sk-abcdef123456"));
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);

            assertEquals(AgentState.FAILED, task.getState());
            AiError error = task.getLastError();
            assertNotNull(error);
            assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
            assertFalse(error.getMessage().contains("abcdef123456"));
            assertTrue(error.getMessage().contains("provider exploded"));
            assertEquals(AgentState.FAILED, h.listener.lastState());
        } finally {
            h.close();
        }
    }

    @Test
    public void providerInvalidRequestKeepsItsReasonAndReleasesTheSession() {
        AgentProvider provider = AgentProvider.failing("fake",
                AiError.of(AiErrorCode.INVALID_REQUEST,
                        "Gemini rejected the request (HTTP 400): model parameter is invalid"));
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        try {
            AgentTask first = h.session.submitTask("go", null, null, h.listener);

            assertEquals(AgentState.FAILED, first.getState());
            assertEquals(AiErrorCode.INVALID_REQUEST, first.getLastError().getCode());
            assertTrue(first.getLastError().getMessage().contains("model parameter is invalid"));
            assertEquals(AgentState.IDLE, h.session.getState());

            // A failed turn must not leave the session permanently busy.
            AgentTask second = h.session.submitTask("retry", null, null, h.listener);
            assertEquals(AgentState.FAILED, second.getState());
            assertEquals(AiErrorCode.INVALID_REQUEST, second.getLastError().getCode());
            assertEquals(2, provider.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void crashingProviderFailsTaskWithoutLeakingSecrets() {
        AgentProvider provider = AgentProvider.crashing("fake",
                new IllegalStateException("boom sk-abcdef123456"));
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);

            assertEquals(AgentState.FAILED, task.getState());
            AiError error = task.getLastError();
            assertNotNull(error);
            assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
            assertFalse(error.getMessage().contains("abcdef123456"));
            String detail = error.getDetail();
            assertTrue(detail == null || !detail.contains("abcdef123456"));
        } finally {
            h.close();
        }
    }

    @Test
    public void unknownProviderFailsWithProviderNotFound() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "ghost",
                AgentConfig.defaults(), null, null, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);

            assertEquals(AgentState.FAILED, task.getState());
            assertEquals(AiErrorCode.PROVIDER_NOT_FOUND, task.getLastError().getCode());
            assertEquals(0, h.provider.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void unavailableProviderFailsWithProviderUnavailable() {
        AgentProvider provider = AgentProvider.responding("fake", "ok");
        provider.setAvailable(false);
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);

            assertEquals(AgentState.FAILED, task.getState());
            assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, task.getLastError().getCode());
            assertEquals(0, provider.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void blankTaskTextFailsInvalidRequestWithoutCallingProvider() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        try {
            AgentTask task = h.session.submitTask("   ", null, null, h.listener);

            assertEquals(AgentState.FAILED, task.getState());
            assertEquals(AiErrorCode.INVALID_REQUEST, task.getLastError().getCode());
            assertEquals(Arrays.asList(AgentState.RUNNING, AgentState.FAILED),
                    h.listener.states());
            assertEquals(0, h.provider.executions);
        } finally {
            h.close();
        }
    }

    @Test
    public void secondTaskWhileRunningIsRejected() {
        ManualExecutor worker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), null, worker, null);
        try {
            AgentTask first = h.session.submitTask("a", null, null, h.listener);
            assertEquals(AgentState.RUNNING, h.session.getState());
            assertEquals(first, h.session.getActiveTask());
            try {
                h.session.submitTask("b", null, null, h.listener);
                fail("expected IllegalStateException for a concurrent task");
            } catch (IllegalStateException expected) {
                // one task at a time
            }
            worker.runAll();
            assertEquals(AgentState.COMPLETED, first.getState());
            // The finished task releases the slot for the next one.
            AgentTask second = h.session.submitTask("b", null, null, h.listener);
            worker.runAll();
            assertEquals(AgentState.COMPLETED, second.getState());
        } finally {
            h.close();
        }
    }

    @Test
    public void submitAfterCloseIsRejected() {
        ManualExecutor worker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), null, worker, null);
        h.session.close();
        try {
            h.session.submitTask("a", null, null, h.listener);
            fail("expected IllegalStateException after close");
        } catch (IllegalStateException expected) {
            // shut down
        }
    }

    @Test
    public void cancelBeforeWorkerRunsEndsCancelledWithoutProviderCall() {
        ManualExecutor worker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), null, worker, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);
            assertEquals(AgentState.RUNNING, task.getState());

            h.session.cancel();
            worker.runAll();

            assertEquals(AgentState.CANCELLED, task.getState());
            assertNull(task.getLastError());
            assertEquals(0, h.provider.executions);
            assertEquals(AgentState.CANCELLED, h.listener.lastState());
        } finally {
            h.close();
        }
    }

    @Test(timeout = 15000)
    public void cancelDuringRunningOperationEndsCancelled() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // A well-behaved blocking provider: waits mid-operation, then honours
        // the executor's cancellation token (as real providers must).
        AgentProvider provider = new AgentProvider("fake",
                (request, observer, cancellation) -> {
                    started.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    if (cancellation.isCancelled()) {
                        observer.onFailed(AiError.of(AiErrorCode.CANCELLED, "stopped"));
                    } else {
                        observer.onCompleted("late reply", AiFinishReason.STOP);
                    }
                });
        // Real background AI worker so provider work is genuinely in flight.
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null,
                Executors.newSingleThreadExecutor());
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);
            assertTrue(started.await(10, TimeUnit.SECONDS));

            h.session.cancel();

            assertEquals(AgentState.CANCELLED, task.getState());
            assertNull(task.getLastError());
            assertEquals(AgentState.CANCELLED, h.listener.lastState());
            // The provider finishes later; its outcome is dropped.
            release.countDown();
        } finally {
            release.countDown();
            h.close();
        }
    }

    @Test
    public void cancelIsIdempotentAndKeepsSingleTerminalUpdate() {
        ManualExecutor worker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                AgentConfig.defaults(), null, worker, null);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);
            h.session.cancel();
            h.session.cancel();
            task.cancel();
            worker.runAll();

            assertEquals(AgentState.CANCELLED, task.getState());
            assertEquals(Arrays.asList(AgentState.RUNNING, AgentState.CANCELLED),
                    h.listener.states());
        } finally {
            h.close();
        }
    }

    @Test
    public void timeoutFailsTaskDeterministicallyAndLateWorkIsDropped() {
        ManualExecutor aiWorker = new ManualExecutor();
        Harness h = new Harness(AgentProvider.responding("fake", "late"), "fake",
                AgentConfig.defaults(), null, null, aiWorker);
        try {
            AgentTask task = h.session.submitTask("go", null, null, h.listener);
            assertEquals(AgentState.RUNNING, task.getState());

            assertTrue(h.scheduler.fireNext());

            assertEquals(AgentState.FAILED, task.getState());
            AiError error = task.getLastError();
            assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
            assertEquals("The agent task exceeded its time limit", error.getMessage());
            // The queued provider work runs afterwards and changes nothing.
            aiWorker.runAll();
            assertEquals(Arrays.asList(AgentState.RUNNING, AgentState.FAILED),
                    h.listener.states());
            assertEquals(AgentState.FAILED, h.listener.lastState());
        } finally {
            h.close();
        }
    }

    @Test
    public void timeoutFutureIsCancelledWhenTaskCompletes() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        try {
            h.session.submitTask("go", null, null, h.listener);

            assertEquals(1, h.scheduler.tasks.size());
            assertTrue(h.scheduler.tasks.get(0).cancelled);
            assertEquals(0, h.scheduler.pendingCount());
        } finally {
            h.close();
        }
    }

    @Test
    public void modelTextIsNeverTreatedAsAToolCall() {
        AgentProvider provider = AgentProvider.responding("fake",
                "CALL TOOL agent.read_workspace_file {file: build.gradle}");
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null);
        CountingTool tool = new CountingTool("agent.read_workspace_file",
                AiToolPermission.WORKSPACE_READ);
        h.toolRegistry.register(tool);
        h.policy.grant(AiToolPermission.WORKSPACE_READ);
        try {
            AgentTask task = h.session.submitTask("read the file", null, null, h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            assertEquals(0, tool.executions);
            assertEquals(0, h.listener.countKind(AgentUpdate.Kind.TOOL_RESULT));
            // The text landed verbatim as an assistant message, not a tool call.
            List<AiMessage> conversation = h.session.getConversation();
            assertEquals(1, conversation.size());
            assertEquals("CALL TOOL agent.read_workspace_file {file: build.gradle}",
                    conversation.get(0).getContent());
        } finally {
            h.close();
        }
    }

    @Test
    public void conversationIsTrimmedToConfiguredMaximum() {
        AgentConfig config = AgentConfig.builder().maxConversationMessages(2).build();
        AgentProvider provider = AgentProvider.responding("fake", "r1");
        Harness h = new Harness(provider, "fake", config, null, null, null);
        try {
            h.session.submitTask("one", null, null, h.listener);
            provider.setBehavior((request, observer, cancellation) ->
                    observer.onCompleted("r2", AiFinishReason.STOP));
            h.session.submitTask("two", null, null, h.listener);
            provider.setBehavior((request, observer, cancellation) ->
                    observer.onCompleted("r3", AiFinishReason.STOP));
            h.session.submitTask("three", null, null, h.listener);

            assertEquals(1, h.session.getTrimmedMessageCount());
            List<AiMessage> conversation = h.session.getConversation();
            assertEquals(2, conversation.size());
            assertEquals("r2", conversation.get(0).getContent());
            assertEquals("r3", conversation.get(1).getContent());
        } finally {
            h.close();
        }
    }

    @Test
    public void oversizedUserTaskTextIsCappedInRequest() {
        AgentConfig config = AgentConfig.builder().maxMessageChars(24).build();
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), "fake",
                config, null, null, null);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            big.append('x');
        }
        try {
            h.session.submitTask(big.toString(), null, null, h.listener);

            List<AiMessage> sent = h.provider.requests.get(0).getMessages();
            assertEquals(1, sent.size());
            String content = sent.get(0).getContent();
            assertEquals(24 + "\n… [truncated]".length(), content.length());
            assertTrue(content.endsWith("… [truncated]"));
        } finally {
            h.close();
        }
    }

    @Test
    public void explicitContextIsAttachedToProviderRequest() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        FakeContextSource source = new FakeContextSource("file-1", "ws-1", "line1\nline2");
        try {
            AgentTask task = h.session.submitTask("explain",
                    Collections.singletonList(source), "ws-1", h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            AssembledAiContext context = h.provider.requests.get(0).getContext();
            assertNotNull(context);
            assertTrue(context.hasContent());
            assertFalse(context.isCancelled());
            assertNotNull(task.getAssembledContext());
        } finally {
            h.close();
        }
    }

    @Test
    public void contextFromAnotherWorkspaceIsExcluded() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        FakeContextSource foreign = new FakeContextSource("file-1", "other-ws", "secret");
        try {
            AgentTask task = h.session.submitTask("explain",
                    Collections.singletonList(foreign), "ws-1", h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            AssembledAiContext context = h.provider.requests.get(0).getContext();
            assertNotNull(context);
            assertFalse(context.hasContent());
        } finally {
            h.close();
        }
    }

    @Test
    public void capabilitiesReportHonestUnsupportedModelDrivenTools() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"),
                AgentConfig.defaults());
        try {
            AgentCapabilities capabilities = h.session.getCapabilities();
            assertFalse(capabilities.isModelDrivenToolCallingSupported());
            assertTrue(capabilities.isUserInvokedToolExecutionSupported());
        } finally {
            h.close();
        }
    }

    @Test
    public void clearConversationResetsHistoryAndTrimCounter() {
        Harness h = new Harness(AgentProvider.responding("fake", "reply"),
                AgentConfig.defaults());
        try {
            h.session.submitTask("one", null, null, h.listener);
            h.session.clearConversation();

            assertTrue(h.session.getConversation().isEmpty());
            assertEquals(0, h.session.getTrimmedMessageCount());
            // Still usable afterwards.
            AgentTask task = h.session.submitTask("two", null, null, h.listener);
            assertEquals(AgentState.COMPLETED, task.getState());
            assertEquals(1, h.session.getConversation().size());
        } finally {
            h.close();
        }
    }

    @Test
    public void updateToStringNeverLeaksTextOrOutput() {
        Harness h = new Harness(AgentProvider.streaming("fake", "top secret reply", "top "),
                AgentConfig.defaults());
        try {
            h.session.submitTask("private question", null, null, h.listener);

            for (AgentUpdate update : h.listener.updates) {
                assertFalse(update.toString().contains("top"));
                assertFalse(update.toString().contains("private"));
            }
            // ... while the payload itself is still delivered intact.
            assertEquals("top ",
                    h.listener.ofKind(AgentUpdate.Kind.TEXT_DELTA).get(0).getText());
        } finally {
            h.close();
        }
    }
}
