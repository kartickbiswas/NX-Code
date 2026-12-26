package com.nexbytex.nxcode.ui.ai;

/** Lifecycle of an agent task as reported by the future AgentService. */
public enum AgentStatus {
    IDLE,
    RUNNING,
    WAITING_CONFIRMATION,
    COMPLETED,
    FAILED,
    STOPPED
}
