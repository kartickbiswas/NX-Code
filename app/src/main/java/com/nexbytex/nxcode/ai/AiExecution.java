package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

/**
 * Handle of one submitted request: lets the app read its state and cancel it
 * from any thread. Returned by {@link AiExecutor#submit}.
 */
public interface AiExecution {

    @NonNull
    String getRequestId();

    @NonNull
    AiRequestState getState();

    /**
     * Requests cancellation. Idempotent, safe from any thread. When the request
     * has not reached a terminal state yet, the listener receives a single
     * {@code CANCELLED} event and the state becomes {@code CANCELLED}; events
     * emitted afterwards are dropped. Cancelling an already-finished request
     * does nothing.
     */
    void cancel();
}
