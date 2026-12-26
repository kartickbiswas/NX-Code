package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;

/**
 * Approval boundary presented to the user (a future permission dialog drives
 * this). Without an attached handler, every approval is <b>denied</b> — the
 * agent never grants permissions by itself, and a missing UI never means
 * "allow".
 */
public interface AgentApprovalHandler {

    /**
     * Called when an explicit user-invoked tool call needs permissions the
     * policy has not granted. Implementations must eventually call exactly one
     * of the decision's methods (from any thread).
     */
    void onApprovalRequest(@NonNull AgentApprovalRequest request,
                           @NonNull AgentApprovalDecision decision);
}
