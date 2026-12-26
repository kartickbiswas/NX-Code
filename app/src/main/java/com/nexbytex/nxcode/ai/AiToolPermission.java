package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The known agent-tool permission set (AGENTS.md §23). Every tool declares the
 * permissions it requires; {@link AiToolRunner} refuses to invoke the tool
 * unless the active {@link AiToolPermissionPolicy} grants all of them, so an
 * ungranted tool never executes — not even to fail.
 *
 * <p>Stored as identifier strings for forward-compat, mirroring
 * {@code PluginPermission}; conversion happens through {@link #fromId(String)}.</p>
 */
public enum AiToolPermission {
    /** Read files and metadata inside the open workspace. */
    WORKSPACE_READ("workspace.read"),
    /** Modify existing files inside the open workspace. */
    WORKSPACE_WRITE("workspace.write"),
    /** Create new files or folders inside the open workspace. */
    WORKSPACE_CREATE("workspace.create"),
    /** Delete files or folders inside the open workspace. */
    WORKSPACE_DELETE("workspace.delete"),
    /** Run a command in the terminal (subject to the terminal's own policy too). */
    TERMINAL_EXECUTE("terminal.execute"),
    /** Perform network requests from a tool invocation. */
    NETWORK_ACCESS("network.access");

    private final String id;

    AiToolPermission(@NonNull String id) {
        this.id = id;
    }

    @NonNull
    public String getId() {
        return id;
    }

    /** Parses a permission identifier; {@code null} when unknown. */
    @Nullable
    public static AiToolPermission fromId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (AiToolPermission permission : values()) {
            if (permission.id.equals(id)) {
                return permission;
            }
        }
        return null;
    }

    public static boolean isKnownId(@Nullable String id) {
        return fromId(id) != null;
    }
}
