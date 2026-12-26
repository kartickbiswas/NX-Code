package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Workspace AI settings: absent keys mean "inherit", malformed identifiers are
 * dropped, valid ones persist, and applying a config never mutates the base map
 * or copies credential material.
 */
public class WorkspaceAiConfigTest {

    @Test
    public void emptyConfigHasNoOverrides() {
        WorkspaceAiConfig config = WorkspaceAiConfig.empty();

        assertFalse(config.hasProvider());
        assertFalse(config.hasModel());
        assertFalse(config.hasPerformance());
        assertNull(config.getProviderId());
        assertNull(config.getModelId());
        assertSame(AiPerformanceLevel.BALANCED, config.getPerformanceLevel());
    }

    @Test
    public void readsValidValuesFromSettings() {
        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, "openai");
        settings.put(WorkspaceAiConfig.KEY_MODEL, "gpt-4.1-mini");
        settings.put(WorkspaceAiConfig.KEY_PERFORMANCE, "deep");

        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(settings);

        assertEquals("openai", config.getProviderId());
        assertEquals("gpt-4.1-mini", config.getModelId());
        assertSame(AiPerformanceLevel.DEEP, config.getPerformanceLevel());
    }

    @Test
    public void toleratesNullEmptyAndMalformedSettings() {
        assertSame(WorkspaceAiConfig.empty().getProviderId(),
                WorkspaceAiConfig.fromSettings(null).getProviderId());
        assertSame(WorkspaceAiConfig.empty().getProviderId(),
                WorkspaceAiConfig.fromSettings(Collections.emptyMap()).getProviderId());

        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, "   ");
        settings.put(WorkspaceAiConfig.KEY_MODEL, "bad model; rm -rf");
        settings.put(WorkspaceAiConfig.KEY_PERFORMANCE, "turbo");

        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(settings);

        assertFalse("blank provider is not an override", config.hasProvider());
        assertFalse("unsafe model id is dropped", config.hasModel());
        assertFalse("unknown performance is dropped, not guessed", config.hasPerformance());
        assertSame(AiPerformanceLevel.BALANCED, config.getPerformanceLevel());
    }

    @Test
    public void keepsNormalizesProviderAndModelIdentifiers() {
        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, "  gemini  ");
        settings.put(WorkspaceAiConfig.KEY_MODEL, "gemini-2.5-flash");

        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(settings);

        assertEquals("gemini", config.getProviderId());
        assertEquals("gemini-2.5-flash", config.getModelId());
    }

    @Test
    public void rejectsOverlongAndUnsafeIdentifiers() {
        StringBuilder overlong = new StringBuilder();
        for (int i = 0; i < 129; i++) {
            overlong.append('a');
        }
        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, overlong.toString());
        settings.put(WorkspaceAiConfig.KEY_MODEL, "model name\nwith newline");

        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(settings);

        assertNull(config.getProviderId());
        assertNull(config.getModelId());
    }

    @Test
    public void withMethodsAreImmutableAndClearOverrides() {
        WorkspaceAiConfig base = WorkspaceAiConfig.empty()
                .withProvider("openai")
                .withModel("gpt-4.1-mini")
                .withPerformance(AiPerformanceLevel.FAST);

        assertEquals("openai", base.getProviderId());
        assertEquals("gpt-4.1-mini", base.getModelId());
        assertSame(AiPerformanceLevel.FAST, base.getPerformanceLevel());

        WorkspaceAiConfig cleared = base.withProvider(null)
                .withModel(null)
                .withPerformance(null);

        assertFalse(cleared.hasProvider());
        assertFalse(cleared.hasModel());
        assertFalse(cleared.hasPerformance());
        assertTrue("original config is untouched", base.hasProvider());
        assertEquals("gpt-4.1-mini", base.getModelId());
    }

    @Test
    public void applyToPreservesUnrelatedSettingsAndRemovesClearedKeys() {
        Map<String, String> base = new LinkedHashMap<>();
        base.put("theme", "dark");
        base.put(WorkspaceAiConfig.KEY_PROVIDER, "old");
        base.put(WorkspaceAiConfig.KEY_MODEL, "old-model");
        base.put(WorkspaceAiConfig.KEY_PERFORMANCE, "fast");

        Map<String, String> applied = WorkspaceAiConfig.empty()
                .withProvider("gemini")
                .withPerformance(AiPerformanceLevel.DEEP)
                .applyTo(base);

        assertEquals("dark", applied.get("theme"));
        assertEquals("gemini", applied.get(WorkspaceAiConfig.KEY_PROVIDER));
        assertEquals("deep", applied.get(WorkspaceAiConfig.KEY_PERFORMANCE));
        assertFalse("cleared model key is removed", applied.containsKey(WorkspaceAiConfig.KEY_MODEL));

        assertEquals("input map is not modified", "old", base.get(WorkspaceAiConfig.KEY_PROVIDER));
        assertEquals("old-model", base.get(WorkspaceAiConfig.KEY_MODEL));
    }

    @Test
    public void configNeverCarriesCredentialValues() {
        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, "openai");

        WorkspaceAiConfig config = WorkspaceAiConfig.fromSettings(settings);
        Map<String, String> applied = config.applyTo(new HashMap<>());

        assertEquals(1, applied.size());
        assertFalse("no secret keys are introduced", applied.containsKey("ai.apiKey"));
        assertFalse(applied.containsKey("ai.credential"));
        assertFalse(config.toString().toLowerCase().contains("bearer"));
        assertFalse(config.toString().toLowerCase().contains("sk-"));
    }
}
