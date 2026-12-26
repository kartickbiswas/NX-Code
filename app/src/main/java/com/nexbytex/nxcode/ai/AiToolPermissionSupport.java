package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Which tool permissions have an implemented tool behind them in this build.
 *
 * <p>Only read-only workspace inspection tools exist ({@code ReadWorkspaceFileTool},
 * {@code WorkspaceInfoTool}, {@code InspectOpenFileTool}). There is no implemented
 * file-writing, deletion, terminal or network tool, so those permissions stay
 * ungrantable no matter what a preference file says — a checkbox must never be
 * able to make an unimplemented action executable.</p>
 */
public final class AiToolPermissionSupport {

    private static final Set<AiToolPermission> SUPPORTED = Collections.unmodifiableSet(
            EnumSet.of(AiToolPermission.WORKSPACE_READ));

    private AiToolPermissionSupport() {
    }

    public static boolean isSupported(@Nullable AiToolPermission permission) {
        return permission != null && SUPPORTED.contains(permission);
    }

    /** Unmodifiable snapshot of the permissions backed by implemented tools. */
    @NonNull
    public static Set<AiToolPermission> supported() {
        return SUPPORTED;
    }
}
