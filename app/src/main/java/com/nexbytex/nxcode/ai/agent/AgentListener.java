package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;

/**
 * Receives an agent turn's updates. Updates arrive on the session's callback
 * executor (the main thread in the app, direct in tests) in order, and stop
 * permanently once the turn reaches a terminal state — exactly one final
 * {@code STATE_CHANGED} update carries the terminal state.
 */
public interface AgentListener {

    void onUpdate(@NonNull AgentUpdate update);
}
