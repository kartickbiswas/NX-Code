package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiProviderObserver;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.context.AiContextRenderer;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The first concrete {@link AiProvider}: on-device inference with no remote
 * API, account or network access.
 *
 * <p>Responsibilities (all policy lives here; the engine sits behind
 * {@link LocalInferenceRuntime}):</p>
 * <ul>
 *   <li><b>Availability</b> — cheap per-request checks (runtime/ABI, model
 *       presence, memory heuristics) surfaced as {@link LocalAiAvailability};
 *       SHA-256 integrity runs later, at load time, on the worker thread.</li>
 *   <li><b>Serialization</b> — one session lock around load/generate/unload so
 *       concurrent requests can never corrupt model state (the default
 *       executor is single-threaded anyway; the lock also protects injected
 *       multi-threaded workers and shutdown).</li>
 *   <li><b>Cancellation</b> — a watchdog thread polls the request token while
 *       generation blocks and forwards a real interrupt to the runtime when it
 *       supports native cancellation; otherwise the request drains and its
 *       output is dropped (never falsely claiming native stop).</li>
 *   <li><b>Error hygiene</b> — inference-stage failures surface only static
 *       messages or exception class names (never exception messages, which
 *       could embed prompt text); load-stage failures may carry the cause
 *       chain because no prompt exists yet. This class performs no logging.</li>
 *   <li><b>Context</b> — when a request carries Step 9 assembled context, it
 *       is rendered into one leading system message; without context the
 *       message list is forwarded untouched.</li>
 *   <li><b>Lifecycle</b> — models load lazily on first use, one copy at a
 *       time; {@link #unloadModel()} releases native resources on demand;
 *       {@link #shutdown()} cancels in-flight work, unloads and closes the
 *       runtime exactly once.</li>
 *   <li><b>Diagnostics</b> — one numeric/enum-only timing record per executed
 *       request is handed to an injected {@link LocalAiMetricsSink}; this
 *       class itself never logs, and the record carries no prompt, output,
 *       file or credential data.</li>
 * </ul>
 */
public final class LocalAiProvider implements AiProvider {

    /** Stable provider id used by the registry, requests and settings UIs. */
    public static final String ID = "local.ondevice";

    private static final long CANCEL_POLL_MS = 25L;
    private static final int MEMORY_HEADROOM_NUMERATOR = 5;
    private static final int MEMORY_HEADROOM_DENOMINATOR = 4;
    private static final long WATCHDOG_JOIN_MS = 2_000L;

    private final LocalInferenceRuntime runtime;
    private final LocalModelStore store;
    private final LocalModelDescriptor model;
    private final LocalAiDeviceProfile deviceProfile;
    private final AiProviderCapabilities capabilities;
    private final LocalAiMetricsSink metricsSink;

    private final ReentrantLock sessionLock = new ReentrantLock();

    private volatile boolean shutDown;
    /** Guarded by {@link #sessionLock}. */
    private boolean modelLoaded;
    /** Guarded by {@link #sessionLock}; identity of the loaded file snapshot. */
    private String loadedSignature;
    /** Guarded by {@link #sessionLock}; true once runtime resources were released. */
    private boolean resourcesReleased;

    public LocalAiProvider(@NonNull LocalInferenceRuntime runtime,
                           @NonNull LocalModelStore store,
                           @NonNull LocalModelDescriptor model,
                           @NonNull LocalAiDeviceProfile deviceProfile) {
        this(runtime, store, model, deviceProfile, LocalAiMetricsSink.NOOP);
    }

    /**
     * @param metricsSink optional diagnostics consumer; called once per
     *                    executed request with numeric/enum data only. A
     *                    throwing sink never affects inference.
     */
    public LocalAiProvider(@NonNull LocalInferenceRuntime runtime,
                           @NonNull LocalModelStore store,
                           @NonNull LocalModelDescriptor model,
                           @NonNull LocalAiDeviceProfile deviceProfile,
                           @NonNull LocalAiMetricsSink metricsSink) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.store = Objects.requireNonNull(store, "store");
        this.model = Objects.requireNonNull(model, "model");
        this.deviceProfile = Objects.requireNonNull(deviceProfile, "deviceProfile");
        this.metricsSink = Objects.requireNonNull(metricsSink, "metricsSink");
        // Verified for LiteRT-LM: streaming via MessageCallback and real system
        // instructions via ConversationConfig.systemInstruction.
        this.capabilities = AiProviderCapabilities.of(
                runtime.supportsStreaming(), true);
    }

    @NonNull
    @Override
    public String getId() {
        return ID;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return "Local On-Device Model";
    }

    @NonNull
    @Override
    public AiProviderCapabilities getCapabilities() {
        return capabilities;
    }

    /**
     * Honest cancellation reporting: {@code true} only when the active runtime
     * can interrupt native generation ({@code cancelProcess()} for LiteRT-LM).
     * When {@code false}, requests still honor cancellation cooperatively —
     * output stops being delivered immediately and the runtime drains.
     */
    public boolean supportsNativeCancellation() {
        return runtime.supportsNativeCancellation();
    }

    @Override
    public boolean isAvailable() {
        return getAvailability().isReady();
    }

    /** Detailed availability snapshot for status UIs and diagnostics. */
    @NonNull
    public LocalAiAvailability getAvailability() {
        if (shutDown) {
            return LocalAiAvailability.of(LocalAiAvailability.State.SHUT_DOWN);
        }
        if (!runtime.isSupportedOnDevice()) {
            return LocalAiAvailability.of(LocalAiAvailability.State.RUNTIME_UNSUPPORTED);
        }
        if (!runtime.getSupportedFormats().contains(model.getFormat())) {
            return LocalAiAvailability.of(LocalAiAvailability.State.MODEL_INCOMPATIBLE);
        }
        if (!store.isPresent(model)) {
            return LocalAiAvailability.of(LocalAiAvailability.State.MODEL_MISSING);
        }
        if (memoryCheck() != null) {
            return LocalAiAvailability.of(LocalAiAvailability.State.INSUFFICIENT_MEMORY);
        }
        return LocalAiAvailability.ready();
    }

    @Override
    public void execute(@NonNull AiRequest request,
                        @NonNull AiProviderObserver observer,
                        @NonNull AiCancellationToken cancellation) {
        if (cancellation.isCancelled()) {
            return;
        }
        LocalAiAvailability availability = getAvailability();
        if (!availability.isReady()) {
            observer.onFailed(availability.toAiError());
            return;
        }
        if (!acquireSession(cancellation)) {
            return; // Cancelled while queued behind another request.
        }
        // Timing starts after the queue wait: "request start" means execution
        // start, not time spent queued behind another session holder.
        long requestStartNanos = System.nanoTime();
        RequestTiming timing = new RequestTiming();
        AtomicLong firstTokenNanos = new AtomicLong(-1L);
        AtomicInteger deltaCount = new AtomicInteger();
        StringBuilder accumulated = new StringBuilder();
        LocalInferenceRuntime.RuntimeMetrics runtimeMetrics = null;
        Thread watchdog = null;
        try {
            if (shutDown) {
                observer.onFailed(AiError.of(AiErrorCode.PROVIDER_UNAVAILABLE,
                        "The local AI provider has been shut down"));
                return;
            }
            AiError loadError = ensureLoaded(timing);
            if (loadError != null) {
                observer.onFailed(loadError);
                return;
            }
            if (cancellation.isCancelled()) {
                return;
            }
            watchdog = startWatchdog(cancellation);
            try {
                // Step 9: fold assembled workspace/editor context (if any) into
                // the prompt as one leading system message. With no context the
                // message list is passed through unchanged.
                long prepStartNanos = System.nanoTime();
                List<AiMessage> messages = AiContextRenderer.prependToMessages(
                        request.getContext(), request.getMessages());
                timing.promptPrepMillis = elapsedMillis(prepStartNanos);
                LocalInferenceRuntime.RuntimeResult result =
                        runtime.generate(messages, request.getMaxTokens(), delta -> {
                            if (cancellation.isCancelled()) {
                                return;
                            }
                            firstTokenNanos.compareAndSet(-1L, System.nanoTime());
                            deltaCount.incrementAndGet();
                            synchronized (accumulated) {
                                accumulated.append(delta);
                            }
                            observer.onTextDelta(delta);
                        });
                runtimeMetrics = result.getMetrics();
                if (cancellation.isCancelled()) {
                    return; // Executor already reported CANCELLED.
                }
                if (shutDown) {
                    observer.onFailed(AiError.of(AiErrorCode.PROVIDER_UNAVAILABLE,
                            "The local AI provider was shut down while the request was running"));
                    return;
                }
                String text;
                synchronized (accumulated) {
                    text = accumulated.toString();
                }
                String fullText = result.getText().isEmpty() ? text : result.getText();
                observer.onCompleted(fullText, result.isLengthLimited()
                        ? AiFinishReason.LENGTH : AiFinishReason.STOP);
            } catch (Throwable failure) {
                if (cancellation.isCancelled()) {
                    return;
                }
                observer.onFailed(inferenceError(failure));
            } finally {
                stopWatchdog(watchdog);
                watchdog = null;
            }
        } finally {
            sessionLock.unlock();
            // Defensive: never leak the watchdog if an unexpected path skipped it.
            stopWatchdog(watchdog);
            int outputChars;
            synchronized (accumulated) {
                outputChars = accumulated.length();
            }
            // One diagnostic record per executed request, emitted after the
            // session lock is released so a slow sink cannot serialize inference.
            emitMetrics(timing, requestStartNanos, firstTokenNanos.get(),
                    deltaCount.get(), outputChars, runtimeMetrics);
        }
    }

    /**
     * Explicitly unloads the model and releases native resources; the runtime
     * stays usable and reloads on the next request. No-op after
     * {@link #shutdown()}.
     */
    public void unloadModel() {
        sessionLock.lock();
        try {
            if (shutDown || resourcesReleased) {
                return;
            }
            runtime.unload();
            modelLoaded = false;
            loadedSignature = null;
        } finally {
            sessionLock.unlock();
        }
    }

    /**
     * Permanent teardown: flips availability to {@code SHUT_DOWN}, cancels any
     * in-flight generation (so a blocked request unwinds instead of hanging),
     * then unloads the model and closes the runtime exactly once. Idempotent.
     */
    public void shutdown() {
        shutDown = true;
        // Cancel without the session lock: an in-flight generate holds it and
        // must be woken first so it can unwind and release.
        runtime.cancel();
        sessionLock.lock();
        try {
            if (resourcesReleased) {
                return;
            }
            runtime.unload();
            runtime.close();
            resourcesReleased = true;
            modelLoaded = false;
            loadedSignature = null;
        } finally {
            sessionLock.unlock();
        }
    }

    // ---------------------------------------------------------------- internals

    /** Cheap memory gate; {@code null} when the device passes. */
    @Nullable
    private LocalAiAvailability memoryCheck() {
        if (deviceProfile.isLowRamDevice()) {
            return LocalAiAvailability.of(LocalAiAvailability.State.INSUFFICIENT_MEMORY);
        }
        Long estimate = model.getEstimatedMemoryBytes();
        if (estimate != null) {
            // Double math: headroom (1.25x) cannot overflow the way
            // long multiplication would for pathological estimates.
            double required = estimate
                    * ((double) MEMORY_HEADROOM_NUMERATOR / MEMORY_HEADROOM_DENOMINATOR);
            if (deviceProfile.availableMemoryBytes() < required) {
                return LocalAiAvailability.of(LocalAiAvailability.State.INSUFFICIENT_MEMORY);
            }
        }
        return null;
    }

    /** Session lock acquisition that keeps polling the cancellation token. */
    private boolean acquireSession(@NonNull AiCancellationToken cancellation) {
        while (!cancellation.isCancelled()) {
            try {
                if (sessionLock.tryLock(CANCEL_POLL_MS, TimeUnit.MILLISECONDS)) {
                    return true;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * Loads (or re-verifies) the model while holding the session lock.
     *
     * @param timing filled in with cold/warm state, cache probe and load-phase
     *               durations; untouched for a warm request
     * @return {@code null} when ready, or the structured error to report
     */
    @Nullable
    private AiError ensureLoaded(@NonNull RequestTiming timing) {
        File current = store.fileFor(model);
        String signature = signatureOf(current);
        if (modelLoaded && signature.equals(loadedSignature) && store.isPresent(model)) {
            return null;
        }
        // The engine is not loaded for this snapshot, so this is a cold run
        // even if the memory gate below prevents the actual load.
        timing.cold = true;
        LocalAiAvailability memory = memoryCheck();
        if (memory != null) {
            return memory.toAiError();
        }
        // One directory listing right before the cold load: presence only (the
        // cache file name is runtime-internal and need not match this model).
        timing.cacheAtLoad = XnnpackCacheProbe.probe(current);
        try {
            long integrityStartNanos = System.nanoTime();
            try {
                store.requireIntegrity(model);
            } finally {
                timing.integrityMillis = elapsedMillis(integrityStartNanos);
            }
            long loadStartNanos = System.nanoTime();
            try {
                runtime.load(model, current);
            } finally {
                timing.loadMillis = elapsedMillis(loadStartNanos);
            }
            modelLoaded = true;
            loadedSignature = signatureOf(current);
            return null;
        } catch (LocalModelException structured) {
            modelLoaded = false;
            loadedSignature = null;
            if (structured.getReason() == LocalModelException.Reason.MEMORY) {
                return AiError.of(AiErrorCode.PROVIDER_UNAVAILABLE, structured.getMessage());
            }
            // Load stage: no prompt exists yet, so the cause chain is safe.
            return AiError.wrap(AiErrorCode.PROVIDER_UNAVAILABLE,
                    structured.getMessage(), structured.getCause() == null
                            ? structured : structured.getCause());
        } catch (OutOfMemoryError memory2) {
            modelLoaded = false;
            loadedSignature = null;
            return AiError.of(AiErrorCode.PROVIDER_UNAVAILABLE,
                    "Insufficient memory to load the local model");
        } catch (Throwable loadFailure) {
            modelLoaded = false;
            loadedSignature = null;
            return AiError.wrap(AiErrorCode.PROVIDER_UNAVAILABLE,
                    "The local model could not be loaded", loadFailure);
        }
    }

    /**
     * Builds and emits the request's single diagnostic record. Contains only
     * numbers and enums; the record itself carries no prompt or output text.
     */
    private void emitMetrics(@NonNull RequestTiming timing,
                             long requestStartNanos,
                             long firstTokenNanos,
                             int deltaCount,
                             int outputChars,
                             @Nullable LocalInferenceRuntime.RuntimeMetrics runtimeMetrics) {
        long promptPrepMillis = timing.promptPrepMillis;
        LocalAiRequestMetrics.Builder metrics = LocalAiRequestMetrics.builder(
                        timing.cold ? LocalAiRequestMetrics.Mode.COLD
                                : LocalAiRequestMetrics.Mode.WARM)
                .setCacheAtLoad(timing.cacheAtLoad)
                .setIntegrityMillis(timing.integrityMillis)
                .setLoadMillis(timing.loadMillis);
        if (runtimeMetrics != null) {
            long runtimePrepMillis = runtimeMetrics.getPromptPrepMillis();
            if (promptPrepMillis < 0) {
                promptPrepMillis = runtimePrepMillis;
            } else if (runtimePrepMillis >= 0) {
                promptPrepMillis += runtimePrepMillis;
            }
            metrics.setConversationMillis(runtimeMetrics.getConversationCreateMillis())
                    .setFirstCallbackMillis(runtimeMetrics.getFirstCallbackMillis())
                    .setChannelMessageCount(runtimeMetrics.getChannelMessageCount())
                    .setConversationTokens(runtimeMetrics.getConversationTokenCount());
            if (runtimeMetrics.hasTokenMetrics()) {
                metrics.setTokenMetrics(runtimeMetrics.getDecodeTokenCount(),
                        runtimeMetrics.getDecodeTokensPerSecond());
            }
        }
        metrics.setPromptPrepMillis(promptPrepMillis)
                .setFirstTokenMillis(firstTokenNanos < 0
                        ? LocalAiRequestMetrics.NOT_MEASURED
                        : TimeUnit.NANOSECONDS.toMillis(firstTokenNanos - requestStartNanos))
                .setTotalMillis(elapsedMillis(requestStartNanos))
                .setOutputChars(outputChars)
                .setDeltaCount(deltaCount);
        try {
            metricsSink.onRequestMetrics(metrics.build());
        } catch (RuntimeException ignored) {
            // Diagnostics must never affect inference.
        }
    }

    private static long elapsedMillis(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    /** Mutable per-request timing state; confined to one execute() call. */
    private static final class RequestTiming {

        boolean cold;
        long integrityMillis = LocalAiRequestMetrics.NOT_MEASURED;
        long loadMillis = LocalAiRequestMetrics.NOT_MEASURED;
        long promptPrepMillis = LocalAiRequestMetrics.NOT_MEASURED;
        LocalAiRequestMetrics.CacheAtLoad cacheAtLoad =
                LocalAiRequestMetrics.CacheAtLoad.NOT_PROBED;
    }

    /**
     * Maps inference-stage failures without ever surfacing exception messages
     * (they may embed prompt or generated text). {@link LocalModelException}
     * messages are static templates written inside this package, so they are
     * safe verbatim; everything else degrades to its class name.
     */
    @NonNull
    private static AiError inferenceError(@NonNull Throwable failure) {
        if (failure instanceof OutOfMemoryError) {
            return AiError.of(AiErrorCode.EXECUTION_FAILED,
                    "The local model ran out of memory during generation");
        }
        if (failure instanceof LocalModelException) {
            // LocalModelException messages are static templates authored in
            // this package — safe verbatim. (Guard against a future null.)
            String message = failure.getMessage();
            if (message != null) {
                return AiError.of(AiErrorCode.EXECUTION_FAILED, message);
            }
        }
        return AiError.of(AiErrorCode.EXECUTION_FAILED,
                "Local model inference failed (" + failure.getClass().getSimpleName() + ")");
    }

    @Nullable
    private Thread startWatchdog(@NonNull AiCancellationToken cancellation) {
        Thread watchdog = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(CANCEL_POLL_MS);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (cancellation.isCancelled()) {
                    runtime.cancel();
                    return;
                }
            }
        }, "nx-ai-local-cancel");
        watchdog.setDaemon(true);
        watchdog.start();
        return watchdog;
    }

    private static void stopWatchdog(@Nullable Thread watchdog) {
        if (watchdog == null) {
            return;
        }
        watchdog.interrupt();
        try {
            watchdog.join(WATCHDOG_JOIN_MS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Identity of a file snapshot (path + size + mtime) for reload detection. */
    private static String signatureOf(@NonNull File file) {
        return file.getPath() + "|" + file.length() + "|" + file.lastModified();
    }
}
