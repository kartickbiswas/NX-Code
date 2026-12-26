package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Contract validation for requests, messages, stream events and cancellation. */
public class AiRequestTest {

    @Test
    public void builderRejectsBlankProviderId() {
        try {
            AiRequest.builder("   ").addUser("hi").build();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("providerId"));
        }
    }

    @Test
    public void builderRejectsEmptyMessages() {
        try {
            AiRequest.builder("local.fake").build();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("message"));
        }
    }

    @Test
    public void builderRejectsOutOfRangeSamplingParameters() {
        try {
            AiRequest.builder("p").addUser("x").temperature(-0.1);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            AiRequest.builder("p").addUser("x").maxTokens(0);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        // Boundaries are valid.
        AiRequest request = AiRequest.builder("p").addUser("x")
                .temperature(0.0).maxTokens(1).build();
        assertEquals(0.0, request.getTemperature(), 0.0);
        assertEquals(Integer.valueOf(1), request.getMaxTokens());
    }

    @Test
    public void providerIdIsTrimmedAndIdsAreUnique() {
        AiRequest first = AiRequest.builder("  local.fake  ").addUser("a").build();
        AiRequest second = AiRequest.builder("local.fake").addUser("b").build();
        assertEquals("local.fake", first.getProviderId());
        assertTrue(first.getId().startsWith("req-"));
        assertNotEquals(first.getId(), second.getId());
    }

    @Test
    public void messagesViewIsImmutable() {
        AiRequest request = AiRequest.builder("p").addUser("hi").build();
        assertEquals(1, request.getMessages().size());
        try {
            request.getMessages().add(AiMessage.system("sneaky"));
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    @Test
    public void messageFactoriesSetRoleAndHandleNullContent() {
        assertEquals(AiRole.SYSTEM, AiMessage.system("rules").getRole());
        assertEquals(AiRole.USER, AiMessage.user("hi").getRole());
        assertEquals(AiRole.ASSISTANT, AiMessage.assistant("hello").getRole());
        assertEquals("", AiMessage.user(null).getContent());
        assertEquals("hello", AiMessage.of(AiRole.TOOL, "hello").getContent());
    }

    @Test
    public void messageToStringTruncatesLongContent() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            longText.append('x');
        }
        String shown = AiMessage.user(longText.toString()).toString();
        assertTrue("truncated output", shown.length() < 200);
        assertTrue(shown.contains("…"));
    }

    @Test
    public void streamEventFactoriesValidateArguments() {
        try {
            AiStreamEvent.textDelta(null);
            fail("expected NullPointerException");
        } catch (NullPointerException expected) {
            // expected
        }
        try {
            AiStreamEvent.completed(null);
            fail("expected NullPointerException");
        } catch (NullPointerException expected) {
            // expected
        }
        try {
            AiStreamEvent.failed(null);
            fail("expected NullPointerException");
        } catch (NullPointerException expected) {
            // expected
        }
    }

    @Test
    public void streamEventGettersAreKindSpecific() {
        AiStreamEvent started = AiStreamEvent.started();
        assertEquals(AiStreamEvent.Kind.STARTED, started.getKind());
        assertNull(started.getText());
        assertNull(started.getResponse());
        assertNull(started.getError());

        AiStreamEvent delta = AiStreamEvent.textDelta("chunk");
        assertEquals("chunk", delta.getText());
        assertNull(delta.getResponse());
        assertNull(delta.getError());

        AiError error = AiError.of(AiErrorCode.EXECUTION_FAILED, "boom");
        AiStreamEvent failed = AiStreamEvent.failed(error);
        assertEquals(error, failed.getError());
        assertNull(failed.getText());

        assertEquals(AiStreamEvent.Kind.CANCELLED, AiStreamEvent.cancelled().getKind());
    }

    @Test
    public void requestStateTerminalFlags() {
        assertFalse(AiRequestState.IDLE.isTerminal());
        assertFalse(AiRequestState.RUNNING.isTerminal());
        assertTrue(AiRequestState.COMPLETED.isTerminal());
        assertTrue(AiRequestState.CANCELLED.isTerminal());
        assertTrue(AiRequestState.FAILED.isTerminal());
    }

    @Test
    public void cancellationTokenIsIdempotent() {
        AiCancellationToken token = new AiCancellationToken();
        assertFalse(token.isCancelled());
        token.cancel();
        assertTrue(token.isCancelled());
        token.cancel();
        assertTrue(token.isCancelled());
        assertTrue(token.toString().contains("cancelled=true"));
    }

    @Test
    public void responseToStringDoesNotLeakText() {
        AiResponse response = new AiResponse("req-1", "p", "sensitive answer", AiFinishReason.STOP);
        assertEquals("req-1", response.getRequestId());
        assertFalse(response.toString().contains("sensitive answer"));
        assertTrue(response.toString().contains("textLength=16"));
        assertNotNull(response.getFinishReason());
    }

    @Test
    public void requestExposesOptionalParametersAsNullWhenUnset() {
        AiRequest request = AiRequest.builder("p").addUser("hi").build();
        assertNull(request.getTemperature());
        assertNull(request.getMaxTokens());
        List<AiMessage> copy = new ArrayList<>(request.getMessages());
        assertEquals(copy.size(), request.getMessages().size());
    }

    // --------------------------------------------------- Step 9: context field

    @Test
    public void contextIsOptionalAndDefaultsToNull() {
        AiRequest request = AiRequest.builder("p").addUser("hi").build();

        assertNull("existing requests stay context-free", request.getContext());
    }

    @Test
    public void contextRoundTripsThroughBuilderWithoutTouchingMessages() {
        AssembledAiContext context = new AiContextAssembler().assemble(
                Collections.<AssemblableContextSource>emptyList());

        AiRequest request = AiRequest.builder("p")
                .addUser("hi")
                .context(context)
                .build();

        assertSame(context, request.getContext());
        assertEquals(1, request.getMessages().size());
        assertEquals("hi", request.getMessages().get(0).getContent());
    }
}
