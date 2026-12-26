package com.nexbytex.nxcode.ui.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.ai.context.AiContextAttachment;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;
import com.nexbytex.nxcode.ai.context.ContextReadResult;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AiUiStateTest {

    @Test
    public void emptyDefaults() {
        AiUiState state = AiUiState.empty();
        assertEquals(AiMode.CHAT, state.getMode());
        assertTrue(state.getMessages().isEmpty());
        assertEquals("", state.getInputText());
        assertFalse(state.isGenerating());
        assertNull(state.getErrorMessage());
        assertEquals(AgentStatus.IDLE, state.getAgentStatus());
        assertNull(state.getAgentTaskTitle());
        assertTrue(state.getAgentActivities().isEmpty());
        assertNull(state.getConfirmation());
        assertNull(state.getAgentCommand());
        assertTrue(state.getContextChips().isEmpty());
        assertFalse(state.isAttachmentBusy());
    }

    @Test
    public void attachmentBusySurvivesUnrelatedUpdatesAndClearsExplicitly() {
        AiUiState busy = AiUiState.empty().toBuilder()
                .setAttachmentBusy(true)
                .build();

        assertTrue(busy.isAttachmentBusy());
        assertTrue("an input update must not cancel a running read",
                busy.toBuilder().setInputText("hello").build().isAttachmentBusy());
        assertFalse(busy.toBuilder().setAttachmentBusy(false).build().isAttachmentBusy());
    }

    @Test
    public void builderRoundTripKeepsUnrelatedFields() {
        ChatMessage message = ChatMessage.user(1L, "hello");
        AiUiState state = AiUiState.empty().toBuilder()
                .setMode(AiMode.AGENT)
                .addMessage(message)
                .setContextChips(Arrays.asList("My Website"))
                .setAgentStatus(AgentStatus.RUNNING)
                .build();

        AiUiState switched = state.toBuilder().setMode(AiMode.CHAT).build();

        assertEquals(AiMode.CHAT, switched.getMode());
        assertEquals(1, switched.getMessages().size());
        assertEquals("hello", switched.getMessages().get(0).getText());
        assertEquals(Collections.singletonList("My Website"), switched.getContextChips());
        assertEquals(AgentStatus.RUNNING, switched.getAgentStatus());
    }

    @Test
    public void statesAreIndependentSnapshots() {
        AiUiState.Builder builder = AiUiState.empty().toBuilder();
        AiUiState first = builder.addMessage(ChatMessage.user(1L, "one")).build();
        AiUiState second = builder.addMessage(ChatMessage.user(2L, "two")).build();

        assertEquals(1, first.getMessages().size());
        assertEquals(2, second.getMessages().size());
    }

    @Test
    public void immutableListsAreReturned() {
        AiUiState state = AiUiState.empty().toBuilder()
                .setMessages(Collections.singletonList(ChatMessage.user(1L, "x")))
                .setAgentActivities(Collections.singletonList(new AgentActivity(
                        AgentActivity.Type.STARTED, "Started", null,
                        AgentActivity.Status.DONE, 1L)))
                .setContextChips(Collections.singletonList("chip"))
                .build();
        try {
            state.getMessages().add(ChatMessage.user(2L, "y"));
            fail("messages must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
        try {
            state.getAgentActivities().clear();
            fail("activities must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
        try {
            state.getContextChips().clear();
            fail("context chips must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
    }

    @Test
    public void hasConversationTracksMessagesAndGenerating() {
        assertFalse(AiUiState.empty().hasConversation());
        assertTrue(AiUiState.empty().toBuilder()
                .addMessage(ChatMessage.user(1L, "hi")).build().hasConversation());
        assertTrue(AiUiState.empty().toBuilder().setGenerating(true).build().hasConversation());
    }

    @Test
    public void agentActiveTracksEverySignal() {
        assertFalse(AiUiState.empty().isAgentActive());
        assertTrue(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.RUNNING).build().isAgentActive());
        assertTrue(AiUiState.empty().toBuilder()
                .addAgentActivity(new AgentActivity(
                        AgentActivity.Type.INSPECTING, "Inspecting", null,
                        AgentActivity.Status.DONE, 1L))
                .build().isAgentActive());
        assertTrue(AiUiState.empty().toBuilder()
                .setConfirmation(new AgentConfirmation("a.java",
                        Collections.singletonList("+ line"), 1L))
                .build().isAgentActive());
        assertTrue(AiUiState.empty().toBuilder()
                .setAgentCommand("./gradlew test").build().isAgentActive());
        assertTrue(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.STOPPED).build().isAgentActive());
    }

    @Test
    public void stopVisibleOnlyWhileTaskInFlight() {
        assertFalse(AiUiState.empty().isStopVisible());
        assertTrue(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.RUNNING).build().isStopVisible());
        assertTrue(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.WAITING_CONFIRMATION).build().isStopVisible());
        assertFalse(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.STOPPED).build().isStopVisible());
        assertFalse(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.COMPLETED).build().isStopVisible());
        assertFalse(AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.FAILED).build().isStopVisible());
    }

    @Test
    public void runningToolBlocksFurtherToolsAndSubmissions() {
        AiUiState completed = AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.COMPLETED)
                .build();
        assertTrue(completed.areAgentToolsEnabled());
        assertFalse(completed.isAgentBusy());

        AiUiState running = completed.toBuilder().setAgentToolRunning(true).build();
        assertFalse(running.areAgentToolsEnabled());
        assertTrue(running.isAgentBusy());
        // A running tool is a quick local read, not a task the Stop button owns.
        assertFalse(running.isStopVisible());
    }

    @Test
    public void pendingApprovalDisablesToolsUntilDecided() {
        AgentApproval approval = new AgentApproval(7L, "agent.read_workspace_file",
                "Read workspace file", "Main.java",
                Collections.singletonList("workspace.read"), "reason", 1L);
        AiUiState waiting = AiUiState.empty().toBuilder()
                .setAgentStatus(AgentStatus.WAITING_CONFIRMATION)
                .setAgentApproval(approval)
                .build();

        assertFalse(waiting.areAgentToolsEnabled());
        assertTrue(waiting.isAgentBusy());
        assertTrue(waiting.isStopVisible());
        assertEquals(7L, waiting.getAgentApproval().getToken());
    }

    @Test
    public void generatingStateDoesNotImplyAssistantOutput() {
        AiUiState waiting = AiUiState.empty().toBuilder()
                .addMessage(ChatMessage.user(1L, "hi"))
                .setGenerating(true)
                .build();

        assertTrue(waiting.isGenerating());
        assertTrue("waiting row replaces the empty state", waiting.hasConversation());
        assertEquals("only the user turn exists while waiting", 1, waiting.getMessages().size());
        assertEquals(ChatMessage.Role.USER, waiting.getMessages().get(0).getRole());
        assertEquals("", ChatMessage.generating().getText());
        assertEquals(ChatMessage.Role.GENERATING, ChatMessage.generating().getRole());

        AiUiState streaming = waiting.toBuilder()
                .addMessage(ChatMessage.assistant(2L, "Hello", null))
                .build();
        assertEquals(2, streaming.getMessages().size());
        assertEquals("Hello", streaming.getMessages().get(1).getText());
        assertEquals(ChatMessage.Role.ASSISTANT, streaming.getMessages().get(1).getRole());
    }

    @Test
    public void errorMessageIsOptional() {
        AiUiState state = AiUiState.empty().toBuilder()
                .setErrorMessage("AI provider not connected.").build();
        assertEquals("AI provider not connected.", state.getErrorMessage());
        assertNull(state.toBuilder().setErrorMessage(null).build().getErrorMessage());
    }

    @Test
    public void attachmentsAreCopiedAndExposedAsImmutableSnapshots() {
        AiContextAttachment attachment = attachment("editor.open-file:Main.java");

        AiUiState state = AiUiState.empty().toBuilder()
                .setAttachments(Collections.singletonList(attachment))
                .build();

        assertTrue(state.hasAttachments());
        assertEquals(1, state.getAttachments().size());
        assertEquals("editor.open-file:Main.java", state.getAttachments().get(0).getId());
        try {
            state.getAttachments().clear();
            fail("attachments must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
        assertFalse("empty state has none", AiUiState.empty().hasAttachments());
    }

    @Test
    public void toBuilderKeepsAttachmentsUntilExplicitlyReplaced() {
        AiContextAttachment attachment = attachment("terminal.output:bash");
        AiUiState state = AiUiState.empty().toBuilder()
                .setAttachments(Collections.singletonList(attachment))
                .build();

        AiUiState copied = state.toBuilder().setGenerating(true).build();
        AiUiState cleared = state.toBuilder().setAttachments(Collections.emptyList()).build();

        assertEquals(1, copied.getAttachments().size());
        assertFalse(cleared.hasAttachments());
    }

    private static AiContextAttachment attachment(String id) {
        AssemblableContextSource source = new AssemblableContextSource() {
            @Override
            public String getWorkspaceId() {
                return "ws-1";
            }

            @Override
            public ContextReadResult readContent() {
                return ContextReadResult.ok("body");
            }

            @Override
            public String getId() {
                return id;
            }

            @Override
            public AiContextKind getKind() {
                return AiContextKind.EDITOR;
            }

            @Override
            public String getDescription() {
                return "Test source";
            }
        };
        return new AiContextAttachment(AiContextAttachment.Kind.OPEN_FILE,
                "Main.java", source);
    }
}
