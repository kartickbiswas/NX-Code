package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Resolves the effective provider, model and performance level for one
 * workspace without ever switching silently.
 *
 * <p>Precedence: workspace value, then the app default. A configured provider
 * that is not registered, or a configured model a provider does not offer, is
 * reported as a problem so the UI can ask the user to choose again. The
 * resolver deliberately does not fall back to another provider in that case —
 * that could transmit workspace content somewhere the user did not choose.</p>
 */
public final class AiSelectionResolver {

    /** Immutable outcome; {@link #getProblem()} is null when runnable. */
    public static final class Selection {

        @Nullable
        private final AiProvider provider;
        @NonNull
        private final String providerId;
        @Nullable
        private final AiModel model;
        @Nullable
        private final String modelId;
        @NonNull
        private final AiPerformanceLevel performanceLevel;
        private final boolean performanceSupported;
        private final boolean providerFromWorkspace;
        @Nullable
        private final String problem;

        private Selection(@Nullable AiProvider provider,
                          @NonNull String providerId,
                          @Nullable AiModel model,
                          @Nullable String modelId,
                          @NonNull AiPerformanceLevel performanceLevel,
                          boolean performanceSupported,
                          boolean providerFromWorkspace,
                          @Nullable String problem) {
            this.provider = provider;
            this.providerId = providerId;
            this.model = model;
            this.modelId = modelId;
            this.performanceLevel = performanceLevel;
            this.performanceSupported = performanceSupported;
            this.providerFromWorkspace = providerFromWorkspace;
            this.problem = problem;
        }

        @Nullable
        public AiProvider getProvider() {
            return provider;
        }

        /** Effective provider id; empty when nothing is selected. */
        @NonNull
        public String getProviderId() {
            return providerId;
        }

        @Nullable
        public AiModel getModel() {
            return model;
        }

        @Nullable
        public String getModelId() {
            return modelId;
        }

        @NonNull
        public AiPerformanceLevel getPerformanceLevel() {
            return performanceLevel;
        }

        /** Whether the provider maps performance levels to real parameters. */
        public boolean isPerformanceSupported() {
            return performanceSupported;
        }

        /** True when the provider came from workspace settings, not the app default. */
        public boolean isProviderFromWorkspace() {
            return providerFromWorkspace;
        }

        /** Human-readable reason the selection cannot run; null when it can. */
        @Nullable
        public String getProblem() {
            return problem;
        }

        public boolean hasProblem() {
            return problem != null;
        }
    }

    private AiSelectionResolver() {
    }

    @NonNull
    public static Selection resolve(@NonNull AiProviderRegistry registry,
                                    @Nullable WorkspaceAiConfig workspaceConfig,
                                    @Nullable String defaultProviderId,
                                    @Nullable String defaultModelId,
                                    @Nullable String defaultPerformanceId) {
        Objects.requireNonNull(registry, "registry");
        WorkspaceAiConfig config = workspaceConfig == null
                ? WorkspaceAiConfig.empty() : workspaceConfig;
        boolean providerFromWorkspace = config.hasProvider();
        String providerId = providerFromWorkspace
                ? config.getProviderId()
                : sanitize(defaultProviderId);
        AiPerformanceLevel performance = AiPerformanceLevel.parse(
                config.hasPerformance() ? config.getPerformanceLevel().getId() : defaultPerformanceId);

        if (providerId == null) {
            return new Selection(null, "", null, null, performance, false,
                    providerFromWorkspace,
                    "No AI provider is selected for this workspace."
                            + " Choose one in Settings → AI Assistant.");
        }
        AiProvider provider = registry.find(providerId);
        if (provider == null) {
            return new Selection(null, providerId, null, null, performance, false,
                    providerFromWorkspace,
                    "The selected provider \"" + providerId
                            + "\" is not available in this build."
                            + " Choose another provider in Settings → AI Assistant.");
        }

        boolean performanceSupported = provider.getCapabilities().supportsPerformanceLevels();
        if (!provider.getCapabilities().supportsModelSelection()) {
            return new Selection(provider, providerId, null,
                    provider.getDefaultModelId(), performance, performanceSupported,
                    providerFromWorkspace, null);
        }

        List<AiModel> models = provider.getModels();
        if (models.isEmpty()) {
            String modelId = config.hasModel()
                    ? config.getModelId() : provider.getDefaultModelId();
            return new Selection(provider, providerId, null, modelId,
                    performance, performanceSupported, providerFromWorkspace, null);
        }

        AiModel model;
        if (config.hasModel()) {
            String requested = config.getModelId();
            model = find(models, requested);
            if (model == null) {
                return new Selection(provider, providerId, null, null, performance,
                        performanceSupported, providerFromWorkspace,
                        "The selected model \"" + requested + "\" is not offered by "
                                + provider.getDisplayName() + ". Choose another model.");
            }
        } else {
            // The app-level model preference belongs to the app-default provider;
            // a workspace that chose its own provider starts from that provider's default.
            String preferred = providerFromWorkspace ? null : sanitize(defaultModelId);
            if (preferred != null) {
                model = find(models, preferred);
                if (model == null) {
                    // The saved model is no longer offered (retired, or absent
                    // from a refreshed catalog). Report it instead of quietly
                    // sending the request to a model the user did not choose.
                    return new Selection(provider, providerId, null, null, performance,
                            performanceSupported, providerFromWorkspace,
                            "The selected model \"" + preferred + "\" is not offered by "
                                    + provider.getDisplayName()
                                    + ". Refresh models in Settings → AI Assistant,"
                                    + " then choose a supported model.");
                }
            } else {
                model = null;
            }
            if (model == null) {
                model = find(models, provider.getDefaultModelId());
            }
            if (model == null) {
                model = models.get(0);
            }
        }
        return new Selection(provider, providerId, model, model.getId(), performance,
                performanceSupported, providerFromWorkspace, null);
    }

    @Nullable
    private static AiModel find(@NonNull List<AiModel> models, @Nullable String modelId) {
        if (modelId == null) {
            return null;
        }
        for (AiModel model : models) {
            if (model.getId().equals(modelId)) {
                return model;
            }
        }
        return null;
    }

    @Nullable
    private static String sanitize(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        return value.isEmpty() ? null : value;
    }
}
