package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextSource;

/**
 * A context source that can report <i>why</i> a read did not produce content,
 * not just {@code null}. All concrete Step 9 providers implement this; the
 * assembly layer falls back to the plain {@link AiContextSource#getContent()}
 * contract for any other implementation.
 *
 * <p>Implementations must be pure readers: no tools, no commands, no writes,
 * no automatic scanning — content is produced only for the single, explicitly
 * selected file/selection this instance was constructed with.</p>
 */
public interface AssemblableContextSource extends AiContextSource {

    /**
     * Workspace the source belongs to, or {@code null} when unscoped (e.g. a
     * pure editor buffer). Used by the assembler to enforce workspace isolation.
     */
    @Nullable
    String getWorkspaceId();

    /** Reads the source's content with a structured outcome. */
    @NonNull
    ContextReadResult readContent();

    /** {@inheritDoc} Content, or {@code null} when the read was not OK. */
    @Override
    @Nullable
    default String getContent() {
        return readContent().getContent();
    }
}
