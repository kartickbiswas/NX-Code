package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiExecution;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiStreamEvent;

import java.util.Objects;

/**
 * Runs at most one chat request at a time and turns its ordered event stream
 * into UI-friendly callbacks.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>{@link #send} returns {@code false} while another request is active, so
 *       a double tap cannot start two generations.</li>
 *   <li>{@link #cancel} cancels the active execution (or the submission being
 *       handed to the executor) exactly once.</li>
 *   <li>Events from a finished request are ignored, including any late delta
 *       that would otherwise overwrite final text.</li>
 *   <li>Partial text is preserved on failure and cancellation; the caller
 *       decides how to present it.</li>
 * </ul>
 *
 * <p>Callbacks run on whatever thread the {@link AiExecutor} uses; the app
 * injects the main thread, so listeners may touch view state.</p>
 */
public final class AiChatSession {

    /** Receives the human-visible outcome of the active request. */
    public interface Listener {
        /** A text fragment arrived; {@code accumulatedText} is the full text so far. */
        void onText(long messageId, @NonNull String accumulatedText);

        /** The request completed with {@code text} (possibly empty). */
        void onCompleted(long messageId, @NonNull String text);

        /** The request failed; partial output may be present. */
        void onFailed(long messageId, @Nullable String partialText, @NonNull AiError error);

        /** The request was cancelled; partial output may be present. */
        void onCancelled(long messageId, @Nullable String partialText);
    }

    private enum Action {
        NONE,
        TEXT,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    private final AiExecutor executor;
    private final Object lock = new Object();
    private final StringBuilder buffer = new StringBuilder();

    @Nullable
    private AiExecution active;
    private long generation;
    private long messageId;
    private boolean finished;
    private boolean submitting;
    private boolean cancelRequested;

    public AiChatSession(@NonNull AiExecutor executor) {
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    public boolean isRunning() {
        synchronized (lock) {
            return active != null;
        }
    }

    /**
     * Starts {@code request}, reporting under {@code assistantMessageId}.
     *
     * @return {@code false} when a request is already running; the request is
     *         then not submitted
     */
    public boolean send(@NonNull AiRequest request,
                        long assistantMessageId,
                        @NonNull Listener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        synchronized (lock) {
            if (active != null || submitting) {
                return false;
            }
            submitting = true;
            cancelRequested = false;
            finished = false;
            messageId = assistantMessageId;
            buffer.setLength(0);
            long token = ++generation;
            AiExecution execution;
            try {
                execution = executor.submit(request,
                        event -> deliver(token, listener, event));
            } catch (RuntimeException rejected) {
                // Executor shut down or otherwise unable to accept the request.
                submitting = false;
                finished = true;
                throw rejected;
            }
            submitting = false;
            if (finished) {
                active = null;
            } else {
                active = execution;
                if (cancelRequested) {
                    execution.cancel();
                }
            }
            return true;
        }
    }

    /** Cancels the running request; no-op when idle. Idempotent. */
    public void cancel() {
        AiExecution target;
        synchronized (lock) {
            target = active;
            if (target == null && submitting) {
                cancelRequested = true;
            }
        }
        if (target != null) {
            target.cancel();
        }
    }

    private void deliver(long token,
                         @NonNull Listener listener,
                         @NonNull AiStreamEvent event) {
        Action action;
        long id;
        String text = null;
        AiError error = null;
        synchronized (lock) {
            if (token != generation || finished) {
                return; // stale or late event
            }
            switch (event.getKind()) {
                case STARTED:
                    return;
                case TEXT_DELTA:
                    String delta = event.getText();
                    if (delta == null || delta.isEmpty()) {
                        return;
                    }
                    buffer.append(delta);
                    id = messageId;
                    text = buffer.toString();
                    action = Action.TEXT;
                    break;
                case COMPLETED:
                    finished = true;
                    active = null;
                    id = messageId;
                    if (buffer.length() > 0) {
                        text = buffer.toString();
                    } else if (event.getResponse() != null) {
                        text = event.getResponse().getText();
                    } else {
                        text = "";
                    }
                    action = Action.COMPLETED;
                    break;
                case FAILED:
                    finished = true;
                    active = null;
                    id = messageId;
                    text = buffer.length() > 0 ? buffer.toString() : null;
                    error = event.getError();
                    action = Action.FAILED;
                    break;
                case CANCELLED:
                    finished = true;
                    active = null;
                    id = messageId;
                    text = buffer.length() > 0 ? buffer.toString() : null;
                    action = Action.CANCELLED;
                    break;
                default:
                    return;
            }
        }
        // Deliver outside the lock: listeners update LiveData/views and must
        // never be able to block or re-enter the session state machine.
        switch (action) {
            case TEXT:
                listener.onText(id, Objects.requireNonNull(text));
                break;
            case COMPLETED:
                listener.onCompleted(id, Objects.requireNonNull(text));
                break;
            case FAILED:
                listener.onFailed(id, text, Objects.requireNonNull(error));
                break;
            case CANCELLED:
                listener.onCancelled(id, text);
                break;
            case NONE:
            default:
                break;
        }
    }
}
