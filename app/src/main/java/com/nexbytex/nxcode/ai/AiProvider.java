package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * A source of AI completions: a future local model, a remote API, or a test
 * fake. Implementations are stateless with respect to requests — all lifecycle
 * handling (state, cancellation, callback ordering) is owned by
 * {@link AiExecutor}.
 *
 * <p>Contract:</p>
 * <ul>
 *   <li>{@link #execute(AiRequest, AiProviderObserver, AiCancellationToken)} is
 *       called on the executor's worker thread; it may block.</li>
 *   <li>Report exactly one terminal outcome through the observer
 *       ({@code onCompleted} or {@code onFailed}); zero or more text deltas may
 *       precede it.</li>
 *   <li>Before returning, check {@link AiCancellationToken#isCancelled()} and
 *       stop producing work; events emitted after cancellation are dropped by
 *       the executor.</li>
 *   <li>Never log or embed secrets (API keys, tokens) in messages, errors or
 *       exceptions — {@link AiErrors#sanitize(String)} is applied to reported
 *       failures, but providers should not leak secrets in the first place.</li>
 * </ul>
 */
public interface AiProvider {

    /** Stable identifier, e.g. {@code "local.llama"} or {@code "remote.openai"}. */
    @NonNull
    String getId();

    /** Human-readable name for settings and status UI. */
    @NonNull
    String getDisplayName();

    @NonNull
    AiProviderCapabilities getCapabilities();

    /**
     * Whether the provider can serve requests right now (model downloaded,
     * credentials configured, service reachable). Unavailable providers are
     * surfaced explicitly instead of hanging or crashing.
     */
    boolean isAvailable();

    void execute(@NonNull AiRequest request,
                 @NonNull AiProviderObserver observer,
                 @NonNull AiCancellationToken cancellation);

    /**
     * Models this provider offers, in display order. Empty when the provider
     * has no model selection (the local on-device model is one fixed file).
     * Providers with a live model catalog may return their curated fallback
     * here; the contract never implies a network call.
     */
    @NonNull
    default List<AiModel> getModels() {
        return Collections.emptyList();
    }

    /**
     * Whether this provider needs a stored secret before it can run. Settings
     * uses this to show or hide the API-key row instead of guessing from the
     * provider id, and the row must never appear for the local model.
     */
    default boolean requiresCredential() {
        return false;
    }

    /**
     * Model used when a request does not name one, or {@code null} when the
     * provider has no configurable default.
     */
    @Nullable
    default String getDefaultModelId() {
        List<AiModel> models = getModels();
        return models.isEmpty() ? null : models.get(0).getId();
    }

    /**
     * Whether {@link #getModels()} can be refreshed from the provider. Settings
     * shows the refresh action only when this is true; refreshing never runs on
     * the main thread.
     */
    default boolean supportsModelRefresh() {
        return false;
    }
}
