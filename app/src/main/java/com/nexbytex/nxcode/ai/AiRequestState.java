package com.nexbytex.nxcode.ai;

/**
 * Lifecycle state of one submitted request.
 *
 * <p>Legal transitions: {@code IDLE → RUNNING → COMPLETED | CANCELLED | FAILED},
 * with the shortcut {@code IDLE → CANCELLED} when a queued request is cancelled
 * before a worker starts it. Terminal states are final; further transitions are
 * ignored.</p>
 */
public enum AiRequestState {
    IDLE,
    RUNNING,
    COMPLETED,
    CANCELLED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }
}
