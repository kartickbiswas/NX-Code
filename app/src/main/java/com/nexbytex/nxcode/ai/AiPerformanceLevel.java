package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Provider-neutral effort level selected per workspace.
 *
 * <p>The level never changes provider behaviour on its own: each provider maps
 * it only to parameters it actually documents and supports (for example an
 * output-token budget or a reasoning-effort value). {@code BALANCED} is the
 * default and must keep the existing local-model behaviour unchanged.</p>
 */
public enum AiPerformanceLevel {
    /** Shorter answers and the smallest supported effort/budget. */
    FAST("fast", 512),
    /** Provider defaults with a moderate output budget. */
    BALANCED("balanced", 1536),
    /** Longer answers and the highest supported effort/budget. */
    DEEP("deep", 4096);

    private final String id;
    private final int defaultMaxOutputTokens;

    AiPerformanceLevel(@NonNull String id, int defaultMaxOutputTokens) {
        this.id = id;
        this.defaultMaxOutputTokens = defaultMaxOutputTokens;
    }

    /** Stable persistence id (lowercase). */
    @NonNull
    public String getId() {
        return id;
    }

    /** Output-token budget used when a request does not set one explicitly. */
    public int getDefaultMaxOutputTokens() {
        return defaultMaxOutputTokens;
    }

    /**
     * Parses a persisted id. Missing or malformed values fall back to
     * {@link #BALANCED} — the behaviour every provider had before this setting
     * existed.
     */
    @NonNull
    public static AiPerformanceLevel parse(@Nullable String raw) {
        if (raw != null) {
            String value = raw.trim().toLowerCase(Locale.US);
            for (AiPerformanceLevel level : values()) {
                if (level.id.equals(value)) {
                    return level;
                }
            }
        }
        return BALANCED;
    }
}
