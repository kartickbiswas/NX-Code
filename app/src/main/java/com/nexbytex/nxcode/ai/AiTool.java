package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * A minimal typed contract for a future agent tool: stable id, the permissions
 * it must be granted before it may run, an availability check, and the
 * invocation itself.
 *
 * <p>Implementations must be side-effect free until {@link #execute} is
 * called — {@link AiToolRunner} calls {@link #getRequiredPermissions()} and
 * {@link #isAvailable()} first and will skip {@code execute} entirely when a
 * permission is missing. This milestone registers no tools and executes no
 * shell commands or arbitrary plugin code.</p>
 */
public interface AiTool {

    /** Stable identifier, e.g. {@code "read_file"}. */
    @NonNull
    String getId();

    /** Human-readable name for permission prompts. */
    @NonNull
    String getDisplayName();

    /** Every permission required before this tool may be invoked. */
    @NonNull
    java.util.Set<AiToolPermission> getRequiredPermissions();

    /** Whether the tool can run right now (workspace open, feature enabled, …). */
    boolean isAvailable();

    /** Performs the action. Only ever called after all permission checks pass. */
    @NonNull
    AiToolResult execute(@NonNull AiToolInvocation invocation);
}
