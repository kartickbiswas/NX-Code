package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Per-request cancellation flag. Created by {@link AiExecutor} for every
 * submission; providers poll it (and block on it, if convenient) to stop work
 * early. {@link #cancel()} is idempotent and safe from any thread.
 */
public final class AiCancellationToken {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void cancel() {
        cancelled.set(true);
    }

    @NonNull
    @Override
    public String toString() {
        return "AiCancellationToken{cancelled=" + cancelled.get() + "}";
    }
}
