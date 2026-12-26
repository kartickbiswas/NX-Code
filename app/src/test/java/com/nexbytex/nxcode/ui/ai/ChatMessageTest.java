package com.nexbytex.nxcode.ui.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ChatMessageTest {

    @Test
    public void userCarriesRoleAndText() {
        ChatMessage message = ChatMessage.user(1L, "Why is my login failing?");
        assertEquals(1L, message.getId());
        assertEquals(ChatMessage.Role.USER, message.getRole());
        assertEquals("Why is my login failing?", message.getText());
        assertFalse(message.hasCode());
        assertFalse(message.isError());
    }

    @Test
    public void assistantCarriesOptionalCode() {
        ChatMessage withCode = ChatMessage.assistant(2L, "Here is the fix",
                "if (user == null) { return; }");
        assertEquals(ChatMessage.Role.ASSISTANT, withCode.getRole());
        assertTrue(withCode.hasCode());
        assertEquals("if (user == null) { return; }", withCode.getCode());

        ChatMessage withoutCode = ChatMessage.assistant(3L, "Plain answer", null);
        assertFalse(withoutCode.hasCode());
    }

    @Test
    public void emptyCodeIsNotConsideredACodeBlock() {
        ChatMessage message = ChatMessage.assistant(4L, "text", "");
        assertFalse(message.hasCode());
    }

    @Test
    public void assistantErrorIsFlagged() {
        ChatMessage message = ChatMessage.assistantError(5L, "Request failed");
        assertTrue(message.isError());
        assertEquals(ChatMessage.Role.ASSISTANT, message.getRole());
    }

    @Test
    public void generatingRowHasFixedIdentity() {
        ChatMessage first = ChatMessage.generating();
        ChatMessage second = ChatMessage.generating();
        assertEquals(ChatMessage.GENERATING_ID, first.getId());
        assertEquals(ChatMessage.Role.GENERATING, first.getRole());
        assertEquals(first, second);
    }

    @Test
    public void equalityUsesAllFields() {
        ChatMessage base = ChatMessage.assistant(10L, "same", "code()");
        ChatMessage same = ChatMessage.assistant(10L, "same", "code()");
        assertEquals(base, same);
        assertEquals(base.hashCode(), same.hashCode());
        assertNotEquals(base, ChatMessage.assistant(11L, "same", "code()"));
        assertNotEquals(base, ChatMessage.assistant(10L, "other", "code()"));
        assertNotEquals(base, ChatMessage.assistant(10L, "same", null));
        assertNotEquals(base, ChatMessage.assistantError(10L, "same"));
    }
}
