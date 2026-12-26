package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/** Stable ids, documented budgets and the Balanced fallback. */
public class AiPerformanceLevelTest {

    @Test
    public void exposesStableIdsAndBudgets() {
        assertEquals("fast", AiPerformanceLevel.FAST.getId());
        assertEquals("balanced", AiPerformanceLevel.BALANCED.getId());
        assertEquals("deep", AiPerformanceLevel.DEEP.getId());

        assertEquals(512, AiPerformanceLevel.FAST.getDefaultMaxOutputTokens());
        assertEquals(1536, AiPerformanceLevel.BALANCED.getDefaultMaxOutputTokens());
        assertEquals(4096, AiPerformanceLevel.DEEP.getDefaultMaxOutputTokens());
    }

    @Test
    public void parsesPersistedIdsCaseInsensitivelyAndTrimmed() {
        assertSame(AiPerformanceLevel.FAST, AiPerformanceLevel.parse("fast"));
        assertSame(AiPerformanceLevel.FAST, AiPerformanceLevel.parse("  FAST "));
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse("Balanced"));
        assertSame(AiPerformanceLevel.DEEP, AiPerformanceLevel.parse("deep"));
    }

    @Test
    public void missingOrMalformedValuesFallBackToBalanced() {
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse(null));
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse(""));
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse("   "));
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse("turbo"));
        assertSame(AiPerformanceLevel.BALANCED, AiPerformanceLevel.parse("fast;drop"));
    }
}
