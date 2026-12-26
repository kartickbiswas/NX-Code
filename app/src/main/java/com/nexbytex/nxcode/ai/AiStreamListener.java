package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * Receives the ordered event stream of one request. All events of a request are
 * delivered in order through the executor's callback executor; a terminal event
 * is delivered exactly once. Implement what you need; unused methods can stay
 * empty (this is a plain interface so implementations remain explicit).
 */
public interface AiStreamListener {

    void onEvent(@NonNull AiStreamEvent event);
}
