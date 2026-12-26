package com.nexbytex.nxcode.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Message;
import com.google.ai.edge.litertlm.Role;

import org.junit.Test;

import java.util.Collections;
import java.util.Map;

/**
 * Step 19D: channel content (for reasoning models, the hidden "thought"
 * channel) is never treated as visible output, while ordinary text deltas
 * still are.
 */
public class LiteRtLmMessageTest {

    private static final Map<String, String> THOUGHT =
            Collections.singletonMap("thought", "hidden reasoning");

    @Test
    public void channelOnlyMessageProducesNoVisibleText() {
        Message channelOnly = message(Contents.Companion.of(""), THOUGHT);

        assertEquals("", LiteRtLmRuntime.extractText(channelOnly));
        assertTrue("channel payload is present but not visible",
                !channelOnly.getChannels().isEmpty());
    }

    @Test
    public void textMessageStillProducesVisibleText() {
        Message visible = message(Contents.Companion.of("Hello"), Collections.emptyMap());

        assertEquals("Hello", LiteRtLmRuntime.extractText(visible));
    }

    @Test
    public void channelsDoNotSuppressVisibleText() {
        Message both = message(Contents.Companion.of("Answer"), THOUGHT);

        assertEquals("Answer", LiteRtLmRuntime.extractText(both));
    }

    private static Message message(Contents contents, Map<String, String> channels) {
        return new Message(Role.MODEL, contents, Collections.emptyList(), channels);
    }
}
