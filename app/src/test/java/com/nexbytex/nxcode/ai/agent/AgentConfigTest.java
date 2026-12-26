package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Bounds must default to documented values and fail fast when invalid. */
public class AgentConfigTest {

    @Test
    public void defaultsMatchDocumentedBounds() {
        AgentConfig config = AgentConfig.defaults();
        assertEquals(3, config.getMaxIterationsPerTask());
        assertEquals(8, config.getMaxToolCallsPerTask());
        assertEquals(24, config.getMaxConversationMessages());
        assertEquals(4000, config.getMaxMessageChars());
        assertEquals(4000, config.getMaxToolOutputChars());
        assertEquals(120_000L, config.getTaskTimeoutMs());
    }

    @Test
    public void builderOverridesEveryBound() {
        AgentConfig config = AgentConfig.builder()
                .maxIterationsPerTask(5)
                .maxToolCallsPerTask(2)
                .maxConversationMessages(6)
                .maxMessageChars(128)
                .maxToolOutputChars(64)
                .taskTimeoutMs(5000L)
                .build();
        assertEquals(5, config.getMaxIterationsPerTask());
        assertEquals(2, config.getMaxToolCallsPerTask());
        assertEquals(6, config.getMaxConversationMessages());
        assertEquals(128, config.getMaxMessageChars());
        assertEquals(64, config.getMaxToolOutputChars());
        assertEquals(5000L, config.getTaskTimeoutMs());
    }

    @Test(expected = IllegalArgumentException.class)
    public void nonPositiveIterationsRejected() {
        AgentConfig.builder().maxIterationsPerTask(0).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeToolCallsRejected() {
        AgentConfig.builder().maxToolCallsPerTask(-1).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void tooFewConversationMessagesRejected() {
        AgentConfig.builder().maxConversationMessages(1).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void tinyMessageCharsRejected() {
        AgentConfig.builder().maxMessageChars(8).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void tinyToolOutputCharsRejected() {
        AgentConfig.builder().maxToolOutputChars(8).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void tinyTimeoutRejected() {
        AgentConfig.builder().taskTimeoutMs(10L).build();
    }

    @Test
    public void toStringShowsOnlyBounds() {
        String text = AgentConfig.defaults().toString();
        assertTrue(text.contains("iterations=3"));
        assertTrue(text.contains("toolCalls=8"));
        assertTrue(text.contains("timeoutMs=120000"));
    }
}
