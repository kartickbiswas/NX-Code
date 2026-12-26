package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic text rendering of an assembled context, and the additive
 * bridge into the existing message-based AI request path.
 *
 * <p>The rendered block carries only included content, with source labels and
 * omission/truncation notes; failed or empty sources contribute a short status
 * line instead of content. No paths, URIs, timestamps or absolute locations
 * appear in the output.</p>
 */
public final class AiContextRenderer {

    private static final String HEADER =
            "Shared context (selected in NX Code; local only):";

    private AiContextRenderer() {
    }

    /** Whether the context would contribute anything to a prompt. */
    public static boolean hasRenderableContent(@Nullable AssembledAiContext context) {
        return context != null && context.hasContent();
    }

    /** Renders the context block; {@code ""} when there is no content. */
    @NonNull
    public static String render(@Nullable AssembledAiContext context) {
        if (!hasRenderableContent(context)) {
            return "";
        }
        StringBuilder out = new StringBuilder(HEADER);
        for (ContextSegment segment : context.getSegments()) {
            switch (segment.getOutcome()) {
                case INCLUDED:
                case TRUNCATED: {
                    out.append("\n[").append(segment.getDescription()).append("]\n");
                    String content = segment.getContent();
                    if (content != null) {
                        out.append(content);
                    }
                    String note = segment.getOmissionNote();
                    if (segment.getOutcome() == ContextOutcome.TRUNCATED && note != null) {
                        out.append("\n[").append(note).append("]");
                    }
                    break;
                }
                case OMITTED:
                case EXCLUDED: {
                    String note = segment.getOmissionNote();
                    out.append("\n[").append(segment.getDescription())
                            .append(": ").append(note == null ? "not included" : note)
                            .append("]");
                    break;
                }
                default:
                    // Unavailable/missing/permission/stale sources: no line —
                    // they are surfaced to the user through the segment
                    // outcomes, and the model gains nothing from noise.
                    break;
            }
        }
        return out.toString();
    }

    /**
     * Additive integration with the Step 7 message pipeline: returns the list
     * unchanged when the context is null or has no content; otherwise prepends
     * one deterministic system message carrying the rendered block. The input
     * list is never modified.
     */
    @NonNull
    public static List<AiMessage> prependToMessages(
            @Nullable AssembledAiContext context,
            @NonNull List<AiMessage> messages) {
        if (!hasRenderableContent(context)) {
            return messages;
        }
        List<AiMessage> out = new ArrayList<>(messages.size() + 1);
        out.add(AiMessage.system(render(context)));
        out.addAll(messages);
        return out;
    }
}
