package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Runs context assembly off the calling thread — assembly performs SAF reads
 * and must never block the Android main thread. Threading mirrors
 * {@code AiExecutor}: a background executor runs the work, a callback executor
 * delivers the result (the main thread in the app, direct in tests).
 *
 * <p>Cancellation: {@link #submit} returns the per-call token; cancelling it
 * makes the assembler stop reading further sources and the delivered result is
 * marked cancelled. An owned worker (when no background executor is injected)
 * is a named daemon thread and is shut down by {@link #shutdown()}.</p>
 */
public final class AiContextRunner implements AutoCloseable {

    /** Receives exactly one assembled result per submitted job. */
    public interface Callback {
        void onContext(@NonNull AssembledAiContext context);
    }

    private final AiContextAssembler assembler;
    private final Executor background;
    @Nullable
    private final ExecutorService ownedWorker;
    private final Executor callbackExecutor;
    private volatile boolean shutdown;

    /**
     * @param assembler       performs the assembly; {@code null} uses defaults
     * @param backgroundExecutor executor running assembly; {@code null} creates
     *                           an owned single daemon thread
     * @param callbackExecutor   executor delivering results; {@code null}
     *                           delivers directly on the worker
     */
    public AiContextRunner(@Nullable AiContextAssembler assembler,
                           @Nullable Executor backgroundExecutor,
                           @Nullable Executor callbackExecutor) {
        this.assembler = assembler == null ? new AiContextAssembler() : assembler;
        this.callbackExecutor = callbackExecutor == null ? Runnable::run : callbackExecutor;
        if (backgroundExecutor == null) {
            this.ownedWorker = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nx-ai-context");
                thread.setDaemon(true);
                return thread;
            });
            this.background = this.ownedWorker;
        } else {
            this.ownedWorker = null;
            this.background = backgroundExecutor;
        }
    }

    /** Runner with default limits and an owned background thread. */
    public AiContextRunner() {
        this(null, null, null);
    }

    /**
     * Submits an assembly job; the result arrives on the callback executor.
     *
     * @throws IllegalStateException    after {@link #shutdown()}
     * @throws RejectedExecutionException when an injected background executor
     *         refuses the job (no result will be delivered)
     */
    @NonNull
    public AiCancellationToken submit(@NonNull List<? extends AssemblableContextSource> sources,
                                      @Nullable String workspaceId,
                                      @NonNull Callback callback) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(callback, "callback");
        if (shutdown) {
            throw new IllegalStateException("AiContextRunner has been shut down");
        }
        AiCancellationToken cancellation = new AiCancellationToken();
        try {
            background.execute(() -> {
                AssembledAiContext context =
                        assembler.assemble(sources, workspaceId, cancellation);
                callbackExecutor.execute(() -> callback.onContext(context));
            });
        } catch (RejectedExecutionException rejected) {
            throw new IllegalStateException("The AI context worker rejected the job", rejected);
        }
        return cancellation;
    }

    /** Idempotent; see the class documentation. */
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
