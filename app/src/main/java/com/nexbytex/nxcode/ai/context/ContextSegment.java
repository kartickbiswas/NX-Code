package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;

/**
 * One source's slot in an assembled context: its identity, kind, structured
 * outcome and (when included) its possibly truncated, redacted content.
 * Immutable; {@code toString()} is summary-only so accidental logging cannot
 * dump file text or selections.
 */
public final class ContextSegment {

    private final AiContextKind kind;
    private final String id;
    private final String description;
    private final ContextOutcome outcome;
    @Nullable
    private final String content;
    private final int originalChars;
    private final int includedChars;
    private final boolean redacted;
    @Nullable
    private final String omissionNote;

    public ContextSegment(@NonNull AiContextKind kind,
                          @NonNull String id,
                          @NonNull String description,
                          @NonNull ContextOutcome outcome,
                          @Nullable String content,
                          int originalChars,
                          int includedChars,
                          boolean redacted,
                          @Nullable String omissionNote) {
        this.kind = kind;
        this.id = id;
        this.description = description;
        this.outcome = outcome;
        this.content = content;
        this.originalChars = originalChars;
        this.includedChars = includedChars;
        this.redacted = redacted;
        this.omissionNote = omissionNote;
    }

    @NonNull
    public AiContextKind getKind() {
        return kind;
    }

    /** Stable, log-safe identifier, e.g. {@code "editor.open-file:Main.java"}. */
    @NonNull
    public String getId() {
        return id;
    }

    /** Short, log-safe human label; never contains content. */
    @NonNull
    public String getDescription() {
        return description;
    }

    @NonNull
    public ContextOutcome getOutcome() {
        return outcome;
    }

    /** Included (possibly truncated, redacted) text; {@code null} when not included. */
    @Nullable
    public String getContent() {
        return content;
    }

    /** Length of the raw source content before redaction/truncation. */
    public int getOriginalChars() {
        return originalChars;
    }

    /** Length of the text actually included. */
    public int getIncludedChars() {
        return includedChars;
    }

    /** True when obvious secrets were masked out of the content. */
    public boolean isRedacted() {
        return redacted;
    }

    /** Why/how content was omitted or truncated; {@code null} otherwise. */
    @Nullable
    public String getOmissionNote() {
        return omissionNote;
    }

    /** Summary only — content is never part of {@code toString()}. */
    @NonNull
    @Override
    public String toString() {
        return "ContextSegment{id=" + id + ", kind=" + kind
                + ", outcome=" + outcome + ", includedChars=" + includedChars
                + ", redacted=" + redacted + "}";
    }
}
