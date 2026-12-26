package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * Decides whether an agent-tool permission is granted for the current run.
 * Mirrors the terminal's {@code TerminalPermissionPolicy}: consulted by
 * {@link AiToolRunner} <b>before</b> any tool code executes.
 */
public interface AiToolPermissionPolicy {

    /** Returns {@code true} only when the permission was explicitly granted. */
    boolean isGranted(@NonNull AiToolPermission permission);

    /**
     * Records an explicit user grant (agent approval flow). The default
     * implementation ignores the call — a read-only policy stays
     * deny-by-default and the subsequent tool invocation simply fails with
     * {@code PERMISSION_DENIED};
     * {@link DefaultAiToolPermissionPolicy} stores grants in memory.
     *
     * <p>Implementations may only ever be called on behalf of an explicit
     * user decision — never because a model produced some text.</p>
     */
    default void grant(@NonNull AiToolPermission permission) {
    }

    /**
     * Records a revocation. Same default semantics as {@link #grant}: the
     * default implementation is a no-op; {@link DefaultAiToolPermissionPolicy}
     * removes the grant.
     */
    default void revoke(@NonNull AiToolPermission permission) {
    }
}
