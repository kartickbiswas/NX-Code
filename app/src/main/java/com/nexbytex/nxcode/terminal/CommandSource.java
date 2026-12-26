package com.nexbytex.nxcode.terminal;

/**
 * Who requested a command. The terminal permission policy treats the two sources
 * differently; agent requests must pass through the permission layer.
 */
public enum CommandSource {
    USER,
    AGENT
}
