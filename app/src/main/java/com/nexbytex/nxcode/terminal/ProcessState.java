package com.nexbytex.nxcode.terminal;

/** Lifecycle of the process owned by a {@link TerminalSession}. */
public enum ProcessState {
    IDLE,
    RUNNING,
    COMPLETED,
    FAILED,
    INTERRUPTED
}
