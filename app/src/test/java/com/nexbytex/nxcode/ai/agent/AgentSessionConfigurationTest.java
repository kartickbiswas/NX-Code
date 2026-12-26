package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiPerformanceLevel;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.AgentProvider;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.FakeContextSource;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.Harness;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;

import org.junit.Test;

import java.util.Collections;

/**
 * Phase 7 wiring: the agent sends the workspace's resolved model/performance
 * only when the provider declares support, and a pre-assembled context is used
 * as-is instead of being read a second time.
 */
public class AgentSessionConfigurationTest {

    @Test
    public void supportedModelAndPerformanceAreSentWithTheRequest() {
        AgentProvider provider = AgentProvider.responding("fake", "ok");
        provider.setCapabilities(AiProviderCapabilities.builder()
                .streaming(true)
                .systemMessages(true)
                .modelSelection(true)
                .performanceLevels(true)
                .build());
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null,
                "gpt-x", AiPerformanceLevel.DEEP);
        try {
            AgentTask task = h.session.submitTask("go", null, "ws-1", h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            AiRequest request = h.provider.requests.get(0);
            assertEquals("gpt-x", request.getModelId());
            assertEquals(AiPerformanceLevel.DEEP, request.getPerformanceLevel());
        } finally {
            h.close();
        }
    }

    @Test
    public void unsupportedModelAndPerformanceAreNotSent() {
        AgentProvider provider = AgentProvider.responding("fake", "ok");
        // Legacy defaults: no model selection and no performance mapping.
        provider.setCapabilities(AiProviderCapabilities.of(true, true));
        Harness h = new Harness(provider, "fake", AgentConfig.defaults(), null, null, null,
                "ghost-model", AiPerformanceLevel.DEEP);
        try {
            AgentTask task = h.session.submitTask("go", null, "ws-1", h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            AiRequest request = h.provider.requests.get(0);
            assertNull(request.getModelId());
            assertEquals(AiPerformanceLevel.BALANCED, request.getPerformanceLevel());
        } finally {
            h.close();
        }
    }

    @Test
    public void preparedContextIsUsedWithoutReadingSourcesAgain() {
        Harness h = new Harness(AgentProvider.responding("fake", "ok"), AgentConfig.defaults());
        FakeContextSource source = new FakeContextSource("file-1", "ws-1", "line1\nline2");
        try {
            AssembledAiContext prepared = new AiContextAssembler().assemble(
                    Collections.singletonList(source), "ws-1", null);
            assertEquals(1, source.reads);
            assertTrue(prepared.hasContent());

            AgentTask task = h.session.submitPreparedTask("explain", prepared, "ws-1",
                    h.listener);

            assertEquals(AgentState.COMPLETED, task.getState());
            assertEquals(1, source.reads);
            assertSame(prepared, task.getAssembledContext());
            assertSame(prepared, h.provider.requests.get(0).getContext());
        } finally {
            h.close();
        }
    }
}
