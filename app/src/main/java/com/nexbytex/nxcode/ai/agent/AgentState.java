package com.nexbytex.nxcode.ai.agent;

/**
 * Explicit agent states (AGENTS.md §22).
 *
 * <p>The task lifecycle is {@code IDLE → RUNNING → COMPLETED | CANCELLED |
 * FAILED}; {@link #WAITING_FOR_APPROVAL} is a session overlay shown while a
 * user-invoked tool waits for the user's grant/deny decision (it is not a task
 * state, because tool approval happens between provider turns, after a task
 * has already completed). Terminal states are absorbing.</p>
 */
public enum AgentState {
    IDLE,
    RUNNING,
    WAITING_FOR_APPROVAL,
    COMPLETED,
    CANCELLED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }

    /** Whether a task may legally move from {@code from} to {@code to}. */
    public static boolean canTransition(AgentState from, AgentState to) {
        if (from == null || to == null) {
            return false;
        }
        if (from.isTerminal()) {
            return false;
        }
        if (from == IDLE) {
            return to == RUNNING;
        }
        // RUNNING
        return to == COMPLETED || to == CANCELLED || to == FAILED;
    }
}
