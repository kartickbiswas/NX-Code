package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;

/**
 * What the current AI stack can actually do, reported honestly instead of
 * simulated.
 *
 * <p><b>Model-driven tool calling is not supported.</b> No current provider or
 * {@code AiStreamEvent} exposes structured tool requests (the stream kinds are
 * STARTED/TEXT_DELTA/COMPLETED/FAILED/CANCELLED and
 * {@code AiProviderCapabilities} has no tool-calling flag). The agent
 * therefore never parses ordinary model text looking for "tool calls" and
 * never pretends the model invoked a tool.</p>
 *
 * <p>User-invoked tool execution <i>is</i> supported: the user selects a
 * registered tool, arguments are validated, permissions are checked
 * deny-by-default, and the result is recorded into the bounded conversation so
 * the next turn can use it.</p>
 */
public final class AgentCapabilities {

    private final boolean userInvokedToolsSupported;

    AgentCapabilities(boolean userInvokedToolsSupported) {
        this.userInvokedToolsSupported = userInvokedToolsSupported;
    }

    @NonNull
    public static AgentCapabilities current() {
        return new AgentCapabilities(true);
    }

    /** Always {@code false} with today's providers; see the class docs. */
    public boolean isModelDrivenToolCallingSupported() {
        return false;
    }

    public boolean isUserInvokedToolExecutionSupported() {
        return userInvokedToolsSupported;
    }

    @NonNull
    @Override
    public String toString() {
        return "AgentCapabilities{modelDrivenTools=false, userInvokedTools="
                + userInvokedToolsSupported + "}";
    }
}
