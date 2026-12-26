package com.nexbytex.nxcode.data.model;

/**
 * Workspace lifecycle status stored in the registry.
 *
 * <p>The reconciler assigns {@link #READY} (registry exists, root accessible, metadata valid),
 * {@link #MISSING} (root gone), {@link #UNVERIFIED} (verification not completed),
 * {@link #INVALID} (metadata invalid or unsupported) and {@link #RECOVERABLE} (cannot open
 * normally but the registry holds enough information to reconnect). The legacy constants
 * {@link #OFFLINE}, {@link #STORAGE_UNAVAILABLE} and {@link #NEEDS_ATTENTION} are preserved
 * for compatibility and are never assigned by the reconciler.
 */
public enum WorkspaceStatus {
    READY,
    MISSING,
    UNVERIFIED,
    INVALID,
    RECOVERABLE,
    OFFLINE,
    STORAGE_UNAVAILABLE,
    NEEDS_ATTENTION
}
