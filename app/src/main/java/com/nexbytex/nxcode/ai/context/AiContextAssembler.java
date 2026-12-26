package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Combines explicitly selected context sources into one deterministic,
 * size-bounded {@link AssembledAiContext}.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li><b>Explicit only.</b> Exactly the sources passed in are read; nothing
 *       is discovered, listed or scanned.</li>
 *   <li><b>Deterministic.</b> Segments appear in source order; identical
 *       inputs produce identical output (no timestamps, ids or randomness).</li>
 *   <li><b>Bounded.</b> Each segment is capped at
 *       {@link AiContextLimits#getMaxSegmentChars()} and the whole assembly at
 *       {@link AiContextLimits#getMaxTotalChars()}; truncation keeps the head
 *       and reports the omission on the segment.</li>
 *   <li><b>Redacted.</b> {@link SecretRedactor} runs over every byte before
 *       size accounting.</li>
 *   <li><b>Isolated.</b> With a target workspace id, sources from any other
 *       workspace are excluded as {@link ContextOutcome#OUT_OF_SCOPE}.</li>
 *   <li><b>Cancellable.</b> The token is polled before every read; once
 *       cancelled, remaining sources become {@link ContextOutcome#CANCELLED}.
 *       State is local to each call, so concurrent assemblies are safe.</li>
 *   <li><b>Read-only.</b> No tools, no commands, no file writes.</li>
 * </ul>
 *
 * <p>Threading: {@link #assemble} is synchronous and may perform SAF reads —
 * call it from a background thread (see {@link AiContextRunner}). It never
 * touches the Android main thread itself.</p>
 */
public final class AiContextAssembler {

    private final AiContextLimits limits;

    public AiContextAssembler() {
        this(AiContextLimits.defaults());
    }

    public AiContextAssembler(@NonNull AiContextLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    @NonNull
    public AiContextLimits getLimits() {
        return limits;
    }

    /** Assembles without a workspace filter or cancellation token. */
    @NonNull
    public AssembledAiContext assemble(
            @NonNull List<? extends AssemblableContextSource> sources) {
        return assemble(sources, null, null);
    }

    /**
     * Assembles the given sources.
     *
     * @param workspaceId when non-null, sources bound to a different workspace
     *                    are excluded as {@link ContextOutcome#OUT_OF_SCOPE};
     *                    unscoped sources (null workspace id) are allowed
     * @param cancellation polled before each read; may be null
     */
    @NonNull
    public AssembledAiContext assemble(
            @NonNull List<? extends AssemblableContextSource> sources,
            @Nullable String workspaceId,
            @Nullable AiCancellationToken cancellation) {
        Objects.requireNonNull(sources, "sources");
        List<ContextSegment> segments = new ArrayList<>(sources.size());
        int budget = limits.getMaxTotalChars();
        boolean cancelled = false;

        for (AssemblableContextSource source : sources) {
            Objects.requireNonNull(source, "source");
            if (cancellation != null && cancellation.isCancelled()) {
                cancelled = true;
                segments.add(segment(source, ContextOutcome.CANCELLED,
                        null, 0, 0, false, "assembly cancelled before this source"));
                continue;
            }
            if (workspaceId != null && source.getWorkspaceId() != null
                    && !workspaceId.equals(source.getWorkspaceId())) {
                segments.add(segment(source, ContextOutcome.OUT_OF_SCOPE,
                        null, 0, 0, false,
                        "excluded: belongs to a different workspace"));
                continue;
            }
            segments.add(assembleOne(source, budget));
            ContextSegment last = segments.get(segments.size() - 1);
            budget -= last.getIncludedChars();
        }

        int total = 0;
        for (ContextSegment segment : segments) {
            total += segment.getIncludedChars();
        }
        return new AssembledAiContext(segments, limits, total, cancelled);
    }

    private ContextSegment assembleOne(AssemblableContextSource source, int budget) {
        ContextReadResult read = source.readContent();
        switch (read.getStatus()) {
            case OK: {
                String raw = read.getContent() == null ? "" : read.getContent();
                SecretRedactor.Result redacted = SecretRedactor.redact(raw);
                String text = redacted.getContent();
                if (text.isEmpty()) {
                    return segment(source, ContextOutcome.EMPTY, null,
                            raw.length(), 0, redacted.isRedacted(),
                            "source content was empty");
                }
                int allowed = Math.min(limits.getMaxSegmentChars(), budget);
                if (allowed <= 0) {
                    return segment(source, ContextOutcome.OMITTED, null,
                            raw.length(), 0, redacted.isRedacted(),
                            "not included: context budget exhausted");
                }
                if (text.length() <= allowed) {
                    return segment(source, ContextOutcome.INCLUDED, text,
                            raw.length(), text.length(), redacted.isRedacted(), null);
                }
                String head = text.substring(0, allowed);
                int omitted = text.length() - allowed;
                String note = "omitted " + omitted
                        + " trailing characters (content continues at line "
                        + lineAt(text, allowed) + ")";
                return segment(source, ContextOutcome.TRUNCATED, head,
                        raw.length(), allowed, redacted.isRedacted(), note);
            }
            case MISSING:
                return segment(source, ContextOutcome.MISSING, null, 0, 0, false,
                        "file no longer exists");
            case NO_PERMISSION:
                return segment(source, ContextOutcome.NO_PERMISSION, null, 0, 0, false,
                        "workspace permission missing or revoked");
            case UNREADABLE:
                return segment(source, ContextOutcome.UNREADABLE, null, 0, 0, false,
                        "storage read failed");
            case CHANGED:
                return segment(source, ContextOutcome.CHANGED, null, 0, 0, false,
                        "content changed after it was selected");
            case EXCLUDED:
                return segment(source, ContextOutcome.EXCLUDED, null, 0, 0, false,
                        "excluded: sensitive file");
            case UNSUPPORTED:
                return segment(source, ContextOutcome.UNSUPPORTED, null, 0, 0, false,
                        "unsupported file type or binary content");
            case UNAVAILABLE:
            default:
                return segment(source, ContextOutcome.UNAVAILABLE, null, 0, 0, false,
                        "nothing to share right now");
        }
    }

    private static ContextSegment segment(AssemblableContextSource source,
                                          ContextOutcome outcome,
                                          @Nullable String content,
                                          int originalChars,
                                          int includedChars,
                                          boolean redacted,
                                          @Nullable String note) {
        return new ContextSegment(source.getKind(), source.getId(),
                source.getDescription(), outcome, content,
                originalChars, includedChars, redacted, note);
    }

    /** 1-based line number at the given character offset. */
    private static int lineAt(String text, int offset) {
        int line = 1;
        int limit = Math.min(offset, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
