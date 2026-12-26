package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Typed boundary for future workspace/editor context.
 *
 * <p><b>Security boundary of this milestone:</b> no implementation exists yet
 * and {@link #getContent()} is <b>never invoked</b> by AI core code. Nothing in
 * this package scans files, reads editor buffers, or sends workspace content
 * anywhere. A future context-assembly milestone will implement this interface
 * for workspace and editor sources and fold the returned text into request
 * messages explicitly — always with the user's knowledge.</p>
 *
 * <p>Contract for implementers:</p>
 * <ul>
 *   <li>{@link #getContent()} returns {@code null} when the source is not
 *       available (no open workspace, no open file).</li>
 *   <li>{@link #getDescription()} is a short human-readable label safe to show
 *       in a context preview UI and safe to log; it must not contain file
 *       contents or secrets.</li>
 * </ul>
 */
public interface AiContextSource {

    /** Stable identifier, e.g. {@code "editor.active"} or {@code "workspace.readme"}. */
    @NonNull
    String getId();

    @NonNull
    AiContextKind getKind();

    /** Short, log-safe description of what this source would contribute. */
    @NonNull
    String getDescription();

    /** The context text, or {@code null} when unavailable. Never called today. */
    @Nullable
    String getContent();
}
