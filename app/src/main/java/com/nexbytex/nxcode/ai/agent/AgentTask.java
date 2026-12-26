package com.nexbytex.nxcode.ai.agent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiExecution;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Handle of one agent task (one provider turn plus its tool budget). Owns the
 * task's {@link AgentState} machine — transitions are validated
 * ({@link AgentState#canTransition}), terminal states are absorbing — and its
 * cancellation token, which is shared with the underlying request execution.
 *
 * <p>{@code cancel()} is idempotent and safe from any thread: it flips the
 * token, cancels the in-flight execution if one exists, and the session
 * delivers exactly one terminal {@code STATE_CHANGED} update.</p>
 */
public final class AgentTask {

    private static final AtomicLong COUNTER = new AtomicLong();

    private final String id;
    private final AiCancellationToken cancellation = new AiCancellationToken();
    private final Object lock = new Object();

    private AgentState state = AgentState.IDLE;
    @Nullable
    private AiError lastError;
    private int iterations;
    private int toolCalls;
    @Nullable
    private AssembledAiContext context;
    @Nullable
    private AiExecution execution;
    @Nullable
    private ScheduledFuture<?> timeoutFuture;
    private boolean timedOut;

    AgentTask() {
        this.id = "task-" + COUNTER.incrementAndGet();
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public AgentState getState() {
        synchronized (lock) {
            return state;
        }
    }

    /** Structured failure for a FAILED task; {@code null} otherwise. */
    @Nullable
    public AiError getLastError() {
        synchronized (lock) {
            return lastError;
        }
    }

    /** Provider iterations performed (or in progress) for this task. */
    public int getIterations() {
        synchronized (lock) {
            return iterations;
        }
    }

    /** User-invoked tool calls attempted against this task's budget. */
    public int getToolCalls() {
        synchronized (lock) {
            return toolCalls;
        }
    }

    /** Assembled Step 9 context for this task; {@code null} when none was supplied. */
    @Nullable
    public AssembledAiContext getAssembledContext() {
        synchronized (lock) {
            return context;
        }
    }

    /**
     * Requests cancellation. Idempotent, safe from any thread; the terminal
     * {@code CANCELLED} update is delivered by the session.
     */
    public void cancel() {
        cancellation.cancel();
        AiExecution inFlight;
        synchronized (lock) {
            inFlight = execution;
        }
        if (inFlight != null) {
            inFlight.cancel();
        }
    }

    // ------------------------------------------------------- session internals

    @NonNull
    AiCancellationToken getCancellation() {
        return cancellation;
    }

    /** Attempts the state transition; returns false when illegal or already applied. */
    boolean transition(@NonNull AgentState to) {
        synchronized (lock) {
            if (state == to || !AgentState.canTransition(state, to)) {
                return false;
            }
            state = to;
            return true;
        }
    }

    /**
     * Atomic exactly-once terminal transition: moves to {@code terminal} and
     * records {@code error} under one lock. Returns {@code false} when the
     * transition is illegal (including "already terminal"), in which case the
     * error is NOT recorded — so racing finishers can never double-deliver a
     * terminal state or overwrite the winner's error.
     */
    boolean finish(@NonNull AgentState terminal, @Nullable AiError error) {
        synchronized (lock) {
            if (state == terminal || !AgentState.canTransition(state, terminal)) {
                return false;
            }
            state = terminal;
            lastError = error;
            return true;
        }
    }

    void setError(@Nullable AiError error) {
        synchronized (lock) {
            lastError = error;
        }
    }

    boolean beginIteration() {
        synchronized (lock) {
            iterations++;
            return true;
        }
    }

    /** Increments and returns whether the call is still within the budget. */
    boolean tryConsumeToolCall(int maxToolCalls) {
        synchronized (lock) {
            if (toolCalls >= maxToolCalls) {
                return false;
            }
            toolCalls++;
            return true;
        }
    }

    void setContext(@Nullable AssembledAiContext assembled) {
        synchronized (lock) {
            context = assembled;
        }
    }

    void setExecution(@Nullable AiExecution inFlight) {
        synchronized (lock) {
            execution = inFlight;
        }
    }

    @Nullable
    AiExecution getExecution() {
        synchronized (lock) {
            return execution;
        }
    }

    void setTimeoutFuture(@Nullable ScheduledFuture<?> future) {
        synchronized (lock) {
            timeoutFuture = future;
        }
    }

    /** Cancels the pending timeout; deterministic cleanup after any terminal. */
    void clearTimeout() {
        ScheduledFuture<?> future;
        synchronized (lock) {
            future = timeoutFuture;
            timeoutFuture = null;
        }
        if (future != null) {
            future.cancel(false);
        }
    }

    void markTimedOut() {
        synchronized (lock) {
            timedOut = true;
        }
    }

    /** True when the task was stopped by its time limit (a FAILED outcome). */
    public boolean isTimedOut() {
        synchronized (lock) {
            return timedOut;
        }
    }
}
