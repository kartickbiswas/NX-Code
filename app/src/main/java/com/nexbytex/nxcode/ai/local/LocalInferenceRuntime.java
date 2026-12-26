package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiMessage;

import java.io.File;
import java.util.List;
import java.util.Set;

/**
 * The small, runtime-neutral adapter boundary of the local AI provider.
 *
 * <p>{@link LocalAiProvider} owns all policy (availability, integrity checks,
 * serialization, cancellation, error mapping, cleanup); implementations of
 * this interface only translate to one concrete inference engine. Swapping
 * the engine later means writing one new implementation — no provider or
 * contract changes.</p>
 *
 * <p>Threading contract: all methods are called on the AI worker thread or on
 * a runtime-internal thread; implementations must tolerate {@link #cancel()}
 * from any thread. {@link #load}/{@link #generate} may block. Implementations
 * must never log prompts or generated content.</p>
 */
public interface LocalInferenceRuntime {

    /** Stable runtime identifier, e.g. {@code litertlm}. */
    @NonNull
    String getRuntimeId();

    /** Format tokens this runtime can load (e.g. {@code litertlm}). */
    @NonNull
    Set<String> getSupportedFormats();

    /**
     * Cheap probe: are this runtime's native libraries loadable on the current
     * device/ABI? Must not load a model or block for long.
     */
    boolean isSupportedOnDevice();

    /** Whether the runtime streams token/delta callbacks during generation. */
    boolean supportsStreaming();

    /**
     * Whether {@link #cancel()} actively interrupts native generation, as
     * opposed to only being observed cooperatively by the caller.
     */
    boolean supportsNativeCancellation();

    /**
     * Loads the given model file, replacing any previously loaded model
     * (a single model copy is ever resident).
     *
     * @throws LocalModelException on load failure (also wraps runtime errors)
     */
    void load(@NonNull LocalModelDescriptor descriptor, @NonNull File modelFile);

    /**
     * Generates a completion for the request messages and blocks until done.
     * Deltas are delivered through {@code listener} in generation order when
     * {@link #supportsStreaming()} is true.
     *
     * @param maxTokens optional output-token cap forwarded to the runtime
     * @return the full generated text plus a length-limit flag
     * @throws LocalModelException on generation failure or timeout
     */
    @NonNull
    RuntimeResult generate(@NonNull List<AiMessage> messages,
                           @Nullable Integer maxTokens,
                           @NonNull StreamListener listener);

    /** Requests cancellation of any in-flight generation; safe from any thread. */
    void cancel();

    /** Unloads the model and releases native resources; keeps runtime usable for a later {@link #load}. */
    void unload();

    /** Releases every resource including runtime threads; no-op when already closed. */
    void close();

    /** Whether a model is currently loaded. */
    boolean isLoaded();

    /** Sink for streamed output fragments. */
    @FunctionalInterface
    interface StreamListener {
        void onDelta(@NonNull String delta);
    }

    /** Immutable generation outcome. {@code toString()} prints lengths only. */
    final class RuntimeResult {

        private final String text;
        private final boolean lengthLimited;
        private final RuntimeMetrics metrics;

        private RuntimeResult(@NonNull String text,
                              boolean lengthLimited,
                              @NonNull RuntimeMetrics metrics) {
            this.text = text;
            this.lengthLimited = lengthLimited;
            this.metrics = metrics;
        }

        @NonNull
        public static RuntimeResult of(@NonNull String text, boolean lengthLimited) {
            return new RuntimeResult(text, lengthLimited, RuntimeMetrics.unavailable());
        }

        @NonNull
        public static RuntimeResult of(@NonNull String text,
                                       boolean lengthLimited,
                                       @NonNull RuntimeMetrics metrics) {
            return new RuntimeResult(text, lengthLimited, metrics);
        }

        /** Full generated text (sum of streamed deltas). */
        @NonNull
        public String getText() {
            return text;
        }

        /** Runtime-side phase timings and (when reliable) token metrics. */
        @NonNull
        public RuntimeMetrics getMetrics() {
            return metrics;
        }

        /**
         * Whether generation ended by hitting the runtime's output limit.
         * Runtimes that cannot report this return {@code false} (reported as
         * {@code AiFinishReason.STOP}) rather than guessing.
         */
        public boolean isLengthLimited() {
            return lengthLimited;
        }

        @NonNull
        @Override
        public String toString() {
            return "RuntimeResult{textLength=" + text.length()
                    + ", lengthLimited=" + lengthLimited + '}';
        }
    }

    /**
     * Runtime-side timing/telemetry for one generation. Values are
     * {@code -1}/{@code NaN} when the runtime could not measure them; nothing
     * is estimated. Contains no prompt or output text.
     */
    final class RuntimeMetrics {

        private static final RuntimeMetrics UNAVAILABLE =
                new RuntimeMetrics(-1, -1, -1, -1, -1, -1, Double.NaN, -1, Double.NaN, -1);

        private final long promptPrepMillis;
        private final long conversationCreateMillis;
        private final long firstCallbackMillis;
        private final long firstDeltaMillis;
        private final int channelMessageCount;
        private final int prefillTokenCount;
        private final double prefillTokensPerSecond;
        private final int decodeTokenCount;
        private final double decodeTokensPerSecond;
        private final int conversationTokenCount;

        private RuntimeMetrics(long promptPrepMillis,
                               long conversationCreateMillis,
                               long firstCallbackMillis,
                               long firstDeltaMillis,
                               int channelMessageCount,
                               int prefillTokenCount,
                               double prefillTokensPerSecond,
                               int decodeTokenCount,
                               double decodeTokensPerSecond,
                               int conversationTokenCount) {
            this.promptPrepMillis = promptPrepMillis;
            this.conversationCreateMillis = conversationCreateMillis;
            this.firstCallbackMillis = firstCallbackMillis;
            this.firstDeltaMillis = firstDeltaMillis;
            this.channelMessageCount = channelMessageCount;
            this.prefillTokenCount = prefillTokenCount;
            this.prefillTokensPerSecond = prefillTokensPerSecond;
            this.decodeTokenCount = decodeTokenCount;
            this.decodeTokensPerSecond = decodeTokensPerSecond;
            this.conversationTokenCount = conversationTokenCount;
        }

        /** No measurement available (e.g. runtime fakes, failed generations). */
        @NonNull
        public static RuntimeMetrics unavailable() {
            return UNAVAILABLE;
        }

        @NonNull
        public static RuntimeMetrics of(long promptPrepMillis,
                                        long conversationCreateMillis,
                                        long firstCallbackMillis,
                                        long firstDeltaMillis,
                                        int channelMessageCount,
                                        int prefillTokenCount,
                                        double prefillTokensPerSecond,
                                        int decodeTokenCount,
                                        double decodeTokensPerSecond,
                                        int conversationTokenCount) {
            return new RuntimeMetrics(promptPrepMillis, conversationCreateMillis,
                    firstCallbackMillis, firstDeltaMillis, channelMessageCount,
                    prefillTokenCount, prefillTokensPerSecond,
                    decodeTokenCount, decodeTokensPerSecond, conversationTokenCount);
        }

        /** Message conversion time before dispatch; {@code -1} when unknown. */
        public long getPromptPrepMillis() {
            return promptPrepMillis;
        }

        /** Conversation construction time; {@code -1} when unknown. */
        public long getConversationCreateMillis() {
            return conversationCreateMillis;
        }

        /**
         * Generate start to the first callback of any kind, including
         * channel-only (non-visible) messages; {@code -1} when none arrived.
         * Separates native warm-up/prefill from visible-token timing.
         */
        public long getFirstCallbackMillis() {
            return firstCallbackMillis;
        }

        /** Generate start to first non-empty delta; {@code -1} when no output. */
        public long getFirstDeltaMillis() {
            return firstDeltaMillis;
        }

        /**
         * Callbacks that carried channel content (e.g. hidden reasoning) rather
         * than displayable text; {@code -1} when unmeasured.
         */
        public int getChannelMessageCount() {
            return channelMessageCount;
        }

        /**
         * Runtime-reported conversation token count after generation
         * (input + generated, including non-visible channels); {@code -1} when
         * the runtime cannot report it.
         */
        public int getConversationTokenCount() {
            return conversationTokenCount;
        }

        public int getPrefillTokenCount() {
            return prefillTokenCount;
        }

        public double getPrefillTokensPerSecond() {
            return prefillTokensPerSecond;
        }

        /** Generated (decode) token count; {@code -1} when unavailable. */
        public int getDecodeTokenCount() {
            return decodeTokenCount;
        }

        /** Decode tokens per second; {@code NaN} when unavailable. */
        public double getDecodeTokensPerSecond() {
            return decodeTokensPerSecond;
        }

        public boolean hasTokenMetrics() {
            return decodeTokenCount >= 0 && Double.isFinite(decodeTokensPerSecond)
                    && decodeTokensPerSecond >= 0;
        }

        @NonNull
        @Override
        public String toString() {
            return "RuntimeMetrics{promptPrepMs=" + promptPrepMillis
                    + ", conversationMs=" + conversationCreateMillis
                    + ", firstCallbackMs=" + firstCallbackMillis
                    + ", firstDeltaMs=" + firstDeltaMillis
                    + ", channelMsgs=" + channelMessageCount
                    + ", prefillTokens=" + prefillTokenCount
                    + ", prefillTokensPerSecond=" + prefillTokensPerSecond
                    + ", decodeTokens=" + decodeTokenCount
                    + ", decodeTokensPerSecond=" + decodeTokensPerSecond
                    + ", conversationTokens=" + conversationTokenCount + '}';
        }
    }
}
