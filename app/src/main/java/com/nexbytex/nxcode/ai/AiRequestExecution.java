package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Package-private state machine behind {@link AiExecution}. Owns the guarantee
 * that state transitions and listener events are strictly ordered and the
 * terminal event is delivered exactly once: the state field and every event
 * post happen under one lock, so a cancellation can never interleave between
 * "still running" and "post delta", and events posted through a serial
 * callback executor keep their intended order.
 */
final class AiRequestExecution implements AiExecution {

    private final Object lock = new Object();
    private final String requestId;
    private final AiStreamListener listener;
    private final Executor callbackExecutor;
    private final AiCancellationToken token = new AiCancellationToken();

    private AiRequestState state = AiRequestState.IDLE;
    private boolean terminalEventSent;

    AiRequestExecution(@NonNull String requestId,
                       @NonNull AiStreamListener listener,
                       @NonNull Executor callbackExecutor) {
        this.requestId = Objects.requireNonNull(requestId, "requestId");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor, "callbackExecutor");
    }

    @NonNull
    @Override
    public String getRequestId() {
        return requestId;
    }

    @NonNull
    @Override
    public AiRequestState getState() {
        synchronized (lock) {
            return state;
        }
    }

    @Override
    public void cancel() {
        token.cancel();
        finish(AiRequestState.CANCELLED, AiStreamEvent.cancelled());
    }

    @NonNull
    AiCancellationToken getToken() {
        return token;
    }

    /** Worker entry: resolves the provider, then runs it. */
    void run(@NonNull AiRequest request, @NonNull AiProviderRegistry registry) {
        AiProvider provider = registry.find(request.getProviderId());
        if (provider == null) {
            AiDiagnostics.failure(request.getProviderId(), "resolve", 0,
                    AiErrorCode.PROVIDER_NOT_FOUND, null);
            finish(AiRequestState.FAILED, AiStreamEvent.failed(AiError.of(
                    AiErrorCode.PROVIDER_NOT_FOUND,
                    "No AI provider registered with id \"" + request.getProviderId() + "\"")));
            return;
        }
        if (!provider.isAvailable()) {
            AiDiagnostics.failure(provider.getId(), "resolve", 0,
                    AiErrorCode.PROVIDER_UNAVAILABLE, null);
            finish(AiRequestState.FAILED, AiStreamEvent.failed(AiError.of(
                    AiErrorCode.PROVIDER_UNAVAILABLE,
                    "AI provider \"" + provider.getId() + "\" is not available")));
            return;
        }
        if (!beginRunning()) {
            return; // Cancelled while queued; the CANCELLED event is already out.
        }
        ForwardingObserver observer = new ForwardingObserver(request, provider);
        try {
            provider.execute(request, observer, token);
        } catch (RuntimeException failure) {
            AiDiagnostics.failure(provider.getId(), "execute", 0,
                    AiErrorCode.EXECUTION_FAILED, failure);
            finish(AiRequestState.FAILED, AiStreamEvent.failed(AiError.wrap(
                    AiErrorCode.EXECUTION_FAILED,
                    "AI provider \"" + provider.getId() + "\" failed", failure)));
            return;
        }
        if (!observer.reportedTerminal && !isTerminal()) {
            AiDiagnostics.failure(provider.getId(), "execute", 0,
                    AiErrorCode.EXECUTION_FAILED, null);
            finish(AiRequestState.FAILED, AiStreamEvent.failed(AiError.of(
                    AiErrorCode.EXECUTION_FAILED,
                    "AI provider \"" + provider.getId()
                            + "\" returned without reporting a terminal result")));
        }
    }

    /**
     * Fails a submission that never reached the worker (for example a rejected
     * task after executor shutdown).
     */
    void failBeforeStart(@NonNull AiError error) {
        finish(AiRequestState.FAILED, AiStreamEvent.failed(error));
    }

    // ------------------------------------------------------------------ internals

    /**
     * Forwards provider callbacks, dropping anything after a terminal state.
     * The provider contract now allows {@code execute} to return whether it
     * reported a terminal outcome.
     */
    private final class ForwardingObserver implements AiProviderObserver {

        private final AiRequest request;
        private final AiProvider provider;
        private volatile boolean reportedTerminal;

        private ForwardingObserver(@NonNull AiRequest request, @NonNull AiProvider provider) {
            this.request = request;
            this.provider = provider;
        }

        @Override
        public void onTextDelta(@NonNull String delta) {
            synchronized (lock) {
                if (state == AiRequestState.RUNNING) {
                    post(AiStreamEvent.textDelta(delta));
                }
            }
        }

        @Override
        public void onCompleted(@NonNull String text, @NonNull AiFinishReason finishReason) {
            reportedTerminal = true;
            AiResponse response = new AiResponse(
                    request.getId(), provider.getId(), text, finishReason);
            finish(AiRequestState.COMPLETED, AiStreamEvent.completed(response));
        }

        @Override
        public void onFailed(@NonNull AiError error) {
            reportedTerminal = true;
            finish(AiRequestState.FAILED, AiStreamEvent.failed(error));
        }
    }

    private boolean beginRunning() {
        synchronized (lock) {
            if (state != AiRequestState.IDLE) {
                return false;
            }
            state = AiRequestState.RUNNING;
            post(AiStreamEvent.started());
            return true;
        }
    }

    private boolean isTerminal() {
        synchronized (lock) {
            return state.isTerminal();
        }
    }

    private void finish(@NonNull AiRequestState terminalState, @NonNull AiStreamEvent event) {
        synchronized (lock) {
            if (state.isTerminal() || terminalEventSent) {
                return;
            }
            state = terminalState;
            terminalEventSent = true;
            post(event);
        }
    }

    /** Must be called while holding {@link #lock}. */
    private void post(@NonNull AiStreamEvent event) {
        callbackExecutor.execute(() -> listener.onEvent(event));
    }
}
