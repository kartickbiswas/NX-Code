package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * What one concrete model accepts or can do. Kept separate from
 * {@link AiProviderCapabilities} because a provider can offer a mix of models
 * with different input and reasoning support.
 */
public final class AiModelCapabilities {

    private static final AiModelCapabilities TEXT_ONLY =
            new Builder().build();

    private final boolean vision;
    private final boolean documents;
    private final boolean reasoning;
    private final boolean toolCalling;

    private AiModelCapabilities(Builder builder) {
        this.vision = builder.vision;
        this.documents = builder.documents;
        this.reasoning = builder.reasoning;
        this.toolCalling = builder.toolCalling;
    }

    @NonNull
    public static AiModelCapabilities textOnly() {
        return TEXT_ONLY;
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    public boolean supportsVision() {
        return vision;
    }

    /**
     * Whether the model accepts provider-native document/file inputs. Text
     * extraction performed locally does not depend on this flag.
     */
    public boolean supportsDocuments() {
        return documents;
    }

    /** Whether the model exposes a reasoning/thinking effort control. */
    public boolean supportsReasoning() {
        return reasoning;
    }

    /** Whether the model accepts native structured tool definitions. */
    public boolean supportsToolCalling() {
        return toolCalling;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiModelCapabilities{vision=" + vision + ", documents=" + documents
                + ", reasoning=" + reasoning + ", toolCalling=" + toolCalling + "}";
    }

    /** Fluent builder for per-model capability declarations. */
    public static final class Builder {

        private boolean vision;
        private boolean documents;
        private boolean reasoning;
        private boolean toolCalling;

        private Builder() {
        }

        @NonNull
        public Builder vision(boolean value) {
            this.vision = value;
            return this;
        }

        @NonNull
        public Builder documents(boolean value) {
            this.documents = value;
            return this;
        }

        @NonNull
        public Builder reasoning(boolean value) {
            this.reasoning = value;
            return this;
        }

        @NonNull
        public Builder toolCalling(boolean value) {
            this.toolCalling = value;
            return this;
        }

        @NonNull
        public AiModelCapabilities build() {
            return new AiModelCapabilities(this);
        }
    }
}
