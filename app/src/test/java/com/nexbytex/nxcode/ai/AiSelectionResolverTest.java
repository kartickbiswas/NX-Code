package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Precedence and honesty of provider/model/performance resolution: workspace
 * choices win, app defaults apply otherwise, and a stale workspace model or
 * provider is reported instead of silently swapped for another provider.
 */
public class AiSelectionResolverTest {

    private static final AiModel SMALL = model("a-small");
    private static final AiModel LARGE = model("a-large");
    private static final AiModel B_SMALL = model("b-small");

    @Test
    public void workspaceChoicesWinOverAppDefaults() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));
        registry.register(new StubProvider("remote.b", true, true,
                Collections.singletonList(B_SMALL), "b-small"));

        WorkspaceAiConfig workspace = WorkspaceAiConfig.empty()
                .withProvider("remote.a")
                .withModel("a-large")
                .withPerformance(AiPerformanceLevel.DEEP);

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, workspace, "remote.b", "b-small", "fast");

        assertEquals("remote.a", selection.getProviderId());
        assertNotNull(selection.getProvider());
        assertEquals("a-large", selection.getModelId());
        assertSame(AiPerformanceLevel.DEEP, selection.getPerformanceLevel());
        assertTrue(selection.isPerformanceSupported());
        assertTrue(selection.isProviderFromWorkspace());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void appDefaultsApplyWhenWorkspaceHasNoConfig() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, null, "remote.a", "a-large", "fast");

        assertEquals("remote.a", selection.getProviderId());
        assertEquals("a-large", selection.getModelId());
        assertSame(AiPerformanceLevel.FAST, selection.getPerformanceLevel());
        assertFalse(selection.isProviderFromWorkspace());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void workspaceProviderIgnoresTheAppModelPreference() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));
        registry.register(new StubProvider("remote.b", true, true,
                Collections.singletonList(B_SMALL), "b-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, WorkspaceAiConfig.empty().withProvider("remote.a"),
                "remote.b", "b-small", "balanced");

        assertEquals("workspace provider starts from its own default",
                "a-small", selection.getModelId());
        assertTrue(selection.isProviderFromWorkspace());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void workspaceModelWithoutProviderAppliesToTheAppProvider() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, WorkspaceAiConfig.empty().withModel("a-large"),
                "remote.a", "a-small", "balanced");

        assertEquals("remote.a", selection.getProviderId());
        assertEquals("a-large", selection.getModelId());
        assertFalse(selection.isProviderFromWorkspace());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void unknownWorkspaceModelIsReportedWithoutSwitchingModels() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry,
                WorkspaceAiConfig.empty().withProvider("remote.a").withModel("ghost"),
                null, null, null);

        assertTrue(selection.hasProblem());
        assertNotNull(selection.getProblem());
        assertTrue(selection.getProblem().contains("ghost"));
        assertNull("no substitute model is chosen", selection.getModelId());
        assertEquals("provider identity is never changed", "remote.a",
                selection.getProviderId());
    }

    @Test
    public void retiredAppDefaultModelIsReportedInsteadOfSilentlyReplaced() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, null, "remote.a", "ghost", "balanced");

        assertTrue("an explicitly saved model is never substituted", selection.hasProblem());
        assertNotNull(selection.getProblem());
        assertTrue(selection.getProblem().contains("ghost"));
        assertNull(selection.getModelId());
        assertEquals("the provider is unchanged", "remote.a", selection.getProviderId());
    }

    @Test
    public void emptyAppModelPreferenceUsesTheProviderDefault() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, null, "remote.a", "", "balanced");

        assertFalse(selection.hasProblem());
        assertEquals("a-small", selection.getModelId());
    }

    @Test
    public void unknownProviderIsAProblemAndNeverFallsBackToAnotherProvider() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, WorkspaceAiConfig.empty().withProvider("ghost"),
                "remote.a", "a-small", "balanced");

        assertTrue(selection.hasProblem());
        assertTrue(selection.getProblem().contains("ghost"));
        assertNull(selection.getProvider());
        assertEquals("ghost", selection.getProviderId());
        assertTrue(selection.isProviderFromWorkspace());
    }

    @Test
    public void noProviderSelectedIsAProblem() {
        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                new AiProviderRegistry(), null, null, null, null);

        assertTrue(selection.hasProblem());
        assertTrue(selection.getProblem().contains("No AI provider"));
        assertEquals("", selection.getProviderId());
    }

    @Test
    public void providerWithoutModelSelectionReportsItsDefaultModel() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("local.fixed", false, false,
                Collections.emptyList(), "fixed-model"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry,
                WorkspaceAiConfig.empty().withProvider("local.fixed").withModel("ignored"),
                null, null, null);

        assertFalse(selection.hasProblem());
        assertNull(selection.getModel());
        assertEquals("fixed-model", selection.getModelId());
        assertFalse(selection.isPerformanceSupported());
    }

    @Test
    public void emptyModelCatalogUsesConfiguredOrDefaultModel() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.c", true, true,
                Collections.emptyList(), "c-default"));

        AiSelectionResolver.Selection configured = AiSelectionResolver.resolve(
                registry, WorkspaceAiConfig.empty().withModel("c-custom"),
                "remote.c", null, null);
        assertEquals("c-custom", configured.getModelId());
        assertFalse(configured.hasProblem());

        AiSelectionResolver.Selection byDefault = AiSelectionResolver.resolve(
                registry, null, "remote.c", null, null);
        assertEquals("c-default", byDefault.getModelId());
        assertFalse(byDefault.hasProblem());
    }

    @Test
    public void performanceFallsBackToTheAppDefault() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry, WorkspaceAiConfig.empty().withProvider("remote.a"),
                null, null, "deep");

        assertSame(AiPerformanceLevel.DEEP, selection.getPerformanceLevel());
    }

    @Test
    public void malformedWorkspacePerformanceInheritsTheAppDefault() {
        Map<String, String> settings = new HashMap<>();
        settings.put(WorkspaceAiConfig.KEY_PROVIDER, "remote.a");
        settings.put(WorkspaceAiConfig.KEY_PERFORMANCE, "turbo");

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                newRegistryA(), WorkspaceAiConfig.fromSettings(settings),
                null, null, "deep");

        assertSame(AiPerformanceLevel.DEEP, selection.getPerformanceLevel());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void unsupportedPerformanceLevelIsReportedAsUnsupported() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, false,
                Arrays.asList(SMALL, LARGE), "a-small"));

        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                registry,
                WorkspaceAiConfig.empty().withProvider("remote.a")
                        .withPerformance(AiPerformanceLevel.DEEP),
                null, null, null);

        assertSame(AiPerformanceLevel.DEEP, selection.getPerformanceLevel());
        assertFalse("provider must be able to say it ignores the level",
                selection.isPerformanceSupported());
        assertFalse(selection.hasProblem());
    }

    @Test
    public void emptyWorkspaceConfigFallsBackToBalancedWhenNoAppDefaultExists() {
        AiSelectionResolver.Selection selection = AiSelectionResolver.resolve(
                newRegistryA(), null, "remote.a", null, null);

        assertSame(AiPerformanceLevel.BALANCED, selection.getPerformanceLevel());
    }

    // ------------------------------------------------------------------ helpers

    private static AiProviderRegistry newRegistryA() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new StubProvider("remote.a", true, true,
                Arrays.asList(SMALL, LARGE), "a-small"));
        return registry;
    }

    private static AiModel model(String id) {
        return new AiModel(id, id, AiModelCapabilities.textOnly());
    }

    private static final class StubProvider implements AiProvider {

        private final String id;
        private final boolean modelSelection;
        private final boolean performance;
        private final List<AiModel> models;
        @Nullable
        private final String defaultModelId;

        StubProvider(String id,
                     boolean modelSelection,
                     boolean performance,
                     List<AiModel> models,
                     @Nullable String defaultModelId) {
            this.id = id;
            this.modelSelection = modelSelection;
            this.performance = performance;
            this.models = models;
            this.defaultModelId = defaultModelId;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Stub " + id;
        }

        @NonNull
        @Override
        public AiProviderCapabilities getCapabilities() {
            return AiProviderCapabilities.builder()
                    .streaming(true)
                    .systemMessages(true)
                    .modelSelection(modelSelection)
                    .performanceLevels(performance)
                    .build();
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public void execute(@NonNull AiRequest request,
                            @NonNull AiProviderObserver observer,
                            @NonNull AiCancellationToken cancellation) {
            throw new UnsupportedOperationException("stub provider");
        }

        @NonNull
        @Override
        public List<AiModel> getModels() {
            return models;
        }

        @Nullable
        @Override
        public String getDefaultModelId() {
            return defaultModelId;
        }
    }
}
