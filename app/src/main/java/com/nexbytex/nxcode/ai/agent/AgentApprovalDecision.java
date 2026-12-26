package com.nexbytex.nxcode.ai.agent;

/**
 * The user's side of an approval prompt. Exactly one of {@link #grant()} or
 * {@link #deny()} takes effect (first call wins, later calls are no-ops), and
 * it may be called from any thread.
 */
public interface AgentApprovalDecision {

    /**
     * The user explicitly grants the missing permissions listed on the
     * request. Only those permissions are added to the policy, and only after
     * this call — the agent never grants anything on its own.
     */
    void grant();

    /** The user refuses; the tool is not executed. */
    void deny();
}
