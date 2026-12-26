package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The immutable result of one context assembly: one segment per requested
 * source, in the exact order the sources were given (deterministic), plus the
 * aggregate size facts. {@code toString()} is summary-only.
 */
public final class AssembledAiContext {

    private final List<ContextSegment> segments;
    private final AiContextLimits limits;
    private final int totalIncludedChars;
    private final boolean cancelled;

    public AssembledAiContext(@NonNull List<ContextSegment> segments,
                              @NonNull AiContextLimits limits,
                              int totalIncludedChars,
                              boolean cancelled) {
        this.segments = Collections.unmodifiableList(new ArrayList<>(segments));
        this.limits = limits;
        this.totalIncludedChars = totalIncludedChars;
        this.cancelled = cancelled;
    }

    /** One segment per requested source, in the original order. */
    @NonNull
    public List<ContextSegment> getSegments() {
        return segments;
    }

    @NonNull
    public AiContextLimits getLimits() {
        return limits;
    }

    public int getTotalIncludedChars() {
        return totalIncludedChars;
    }

    /** True when assembly stopped early because the token was cancelled. */
    public boolean isCancelled() {
        return cancelled;
    }

    /** True when at least one segment carries real (included/truncated) content. */
    public boolean hasContent() {
        for (ContextSegment segment : segments) {
            if (segment.getOutcome() == ContextOutcome.INCLUDED
                    || segment.getOutcome() == ContextOutcome.TRUNCATED) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return !hasContent();
    }

    /** True when any included segment was truncated by the size limits. */
    public boolean anyTruncated() {
        for (ContextSegment segment : segments) {
            if (segment.getOutcome() == ContextOutcome.TRUNCATED) {
                return true;
            }
        }
        return false;
    }

    /** Segment counts per outcome, for previews and status UI. */
    @NonNull
    public Map<ContextOutcome, Integer> countByOutcome() {
        Map<ContextOutcome, Integer> counts =
                new EnumMap<>(ContextOutcome.class);
        for (ContextSegment segment : segments) {
            ContextOutcome outcome = segment.getOutcome();
            Integer current = counts.get(outcome);
            counts.put(outcome, current == null ? 1 : current + 1);
        }
        return counts;
    }

    /** Summary only — segment content is never part of {@code toString()}. */
    @NonNull
    @Override
    public String toString() {
        return "AssembledAiContext{segments=" + segments.size()
                + ", totalIncludedChars=" + totalIncludedChars
                + ", cancelled=" + cancelled
                + ", outcomes=" + countByOutcome() + "}";
    }
}
