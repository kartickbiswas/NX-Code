package com.nexbytex.nxcode.ai.local;

import android.os.Build;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;

import com.google.ai.edge.litertlm.BenchmarkInfo;
import com.google.ai.edge.litertlm.Content;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;
import com.google.ai.edge.litertlm.ExperimentalApi;
import com.google.ai.edge.litertlm.LogSeverity;
import com.google.ai.edge.litertlm.Message;
import com.google.ai.edge.litertlm.MessageCallback;
import com.google.ai.edge.litertlm.Role;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiRole;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link LocalInferenceRuntime} backed by Google's LiteRT-LM Android API
 * ({@code com.google.ai.edge.litertlm:litertlm-android}, Apache-2.0).
 *
 * <p>Evidence recorded in {@code docs/architecture/local-ai-provider.md}:
 * the artifact ships native libraries for {@code arm64-v8a} and
 * {@code x86_64} only (16 KB page-aligned), supports streaming through
 * {@code MessageCallback} and real cancellation through
 * {@code Conversation.cancelProcess()}.</p>
 *
 * <p>Threading follows the runtime's documented ownership rule: one
 * single-thread executor owns the {@code Engine} and every
 * {@code Conversation} — creation, streaming dispatch, cancellation and
 * closing are all posted there. Generation completion is observed through a
 * latch on the calling (AI worker) thread.</p>
 *
 * <p>Assumptions that only on-device verification can confirm (documented, not
 * silently relied on): streamed {@code onMessage} contents are treated as
 * incremental deltas — the LiteRT-LM sample app prints each emission without
 * de-duplication, which is consistent with delta semantics.</p>
 */
public final class LiteRtLmRuntime implements LocalInferenceRuntime {

    public static final String RUNTIME_ID = "litertlm";

    /** Native ABIs shipped inside litertlm-android 0.18.x (verified via AAR inspection). */
    private static final Set<String> SUPPORTED_ABIS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("arm64-v8a", "x86_64")));

    private static final Set<String> FORMATS = Collections.unmodifiableSet(
            new HashSet<>(Collections.singletonList("litertlm")));

    private static final long OWNER_TASK_TIMEOUT_SECONDS = 120;
    private static final long GENERATION_TIMEOUT_SECONDS = 600;
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private static volatile boolean logSeverityApplied;

    private final ExecutorService owner = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nx-ai-litertlm-owner");
        thread.setDaemon(true);
        return thread;
    });

    /** Owner-thread confined; cross-thread readers observe via Future.get happens-before. */
    private Engine engine;
    private volatile Conversation activeConversation;
    private volatile boolean cancelRequested;
    private volatile boolean closed;

    @NonNull
    @Override
    public String getRuntimeId() {
        return RUNTIME_ID;
    }

    @NonNull
    @Override
    public Set<String> getSupportedFormats() {
        return FORMATS;
    }

    @Override
    public boolean isSupportedOnDevice() {
        try {
            if (!abiSupported()) {
                return false;
            }
            Class.forName("com.google.ai.edge.litertlm.Engine", false,
                    LiteRtLmRuntime.class.getClassLoader());
            return true;
        } catch (Throwable notLinkable) {
            return false;
        }
    }

    @Override
    public boolean supportsStreaming() {
        return true;
    }

    @Override
    public boolean supportsNativeCancellation() {
        return true;
    }

    @Override
    public void load(@NonNull LocalModelDescriptor descriptor, @NonNull File modelFile) {
        assertNotMainThread("loading a model");
        String path = modelFile.getAbsolutePath();
        runOnOwner(() -> {
            // Single model copy: replace whatever was loaded before.
            closeEngineAndConversationLocked();
            applyLogSeverityOnce();
            Engine created = new Engine(new EngineConfig(path));
            try {
                created.initialize();
            } catch (Throwable initFailure) {
                closeEngineQuietly(created);
                throw initFailure;
            }
            engine = created;
            return null;
        });
    }

    @NonNull
    @Override
    public RuntimeResult generate(@NonNull List<AiMessage> messages,
                                  @Nullable Integer maxTokens,
                                  @NonNull StreamListener listener) {
        assertNotMainThread("generating");
        Engine current = engine;
        if (current == null) {
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "The local model is not loaded");
        }
        cancelRequested = false;

        long generateStartNanos = System.nanoTime();
        SplitPrompt split = SplitPrompt.of(messages);
        ConversationConfig config = new ConversationConfig(
                split.systemContents,
                split.initialMessages,
                Collections.emptyList(),   // tools
                null,                      // sampler (runtime defaults)
                false,                     // automatic tool calling off
                null,                      // channels
                Collections.emptyMap(),    // extra context
                null,                      // lora
                false,                     // prefill preface
                null,                      // max output token is passed per send
                // Thinking: the installed API (0.18.1) does accept a nullable
                // ThinkingConfig(enableThinking, thinkingTokenBudget), but null
                // keeps the model's chat-template default; thinking behavior is
                // deliberately unchanged here.
                null,                      // thinking
                false,                     // response format
                null,                      // speculative decoding
                null                       // chat template (model default)
        );
        long promptPrepMillis =
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - generateStartNanos);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicLong conversationCreateNanos = new AtomicLong(-1L);
        AtomicLong firstCallbackNanos = new AtomicLong(-1L);
        AtomicLong firstDeltaNanos = new AtomicLong(-1L);
        AtomicInteger channelMessageCount = new AtomicInteger();
        StringBuilder accumulated = new StringBuilder();
        Object accumulationLock = new Object();

        runOnOwner(() -> {
            long createStartNanos = System.nanoTime();
            Conversation conversation = current.createConversation(config);
            conversationCreateNanos.set(System.nanoTime() - createStartNanos);
            activeConversation = conversation;
            try {
                conversation.sendMessageAsync(split.lastTurnText, new MessageCallback() {
                    @Override
                    public void onMessage(@NonNull Message message) {
                        // Every callback, including channel-only (hidden
                        // reasoning) messages, locates native warm-up/prefill;
                        // it never implies visible output.
                        firstCallbackNanos.compareAndSet(-1L, System.nanoTime());
                        Map<String, String> channels = message.getChannels();
                        if (channels != null && !channels.isEmpty()) {
                            channelMessageCount.incrementAndGet();
                        }
                        String text = extractText(message);
                        if (text.isEmpty()) {
                            return;
                        }
                        firstDeltaNanos.compareAndSet(-1L, System.nanoTime());
                        synchronized (accumulationLock) {
                            accumulated.append(text);
                        }
                        if (cancelRequested) {
                            return;
                        }
                        try {
                            listener.onDelta(text);
                        } catch (RuntimeException listenerFailure) {
                            failure.compareAndSet(null, listenerFailure);
                            cancel();
                        }
                    }

                    @Override
                    public void onDone() {
                        done.countDown();
                    }

                    @Override
                    public void onError(@NonNull Throwable error) {
                        failure.compareAndSet(null, error);
                        done.countDown();
                    }
                }, Collections.emptyMap(), null, null, null, maxTokens, null, null);
            } catch (Throwable dispatchFailure) {
                // Never leak a half-dispatched conversation on failure.
                activeConversation = null;
                try {
                    conversation.close();
                } catch (Throwable ignored) {
                    // Best effort; the conversation may be half-built.
                }
                throw dispatchFailure;
            }
            return null;
        });

        boolean finished;
        try {
            finished = done.await(GENERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            finished = false;
        }
        if (!finished) {
            cancel();
            closeActiveConversation();
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "Local model generation timed out");
        }

        Throwable error = failure.get();
        if (error != null) {
            closeActiveConversation();
            if (error instanceof LocalModelException) {
                throw (LocalModelException) error;
            }
            if (error instanceof OutOfMemoryError) {
                throw (OutOfMemoryError) error;
            }
            if (error instanceof Error) {
                throw (Error) error;
            }
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "Local model generation failed (" + error.getClass().getSimpleName() + ")",
                    error);
        }
        // Read run-scoped counters before closing: they describe the run that
        // just finished and are not persisted anywhere else.
        BenchmarkInfo benchmark = readBenchmarkInfo();
        int conversationTokens = readConversationTokenCount();
        closeActiveConversation();
        String text;
        synchronized (accumulationLock) {
            text = accumulated.toString();
        }
        // LiteRT-LM does not report output-length truncation; report STOP
        // rather than guessing (documented in the provider's capabilities).
        return RuntimeResult.of(text, false, buildMetrics(promptPrepMillis,
                conversationCreateNanos.get(), firstCallbackNanos.get(),
                firstDeltaNanos.get(), channelMessageCount.get(),
                generateStartNanos, benchmark, conversationTokens));
    }

    @Override
    public void cancel() {
        cancelRequested = true;
        Conversation conversation = activeConversation;
        if (conversation == null || closed) {
            return;
        }
        try {
            owner.execute(() -> {
                try {
                    conversation.cancelProcess();
                } catch (Throwable ignored) {
                    // The conversation may already be closing; cancellation is
                    // best-effort from here on.
                }
            });
        } catch (RejectedExecutionException shuttingDown) {
            // Owner already terminated; nothing left to cancel.
        }
    }

    @Override
    public void unload() {
        if (closed) {
            return;
        }
        try {
            runOnOwner(() -> {
                closeEngineAndConversationLocked();
                return null;
            });
        } catch (LocalModelException alreadyGone) {
            // Unload is best-effort; the engine may never have been created.
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        cancelRequested = true;
        try {
            owner.execute(() -> closeEngineAndConversationLocked());
        } catch (RejectedExecutionException ignored) {
            // Already terminated.
        }
        owner.shutdown();
        try {
            owner.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isLoaded() {
        return engine != null;
    }

    // ---------------------------------------------------------------- internals

    private static boolean abiSupported() {
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis == null) {
            return false;
        }
        for (String abi : abis) {
            if (SUPPORTED_ABIS.contains(abi)) {
                return true;
            }
        }
        return false;
    }

    private static void assertNotMainThread(@NonNull String operation) {
        Looper main = Looper.getMainLooper();
        if (main != null && main.getThread() == Thread.currentThread()) {
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "On-device AI " + operation + " must not run on the Android main thread");
        }
    }

    private static void applyLogSeverityOnce() {
        if (logSeverityApplied) {
            return;
        }
        synchronized (LiteRtLmRuntime.class) {
            if (logSeverityApplied) {
                return;
            }
            try {
                // Keep native logging at ERROR: informational native logs could
                // otherwise echo prompt fragments into logcat.
                Engine.Companion.setNativeMinLogSeverity(LogSeverity.ERROR);
                logSeverityApplied = true;
            } catch (Throwable ignored) {
                // Best effort; logging hygiene degrades, behavior does not.
            }
        }
    }

    /** Visible text only: channel content (e.g. hidden reasoning) is excluded. */
    @NonNull
    static String extractText(@NonNull Message message) {
        Contents contents = message.getContents();
        if (contents == null) {
            return "";
        }
        List<Content> parts = contents.getContents();
        if (parts == null || parts.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Content part : parts) {
            if (part instanceof Content.Text) {
                String value = ((Content.Text) part).getText();
                if (value != null) {
                    text.append(value);
                }
            }
        }
        return text.toString();
    }

    /** Runs a task on the owner thread and maps failures to {@link LocalModelException}. */
    private void runOnOwner(@NonNull Callable<?> task) {
        callOnOwner(task);
    }

    /** {@link #runOnOwner} variant that returns the task's result. */
    @Nullable
    private Object callOnOwner(@NonNull Callable<?> task) {
        if (closed) {
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "The on-device AI runtime has been shut down");
        }
        Future<?> future;
        try {
            future = owner.submit(task);
        } catch (RejectedExecutionException terminated) {
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "The on-device AI runtime has been shut down", terminated);
        }
        try {
            return future.get(OWNER_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "The on-device AI runtime operation timed out", timeout);
        } catch (ExecutionException executed) {
            Throwable cause = executed.getCause();
            if (cause == null) {
                throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                        "The on-device AI runtime failed", executed);
            }
            if (cause instanceof LocalModelException) {
                throw (LocalModelException) cause;
            }
            if (cause instanceof OutOfMemoryError) {
                throw (OutOfMemoryError) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "The on-device AI runtime failed (" + cause.getClass().getSimpleName() + ")",
                    cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new LocalModelException(LocalModelException.Reason.RUNTIME,
                    "Interrupted while waiting for the on-device AI runtime", interrupted);
        }
    }

    /** Owner-thread only. */
    private void closeEngineAndConversationLocked() {
        closeActiveConversationLocked();
        Engine current = engine;
        if (current != null) {
            engine = null;
            closeEngineQuietly(current);
        }
    }

    /** Owner-thread only. */
    private void closeActiveConversationLocked() {
        Conversation conversation = activeConversation;
        if (conversation != null) {
            activeConversation = null;
            try {
                conversation.close();
            } catch (Throwable ignored) {
                // Close-once semantics: a second close or a half-built
                // conversation must not break shutdown.
            }
        }
    }

    private void closeActiveConversation() {
        Conversation conversation = activeConversation;
        if (conversation == null) {
            return;
        }
        try {
            runOnOwner(() -> {
                if (activeConversation == conversation) {
                    activeConversation = null;
                    try {
                        conversation.close();
                    } catch (Throwable ignored) {
                        // Best effort; see closeActiveConversationLocked.
                    }
                }
                return null;
            });
        } catch (LocalModelException runtimeGone) {
            activeConversation = null;
        }
    }

    private static void closeEngineQuietly(@NonNull Engine engine) {
        try {
            engine.close();
        } catch (Throwable ignored) {
            // Best effort — native side may already be gone.
        }
    }

    /**
     * Owner-thread read of the runtime's counters for the run that just
     * finished. Best effort: a missing conversation or a runtime that does not
     * expose metrics yields {@code null} and never fails generation.
     *
     * <p>{@code getBenchmarkInfo()} is marked {@code @ExperimentalApi}; the
     * opt-in is confined to this single call site and any failure degrades to
     * "token metrics unavailable".</p>
     */
    @OptIn(markerClass = ExperimentalApi.class)
    @Nullable
    private BenchmarkInfo readBenchmarkInfo() {
        Conversation conversation = activeConversation;
        if (conversation == null) {
            return null;
        }
        try {
            Object info = callOnOwner(() -> activeConversation == conversation
                    ? conversation.getBenchmarkInfo()
                    : null);
            return info instanceof BenchmarkInfo ? (BenchmarkInfo) info : null;
        } catch (LocalModelException unavailable) {
            return null;
        }
    }

    /**
     * Runtime-reported number of tokens currently held by the conversation
     * (input plus everything generated, including non-visible channels), or
     * {@code -1} when the runtime cannot report it. Read before closing.
     */
    private int readConversationTokenCount() {
        Conversation conversation = activeConversation;
        if (conversation == null) {
            return -1;
        }
        try {
            Object count = callOnOwner(() -> activeConversation == conversation
                    ? conversation.getTokenCount() : -1);
            return count instanceof Integer ? (Integer) count : -1;
        } catch (LocalModelException unavailable) {
            return -1;
        }
    }

    /**
     * Fills {@link RuntimeMetrics} from local phase clocks plus the runtime's
     * benchmark counters. Counts the runtime reports as zero/negative and
     * rates that are non-finite are reported as unavailable, never estimated.
     */
    @NonNull
    private static RuntimeMetrics buildMetrics(long promptPrepMillis,
                                               long conversationCreateNanos,
                                               long firstCallbackNanos,
                                               long firstDeltaNanos,
                                               int channelMessageCount,
                                               long generateStartNanos,
                                               @Nullable BenchmarkInfo benchmark,
                                               int conversationTokens) {
        long conversationMillis = conversationCreateNanos < 0
                ? -1 : TimeUnit.NANOSECONDS.toMillis(conversationCreateNanos);
        long firstCallbackMillis = firstCallbackNanos < 0
                ? -1 : TimeUnit.NANOSECONDS.toMillis(firstCallbackNanos - generateStartNanos);
        long firstDeltaMillis = firstDeltaNanos < 0
                ? -1 : TimeUnit.NANOSECONDS.toMillis(firstDeltaNanos - generateStartNanos);
        int prefillTokens = -1;
        double prefillRate = Double.NaN;
        int decodeTokens = -1;
        double decodeRate = Double.NaN;
        if (benchmark != null) {
            int prefillCount = benchmark.getLastPrefillTokenCount();
            if (prefillCount > 0) {
                prefillTokens = prefillCount;
            }
            double prefillSpeed = benchmark.getLastPrefillTokensPerSecond();
            if (isUsableRate(prefillSpeed)) {
                prefillRate = prefillSpeed;
            }
            // A zero decode count carries no rate information and cannot back
            // a tokens/second figure, so it stays unavailable.
            int decodeCount = benchmark.getLastDecodeTokenCount();
            if (decodeCount > 0) {
                decodeTokens = decodeCount;
            }
            double decodeSpeed = benchmark.getLastDecodeTokensPerSecond();
            if (isUsableRate(decodeSpeed)) {
                decodeRate = decodeSpeed;
            }
        }
        return RuntimeMetrics.of(promptPrepMillis, conversationMillis,
                firstCallbackMillis, firstDeltaMillis, channelMessageCount,
                prefillTokens, prefillRate, decodeTokens, decodeRate,
                conversationTokens);
    }

    private static boolean isUsableRate(double rate) {
        return Double.isFinite(rate) && rate >= 0;
    }

    /** Splits provider-neutral messages into LiteRT-LM conversation parts. */
    private static final class SplitPrompt {

        @Nullable
        final Contents systemContents;
        final List<Message> initialMessages;
        final String lastTurnText;

        private SplitPrompt(@Nullable Contents systemContents,
                            List<Message> initialMessages,
                            String lastTurnText) {
            this.systemContents = systemContents;
            this.initialMessages = initialMessages;
            this.lastTurnText = lastTurnText;
        }

        static SplitPrompt of(@NonNull List<AiMessage> messages) {
            StringBuilder system = null;
            List<AiMessage> turns = new ArrayList<>();
            for (AiMessage message : messages) {
                if (message.getRole() == AiRole.SYSTEM) {
                    if (system == null) {
                        system = new StringBuilder();
                    } else {
                        system.append('\n');
                    }
                    system.append(message.getContent());
                } else {
                    turns.add(message);
                }
            }
            Contents systemContents = system == null
                    ? null : Contents.Companion.of(system.toString());
            List<Message> initial = new ArrayList<>();
            for (int i = 0; i < turns.size() - 1; i++) {
                initial.add(toRuntime(turns.get(i)));
            }
            String lastTurnText = turns.isEmpty() ? "" : turns.get(turns.size() - 1).getContent();
            return new SplitPrompt(systemContents, initial, lastTurnText);
        }

        private static Message toRuntime(@NonNull AiMessage message) {
            if (message.getRole() == AiRole.ASSISTANT) {
                return new Message(Role.MODEL,
                        Contents.Companion.of(message.getContent()),
                        Collections.emptyList(),
                        Collections.emptyMap());
            }
            return Message.Companion.user(message.getContent());
        }
    }
}
