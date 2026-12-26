package com.nexbytex.nxcode.terminal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Baseline policy: user-typed commands are allowed, agent-requested commands are
 * denied until an explicit agent permission layer exists. This guarantees the agent
 * can never silently execute shell commands.
 */
public final class DefaultTerminalPermissionPolicy implements TerminalPermissionPolicy {

    private final String agentDenialReason;

    public DefaultTerminalPermissionPolicy(@NonNull String agentDenialReason) {
        this.agentDenialReason = agentDenialReason;
    }

    @Nullable
    @Override
    public String denyReason(@NonNull String command, @NonNull CommandSource source) {
        if (source == CommandSource.AGENT) {
            return agentDenialReason;
        }
        return null;
    }
}
