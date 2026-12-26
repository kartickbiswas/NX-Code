package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Runs requests against registered providers and owns each request's lifecycle:
 * state transitions, ordered listener events, cancellation and cleanup.
 *
 * <p>Threading: {@code submit} hands the work to the worker executor (a
 * dedicated single background thread when none is injected); listeners are
 * always invoked through the injected callback executor (the main thread in the
 * app, direct in tests). Event order per request is strict:
 * {@code STARTED → TEXT_DELTA* → COMPLETED | FAILED | CANCELLED}, and the
 * terminal event is delivered exactly once.</p>
 *
 * <p>Cancellation: {@link AiExecution#cancel()} flips the request's token and,
 * if no terminal state was reached yet, immediately transitions to
 * {@code CANCELLED}; the worker's later callbacks are dropped. Providers must
 * poll the token to stop burning CPU/network.</p>
 *
 * <p>Cleanup: {@link #shutdown()} rejects new submissions, lets the owned
 * worker drain its queue and terminates it; an injected worker is left alone.
 * The method is idempotent.</p>
 */
public final class AiExecutor implements AutoCloseable {

    private final AiProviderRegistry registry;
    private final Executor worker;
    @Nullable
    private final ExecutorService ownedWorker;
    private final Executor callbackExecutor;
    private volatile boolean shutdown;

    /**
     * @param workerExecutor   executor running provider code; {@code null}
     *                         creates an owned single background thread
     * @param callbackExecutor executor delivering listener events
     */
    public AiExecutor(@NonNull AiProviderRegistry registry,
                      @Nullable Executor workerExecutor,
                      @NonNull Executor callbackExecutor) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor, "callbackExecutor");
        if (workerExecutor == null) {
            this.ownedWorker = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nx-ai-worker");
                thread.setDaemon(true);
                return thread;
            });
            this.worker = this.ownedWorker;
        } else {
            this.ownedWorker = null;
            this.worker = workerExecutor;
        }
    }

    /**
     * Submits a request and returns its handle. Events arrive on the callback
     * executor through {@code listener}.
     *
     * @throws IllegalStateException    after {@link #shutdown()}
     * @throws RejectedExecutionException when an injected worker refuses the task;
     *         the returned handle still delivers a terminal {@code FAILED} event
     */
    @NonNull
    public AiExecution submit(@NonNull AiRequest request, @NonNull AiStreamListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        if (shutdown) {
            throw new IllegalStateException("AiExecutor has been shut down");
        }
        AiRequestExecution execution =
                new AiRequestExecution(request.getId(), listener, callbackExecutor);
        try {
            worker.execute(() -> execution.run(request, registry));
        } catch (RejectedExecutionException rejected) {
            execution.failBeforeStart(AiError.wrap(
                    AiErrorCode.EXECUTION_FAILED, "AI worker rejected the request", rejected));
        }
        return execution;
    }

    /** Idempotent; see the class documentation for the exact semantics. */
    public void shutdown() {
        shutdown = true;
        if (ownedWorker != null) {
            ownedWorker.shutdown();
        }
    }

    @Override
    public void close() {
        shutdown();
    }
}
