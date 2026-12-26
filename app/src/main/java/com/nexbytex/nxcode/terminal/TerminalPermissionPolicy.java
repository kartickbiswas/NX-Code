package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Decides whether a command may be executed for a given source. */
public interface TerminalPermissionPolicy {

    /** Returns {@code null} when the command is allowed, otherwise a denial reason. */
    @Nullable
    String denyReason(@NonNull String command, @NonNull CommandSource source);
}
