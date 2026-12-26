package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

/** Shared mapping between a workspace id and its real (POSIX) terminal mirror directory. */
final class TerminalWorkspacePaths {

    /** Snapshot file inside the mirror; never synchronized to the workspace. */
    static final String SYNC_STATE_FILE = ".nxcode-terminal-sync";

    /** Prefix of directories that keep mirror files recovered after a root change. */
    static final String RECOVERED_PREFIX = ".nxcode-recovered-";

    private TerminalWorkspacePaths() {
    }

    @NonNull
    static File mirrorDirectory(@NonNull File baseDir, @NonNull String workspaceId) {
        return new File(baseDir, dirNameFor(workspaceId));
    }

    @NonNull
    static String dirNameFor(@Nullable String workspaceId) {
        if (workspaceId == null || workspaceId.isEmpty()) {
            return "default";
        }
        String safe = workspaceId.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.isEmpty() ? "default" : safe;
    }

    static boolean isInternalName(@NonNull String name) {
        return name.equals(SYNC_STATE_FILE)
                || name.startsWith(SYNC_STATE_FILE + ".tmp")
                || name.startsWith(".nxcode-tmp-")
                || name.startsWith(RECOVERED_PREFIX);
    }
}
