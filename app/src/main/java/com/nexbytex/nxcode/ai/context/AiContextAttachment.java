package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * One user-selected item of AI context, held in the assistant state until the
 * request is sent or the user removes it. The attachment wraps the actual
 * {@link AssemblableContextSource}, so the content is read from the real
 * editor/storage/terminal at send time — a chip is never just a label.
 *
 * <p>{@code toString()} carries identity and label only, never content.</p>
 */
public final class AiContextAttachment {

    /** How the item was added; used for labels and duplicate policy. */
    public enum Kind {
        OPEN_FILE,
        SELECTION,
        PROJECT_FILES,
        TERMINAL,
        /** A document ingested through the system picker as a text snapshot. */
        DOCUMENT
    }

    private final Kind kind;
    private final String id;
    private final String label;
    private final AssemblableContextSource source;

    public AiContextAttachment(@NonNull Kind kind,
                               @NonNull String label,
                               @NonNull AssemblableContextSource source) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.label = Objects.requireNonNull(label, "label");
        this.source = Objects.requireNonNull(source, "source");
        this.id = source.getId();
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    /** Stable identity, used to replace duplicates instead of stacking them. */
    @NonNull
    public String getId() {
        return id;
    }

    /** Short user-facing chip text, e.g. {@code app/src/Main.java}. */
    @NonNull
    public String getLabel() {
        return label;
    }

    @NonNull
    public AssemblableContextSource getSource() {
        return source;
    }

    /** Summary only — never the underlying content. */
    @NonNull
    @Override
    public String toString() {
        return "AiContextAttachment{kind=" + kind + ", id=" + id
                + ", label=" + label + "}";
    }
}
