package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * What a provider can do; lets callers adapt to provider limits up front.
 *
 * <p>All flags describe implemented behaviour only. A provider must not report
 * a capability it cannot honour — the UI relies on these flags to disable
 * controls and to explain why.</p>
 */
public final class AiProviderCapabilities {

    private final boolean supportsStreaming;
    private final boolean supportsSystemMessages;
    private final boolean supportsModelSelection;
    private final boolean supportsPerformanceLevels;
    private final boolean supportsVisionInput;
    private final boolean supportsDocumentInput;
    private final boolean supportsReasoningControl;
    private final boolean supportsToolCalling;

    private AiProviderCapabilities(Builder builder) {
        this.supportsStreaming = builder.supportsStreaming;
        this.supportsSystemMessages = builder.supportsSystemMessages;
        this.supportsModelSelection = builder.supportsModelSelection;
        this.supportsPerformanceLevels = builder.supportsPerformanceLevels;
        this.supportsVisionInput = builder.supportsVisionInput;
        this.supportsDocumentInput = builder.supportsDocumentInput;
        this.supportsReasoningControl = builder.supportsReasoningControl;
        this.supportsToolCalling = builder.supportsToolCalling;
    }

    /** Legacy two-flag factory; every newer capability defaults to false. */
    @NonNull
    public static AiProviderCapabilities of(boolean supportsStreaming,
                                            boolean supportsSystemMessages) {
        return builder()
                .streaming(supportsStreaming)
                .systemMessages(supportsSystemMessages)
                .build();
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    public boolean supportsStreaming() {
        return supportsStreaming;
    }

    public boolean supportsSystemMessages() {
        return supportsSystemMessages;
    }

    /** Whether {@link AiProvider#getModels()} returns a usable selection list. */
    public boolean supportsModelSelection() {
        return supportsModelSelection;
    }

    /** Whether Fast/Balanced/Deep map to real provider parameters. */
    public boolean supportsPerformanceLevels() {
        return supportsPerformanceLevels;
    }

    /** Whether image inputs are accepted by at least one offered model. */
    public boolean supportsVisionInput() {
        return supportsVisionInput;
    }

    /** Whether provider-native document/file inputs are implemented. */
    public boolean supportsDocumentInput() {
        return supportsDocumentInput;
    }

    /** Whether at least one offered model exposes a reasoning control. */
    public boolean supportsReasoningControl() {
        return supportsReasoningControl;
    }

    /** Whether structured tool definitions/calls are implemented. */
    public boolean supportsToolCalling() {
        return supportsToolCalling;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiProviderCapabilities{streaming=" + supportsStreaming
                + ", systemMessages=" + supportsSystemMessages
                + ", models=" + supportsModelSelection
                + ", performance=" + supportsPerformanceLevels
                + ", vision=" + supportsVisionInput
                + ", documents=" + supportsDocumentInput
                + ", reasoning=" + supportsReasoningControl
                + ", toolCalling=" + supportsToolCalling + "}";
    }

    /** Fluent builder; defaults are "not supported". */
    public static final class Builder {

        private boolean supportsStreaming;
        private boolean supportsSystemMessages;
        private boolean supportsModelSelection;
        private boolean supportsPerformanceLevels;
        private boolean supportsVisionInput;
        private boolean supportsDocumentInput;
        private boolean supportsReasoningControl;
        private boolean supportsToolCalling;

        private Builder() {
        }

        @NonNull
        public Builder streaming(boolean value) {
            this.supportsStreaming = value;
            return this;
        }

        @NonNull
        public Builder systemMessages(boolean value) {
            this.supportsSystemMessages = value;
            return this;
        }

        @NonNull
        public Builder modelSelection(boolean value) {
            this.supportsModelSelection = value;
            return this;
        }

        @NonNull
        public Builder performanceLevels(boolean value) {
            this.supportsPerformanceLevels = value;
            return this;
        }

        @NonNull
        public Builder visionInput(boolean value) {
            this.supportsVisionInput = value;
            return this;
        }

        @NonNull
        public Builder documentInput(boolean value) {
            this.supportsDocumentInput = value;
            return this;
        }

        @NonNull
        public Builder reasoningControl(boolean value) {
            this.supportsReasoningControl = value;
            return this;
        }

        @NonNull
        public Builder toolCalling(boolean value) {
            this.supportsToolCalling = value;
            return this;
        }

        @NonNull
        public AiProviderCapabilities build() {
            return new AiProviderCapabilities(this);
        }
    }
}
