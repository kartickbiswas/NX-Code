package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.context.AssembledAiContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One immutable unit of work sent to a provider. The id is generated here so the
 * same instance can be retried or logged without losing identity; the executor
 * echoes it into the delivered {@link AiResponse}.
 *
 * <p>Validation happens at build time: a non-blank provider id and at least one
 * message are required; optional sampling parameters are range-checked so an
 * invalid request fails fast as {@link AiErrorCode#INVALID_REQUEST} instead of
 * confusing a provider.</p>
 */
public final class AiRequest {

    private static final AtomicLong COUNTER = new AtomicLong();

    private final String id;
    private final String providerId;
    private final List<AiMessage> messages;
    @Nullable
    private final Double temperature;
    @Nullable
    private final Integer maxTokens;
    @Nullable
    private final AssembledAiContext context;
    @Nullable
    private final String modelId;
    @NonNull
    private final AiPerformanceLevel performanceLevel;

    private AiRequest(Builder builder) {
        String providerId = builder.providerId == null ? "" : builder.providerId.trim();
        if (providerId.isEmpty()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        if (builder.messages.isEmpty()) {
            throw new IllegalArgumentException("at least one message is required");
        }
        this.id = "req-" + COUNTER.incrementAndGet();
        this.providerId = providerId;
        this.messages = Collections.unmodifiableList(new ArrayList<>(builder.messages));
        this.temperature = builder.temperature;
        this.maxTokens = builder.maxTokens;
        this.context = builder.context;
        this.modelId = builder.modelId;
        this.performanceLevel = builder.performanceLevel == null
                ? AiPerformanceLevel.BALANCED : builder.performanceLevel;
    }

    @NonNull
    public static Builder builder(@NonNull String providerId) {
        return new Builder(providerId);
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getProviderId() {
        return providerId;
    }

    @NonNull
    public List<AiMessage> getMessages() {
        return messages;
    }

    @Nullable
    public Double getTemperature() {
        return temperature;
    }

    @Nullable
    public Integer getMaxTokens() {
        return maxTokens;
    }

    /**
     * The workspace/editor context assembled for this request, or {@code null}
     * when none was attached (the default — existing callers are unaffected).
     * Providers that understand context fold it into their prompt via
     * {@code AiContextRenderer}; messages alone remain fully valid.
     */
    @Nullable
    public AssembledAiContext getContext() {
        return context;
    }

    /**
     * Provider-specific model id, or {@code null} to use the provider's own
     * default. Providers that offer no model selection ignore this.
     */
    @Nullable
    public String getModelId() {
        return modelId;
    }

    /** Effort level for this request; never null, defaults to Balanced. */
    @NonNull
    public AiPerformanceLevel getPerformanceLevel() {
        return performanceLevel;
    }

    /** Fluent builder; see the {@code AiRequest.builder(...)} entry point. */
    public static final class Builder {

        private final String providerId;
        private final List<AiMessage> messages = new ArrayList<>();
        @Nullable
        private Double temperature;
        @Nullable
        private Integer maxTokens;
        @Nullable
        private AssembledAiContext context;
        @Nullable
        private String modelId;
        @Nullable
        private AiPerformanceLevel performanceLevel;

        private Builder(@Nullable String providerId) {
            this.providerId = providerId;
        }

        @NonNull
        public Builder addMessage(@NonNull AiMessage message) {
            messages.add(Objects.requireNonNull(message, "message"));
            return this;
        }

        @NonNull
        public Builder addUser(@NonNull String content) {
            return addMessage(AiMessage.user(content));
        }

        @NonNull
        public Builder addSystem(@NonNull String content) {
            return addMessage(AiMessage.system(content));
        }

        /** Sampling temperature in {@code [0.0, 2.0]}. */
        @NonNull
        public Builder temperature(double temperature) {
            if (temperature < 0.0 || temperature > 2.0) {
                throw new IllegalArgumentException("temperature must be within [0.0, 2.0]");
            }
            this.temperature = temperature;
            return this;
        }

        /** Maximum output tokens; must be positive. */
        @NonNull
        public Builder maxTokens(int maxTokens) {
            if (maxTokens <= 0) {
                throw new IllegalArgumentException("maxTokens must be positive");
            }
            this.maxTokens = maxTokens;
            return this;
        }

        /**
         * Optionally attaches assembled workspace/editor context (Step 9).
         * Additive: leaving it unset keeps the request exactly as before.
         */
        @NonNull
        public Builder context(@Nullable AssembledAiContext context) {
            this.context = context;
            return this;
        }

        /**
         * Provider-specific model id. Blank values are rejected; {@code null}
         * leaves the provider's default model in effect.
         */
        @NonNull
        public Builder modelId(@Nullable String modelId) {
            if (modelId == null) {
                this.modelId = null;
                return this;
            }
            String value = modelId.trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("modelId must not be blank");
            }
            if (value.length() > 128) {
                throw new IllegalArgumentException("modelId is too long");
            }
            this.modelId = value;
            return this;
        }

        /** Effort level; {@code null} is treated as {@link AiPerformanceLevel#BALANCED}. */
        @NonNull
        public Builder performanceLevel(@Nullable AiPerformanceLevel level) {
            this.performanceLevel = level;
            return this;
        }

        @NonNull
        public AiRequest build() {
            return new AiRequest(this);
        }
    }
}
