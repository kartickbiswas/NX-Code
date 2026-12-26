package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

/**
 * Size policy for one context assembly. Immutable and validated at build time
 * so an invalid policy fails fast instead of silently shipping an unbounded
 * prompt to the model.
 */
public final class AiContextLimits {

    public static final int DEFAULT_MAX_SEGMENT_CHARS = 8000;
    public static final int DEFAULT_MAX_TOTAL_CHARS = 20000;

    private final int maxSegmentChars;
    private final int maxTotalChars;

    private AiContextLimits(Builder builder) {
        if (builder.maxSegmentChars <= 0) {
            throw new IllegalArgumentException("maxSegmentChars must be positive");
        }
        if (builder.maxTotalChars <= 0) {
            throw new IllegalArgumentException("maxTotalChars must be positive");
        }
        if (builder.maxSegmentChars > builder.maxTotalChars) {
            throw new IllegalArgumentException(
                    "maxSegmentChars must not exceed maxTotalChars");
        }
        this.maxSegmentChars = builder.maxSegmentChars;
        this.maxTotalChars = builder.maxTotalChars;
    }

    @NonNull
    public static AiContextLimits defaults() {
        return builder().build();
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    public int getMaxSegmentChars() {
        return maxSegmentChars;
    }

    public int getMaxTotalChars() {
        return maxTotalChars;
    }

    @NonNull
    @Override
    public String toString() {
        return "AiContextLimits{maxSegmentChars=" + maxSegmentChars
                + ", maxTotalChars=" + maxTotalChars + "}";
    }

    /** Fluent builder; see {@code AiContextLimits.builder(...)}. */
    public static final class Builder {

        private int maxSegmentChars = DEFAULT_MAX_SEGMENT_CHARS;
        private int maxTotalChars = DEFAULT_MAX_TOTAL_CHARS;

        private Builder() {
        }

        @NonNull
        public Builder maxSegmentChars(int maxSegmentChars) {
            this.maxSegmentChars = maxSegmentChars;
            return this;
        }

        @NonNull
        public Builder maxTotalChars(int maxTotalChars) {
            this.maxTotalChars = maxTotalChars;
            return this;
        }

        @NonNull
        public AiContextLimits build() {
            return new AiContextLimits(this);
        }
    }
}
