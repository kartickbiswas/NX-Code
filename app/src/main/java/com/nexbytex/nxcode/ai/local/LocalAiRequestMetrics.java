package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.Objects;

/**
 * One local-AI request's performance snapshot.
 *
 * <p>Privacy: this record contains numbers and lifecycle enums only — never
 * prompt text, generated text, file names, model bytes or credentials. Its
 * {@link #toString()} is therefore safe to emit as a single diagnostic line.</p>
 *
 * <p>Phase semantics (all boundaries are distinct, so waiting and output can
 * never be confused):</p>
 * <ul>
 *   <li>{@link #getLoadMillis()} — engine construction + initialization; only
 *       measured on a cold request.</li>
 *   <li>{@link #getIntegrityMillis()} — SHA-256/size verification before load;
 *       only measured on a cold request.</li>
 *   <li>{@link #getPromptPrepMillis()} — context folding plus runtime message
 *       conversion; measured before generation starts.</li>
 *   <li>{@link #getConversationMillis()} — runtime conversation creation.</li>
 *   <li>{@link #getFirstCallbackMillis()} — request start to the first runtime
 *       callback of any kind, including channel-only messages that carry no
 *       displayable text; separates native warm-up/prefill from visible
 *       output.</li>
 *   <li>{@link #getChannelMessageCount()} — callbacks that carried channel
 *       content (for reasoning models, hidden "thought" output) instead of
 *       displayable text.</li>
 *   <li>{@link #getConversationTokens()} — runtime-reported conversation token
 *       count after completion (input plus everything generated, including
 *       non-visible channels); absent when the runtime cannot report it.</li>
 *   <li>{@link #getFirstTokenMillis()} — request start to the first
 *       <em>non-empty</em> generated delta; absent ({@code -1}) when the model
 *       produced no output, so waiting is never reported as output.</li>
 *   <li>{@link #getTotalMillis()} — request start to the terminal outcome
 *       (including prefill, generation and native drain after cancellation).</li>
 * </ul>
 *
 * <p>Token fields come from LiteRT-LM's {@code BenchmarkInfo} after generation
 * finishes. They are {@code null} when the runtime (or a test fake) cannot
 * report reliable counts; nothing is estimated.</p>
 */
public final class LocalAiRequestMetrics {

    /**
     * Whether this request began with no loaded engine for the current model
     * snapshot (cold) or reused one already in memory (warm).
     */
    public enum Mode {
        COLD,
        WARM
    }

    /** XNNPACK cache presence in the model directory just before a cold load. */
    public enum CacheAtLoad {
        /** At least one {@code *.xnnpack_cache} file was present. */
        PRESENT,
        /** The directory is readable and contains no cache file. */
        ABSENT,
        /** The directory could not be listed; presence is unknown. */
        UNKNOWN,
        /** No load happened for this request (warm run). */
        NOT_PROBED
    }

    public static final long NOT_MEASURED = -1L;

    private final Mode mode;
    private final CacheAtLoad cacheAtLoad;
    private final long integrityMillis;
    private final long loadMillis;
    private final long promptPrepMillis;
    private final long conversationMillis;
    private final long firstCallbackMillis;
    private final int channelMessageCount;
    private final int conversationTokens;
    private final long firstTokenMillis;
    private final long totalMillis;
    private final int outputChars;
    private final int deltaCount;
    @Nullable
    private final Integer tokenCount;
    @Nullable
    private final Double tokensPerSecond;

    private LocalAiRequestMetrics(@NonNull Builder builder) {
        this.mode = builder.mode;
        this.cacheAtLoad = builder.cacheAtLoad;
        this.integrityMillis = builder.integrityMillis;
        this.loadMillis = builder.loadMillis;
        this.promptPrepMillis = builder.promptPrepMillis;
        this.conversationMillis = builder.conversationMillis;
        this.firstCallbackMillis = builder.firstCallbackMillis;
        this.channelMessageCount = builder.channelMessageCount;
        this.conversationTokens = builder.conversationTokens;
        this.firstTokenMillis = builder.firstTokenMillis;
        this.totalMillis = builder.totalMillis;
        this.outputChars = builder.outputChars;
        this.deltaCount = builder.deltaCount;
        this.tokenCount = builder.tokenCount;
        this.tokensPerSecond = builder.tokensPerSecond;
    }

    @NonNull
    public static Builder builder(@NonNull Mode mode) {
        return new Builder(mode);
    }

    @NonNull
    public Mode getMode() {
        return mode;
    }

    @NonNull
    public CacheAtLoad getCacheAtLoad() {
        return cacheAtLoad;
    }

    public long getIntegrityMillis() {
        return integrityMillis;
    }

    public long getLoadMillis() {
        return loadMillis;
    }

    public long getPromptPrepMillis() {
        return promptPrepMillis;
    }

    public long getConversationMillis() {
        return conversationMillis;
    }

    /** First callback of any kind (including channel-only); {@code -1} when none. */
    public long getFirstCallbackMillis() {
        return firstCallbackMillis;
    }

    /** Callbacks that carried channel (non-visible) content; {@code -1} when unmeasured. */
    public int getChannelMessageCount() {
        return channelMessageCount;
    }

    /** Runtime-reported conversation tokens after completion; {@code -1} when unavailable. */
    public int getConversationTokens() {
        return conversationTokens;
    }

    public long getFirstTokenMillis() {
        return firstTokenMillis;
    }

    public long getTotalMillis() {
        return totalMillis;
    }

    public int getOutputChars() {
        return outputChars;
    }

    public int getDeltaCount() {
        return deltaCount;
    }

    /** Decode (generated) token count, or {@code null} when unavailable. */
    @Nullable
    public Integer getTokenCount() {
        return tokenCount;
    }

    /** Decode tokens per second, or {@code null} when unavailable. */
    @Nullable
    public Double getTokensPerSecond() {
        return tokensPerSecond;
    }

    public boolean hasFirstToken() {
        return firstTokenMillis >= 0;
    }

    public boolean hasTokenMetrics() {
        return tokenCount != null && tokensPerSecond != null;
    }

    /** True when the runtime reported non-visible channel output (e.g. hidden reasoning). */
    public boolean hasChannelOutput() {
        return channelMessageCount > 0;
    }

    /** Numeric/enum-only diagnostic line; safe for logcat. */
    @NonNull
    @Override
    public String toString() {
        return "LocalAiRequestMetrics{mode=" + mode
                + ", cache=" + cacheAtLoad
                + ", integrityMs=" + millis(integrityMillis)
                + ", loadMs=" + millis(loadMillis)
                + ", promptPrepMs=" + millis(promptPrepMillis)
                + ", conversationMs=" + millis(conversationMillis)
                + ", firstCallbackMs=" + millis(firstCallbackMillis)
                + ", channelMsgs=" + channelMessageCount
                + ", convTokens=" + conversationTokens
                + ", firstTokenMs=" + millis(firstTokenMillis)
                + ", totalMs=" + totalMillis
                + ", chars=" + outputChars
                + ", deltas=" + deltaCount
                + ", tokens=" + (tokenCount == null ? "-" : tokenCount)
                + ", tokensPerSecond=" + (tokensPerSecond == null
                        ? "-" : String.format(Locale.US, "%.2f", tokensPerSecond))
                + '}';
    }

    @NonNull
    private static String millis(long value) {
        return value < 0 ? "-" : Long.toString(value);
    }

    /** Mutable builder; defaults describe "not measured yet". */
    public static final class Builder {

        private final Mode mode;
        private CacheAtLoad cacheAtLoad = CacheAtLoad.NOT_PROBED;
        private long integrityMillis = NOT_MEASURED;
        private long loadMillis = NOT_MEASURED;
        private long promptPrepMillis = NOT_MEASURED;
        private long conversationMillis = NOT_MEASURED;
        private long firstCallbackMillis = NOT_MEASURED;
        private int channelMessageCount = -1;
        private int conversationTokens = -1;
        private long firstTokenMillis = NOT_MEASURED;
        private long totalMillis;
        private int outputChars;
        private int deltaCount;
        @Nullable
        private Integer tokenCount;
        @Nullable
        private Double tokensPerSecond;

        private Builder(@NonNull Mode mode) {
            this.mode = Objects.requireNonNull(mode, "mode");
        }

        @NonNull
        public Builder setCacheAtLoad(@NonNull CacheAtLoad value) {
            cacheAtLoad = Objects.requireNonNull(value, "cacheAtLoad");
            return this;
        }

        @NonNull
        public Builder setIntegrityMillis(long value) {
            integrityMillis = value;
            return this;
        }

        @NonNull
        public Builder setLoadMillis(long value) {
            loadMillis = value;
            return this;
        }

        @NonNull
        public Builder setPromptPrepMillis(long value) {
            promptPrepMillis = value;
            return this;
        }

        @NonNull
        public Builder setConversationMillis(long value) {
            conversationMillis = value;
            return this;
        }

        @NonNull
        public Builder setFirstCallbackMillis(long value) {
            firstCallbackMillis = value;
            return this;
        }

        @NonNull
        public Builder setChannelMessageCount(int value) {
            channelMessageCount = value;
            return this;
        }

        @NonNull
        public Builder setConversationTokens(int value) {
            conversationTokens = value;
            return this;
        }

        @NonNull
        public Builder setFirstTokenMillis(long value) {
            firstTokenMillis = value;
            return this;
        }

        @NonNull
        public Builder setTotalMillis(long value) {
            totalMillis = value;
            return this;
        }

        @NonNull
        public Builder setOutputChars(int value) {
            outputChars = value;
            return this;
        }

        @NonNull
        public Builder setDeltaCount(int value) {
            deltaCount = value;
            return this;
        }

        @NonNull
        public Builder setTokenMetrics(@Nullable Integer count, @Nullable Double perSecond) {
            if (count == null || perSecond == null) {
                tokenCount = null;
                tokensPerSecond = null;
            } else {
                tokenCount = count;
                tokensPerSecond = perSecond;
            }
            return this;
        }

        @NonNull
        public LocalAiRequestMetrics build() {
            return new LocalAiRequestMetrics(this);
        }
    }
}
