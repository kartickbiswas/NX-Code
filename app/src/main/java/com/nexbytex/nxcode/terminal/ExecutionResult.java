package com.nexbytex.nxcode.terminal;

/** Result of asking the terminal service to run or control a command. */
public enum ExecutionResult {
    STARTED,
    STOP_REQUESTED,
    REJECTED_NO_SESSION,
    REJECTED_EMPTY,
    REJECTED_POLICY,
    REJECTED_ALREADY_RUNNING,
    REJECTED_NOT_RUNNING
}
