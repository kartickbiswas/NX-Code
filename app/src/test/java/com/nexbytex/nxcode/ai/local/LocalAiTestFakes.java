package com.nexbytex.nxcode.ai.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiProviderObserver;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.fail;

/**
 * Hand-rolled fakes for the local AI provider tests — this project uses no
 * mocking library (mirrors {@code AiTestFakes} from the Step 7 AI core).
 */
final class LocalAiTestFakes {

    static final long WAIT_MS = 5000;

    private LocalAiTestFakes() {
    }

    /**
     * Scriptable inference runtime: configurable load/generate failures,
     * native-cancel signaling, in-flight counters for serialization proofs.
     */
    static final class FakeRuntime implements LocalInferenceRuntime {

        /** Per-test generation script; runs on the caller's worker thread. */
        @FunctionalInterface
        interface GenerateBehavior {
            void run(List<AiMessage> messages,
                     @Nullable Integer maxTokens,
                     @NonNull StreamListener listener) throws Exception;
        }

        volatile boolean supportedOnDevice = true;
        volatile Set<String> formats = Collections.singleton("litertlm");
        volatile boolean streaming = true;
        volatile boolean nativeCancellation = true;

        /** Thrown by {@link #load} when set (exception or {@link Error}). */
        volatile Throwable loadFailure;
        /** Thrown by {@link #generate} when set. */
        volatile Throwable generateFailure;
        /** Metrics attached to successful generation results; none when null. */
        @Nullable
        volatile LocalInferenceRuntime.RuntimeMetrics resultMetrics;
        /** Artificial engine-load duration for timing assertions. */
        volatile long loadDelayMillis;

        final AtomicInteger loadCalls = new AtomicInteger();
        final AtomicInteger generateCalls = new AtomicInteger();
        final AtomicInteger unloadCalls = new AtomicInteger();
        final AtomicInteger closeCalls = new AtomicInteger();
        final AtomicInteger cancelCalls = new AtomicInteger();
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxInFlight = new AtomicInteger();

        /** Counted down by {@link #cancel()}; behaviors await it to unblock. */
        final CountDownLatch cancelSignal = new CountDownLatch(1);

        volatile boolean loaded;
        volatile boolean closed;

        volatile GenerateBehavior generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("Hello");
            listener.onDelta(" world");
        };

        @NonNull
        @Override
        public String getRuntimeId() {
            return "fake";
        }

        @NonNull
        @Override
        public Set<String> getSupportedFormats() {
            return formats;
        }

        @Override
        public boolean isSupportedOnDevice() {
            return supportedOnDevice;
        }

        @Override
        public boolean supportsStreaming() {
            return streaming;
        }

        @Override
        public boolean supportsNativeCancellation() {
            return nativeCancellation;
        }

        @Override
        public void load(@NonNull LocalModelDescriptor descriptor, @NonNull File modelFile) {
            loadCalls.incrementAndGet();
            rethrowIfConfigured(loadFailure);
            long delay = loadDelayMillis;
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("load interrupted");
                }
            }
            loaded = true;
        }

        @NonNull
        @Override
        public RuntimeResult generate(@NonNull List<AiMessage> messages,
                                      @Nullable Integer maxTokens,
                                      @NonNull StreamListener listener) {
            generateCalls.incrementAndGet();
            int current = inFlight.incrementAndGet();
            maxInFlight.accumulateAndGet(current, Math::max);
            try {
                rethrowIfConfigured(generateFailure);
                StringBuilder full = new StringBuilder();
                generateBehavior.run(messages, maxTokens, delta -> {
                    full.append(delta);
                    listener.onDelta(delta);
                });
                LocalInferenceRuntime.RuntimeMetrics metrics = resultMetrics;
                return metrics == null
                        ? RuntimeResult.of(full.toString(), false)
                        : RuntimeResult.of(full.toString(), false, metrics);
            } catch (RuntimeException | Error checked) {
                throw checked;
            } catch (Exception checked) {
                throw new IllegalStateException(checked);
            } finally {
                inFlight.decrementAndGet();
            }
        }

        @Override
        public void cancel() {
            cancelCalls.incrementAndGet();
            cancelSignal.countDown();
        }

        @Override
        public void unload() {
            unloadCalls.incrementAndGet();
            loaded = false;
        }

        @Override
        public void close() {
            closeCalls.incrementAndGet();
            closed = true;
        }

        @Override
        public boolean isLoaded() {
            return loaded;
        }

        private static void rethrowIfConfigured(@Nullable Throwable failure) {
            if (failure == null) {
                return;
            }
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            if (failure instanceof RuntimeException) {
                throw (RuntimeException) failure;
            }
            throw new IllegalStateException(failure);
        }

        /** Awaits a condition or fails the test. */
        static void await(String message, BooleanSupplier condition) {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS);
            while (!condition.getAsBoolean()) {
                if (System.nanoTime() > deadline) {
                    fail(message);
                }
                try {
                    Thread.sleep(5);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    fail(message + " (interrupted)");
                }
            }
        }
    }

    /** Deterministic device profile for availability/memory tests. */
    static final class FakeProfile implements LocalAiDeviceProfile {

        volatile boolean lowRam;
        volatile long available = Long.MAX_VALUE;

        static FakeProfile healthy() {
            return new FakeProfile();
        }

        static FakeProfile lowRam() {
            FakeProfile profile = new FakeProfile();
            profile.lowRam = true;
            return profile;
        }

        static FakeProfile withAvailableBytes(long bytes) {
            FakeProfile profile = new FakeProfile();
            profile.available = bytes;
            return profile;
        }

        @Override
        public boolean isLowRamDevice() {
            return lowRam;
        }

        @Override
        public long availableMemoryBytes() {
            return available;
        }
    }

    /** Records provider callbacks for order, terminal and hygiene assertions. */
    static final class RecordingObserver implements AiProviderObserver {

        final List<String> deltas = new CopyOnWriteArrayList<>();
        final AtomicInteger terminalCount = new AtomicInteger();
        volatile String completedText;
        volatile AiFinishReason finishReason;
        volatile AiError failure;

        @Override
        public void onTextDelta(@NonNull String delta) {
            deltas.add(delta);
        }

        @Override
        public void onCompleted(@NonNull String text, @NonNull AiFinishReason finishReason) {
            terminalCount.incrementAndGet();
            this.completedText = text;
            this.finishReason = finishReason;
        }

        @Override
        public void onFailed(@NonNull AiError error) {
            terminalCount.incrementAndGet();
            this.failure = error;
        }

        boolean hasTerminal() {
            return terminalCount.get() > 0;
        }
    }

    /** Records emitted request metrics; optionally throws to prove isolation. */
    static final class RecordingMetricsSink implements LocalAiMetricsSink {

        final List<LocalAiRequestMetrics> records = new CopyOnWriteArrayList<>();
        volatile boolean failOnRecord;

        @Override
        public void onRequestMetrics(@NonNull LocalAiRequestMetrics metrics) {
            records.add(metrics);
            if (failOnRecord) {
                throw new IllegalStateException("metrics sink exploded");
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Descriptor with pinned content — callers pass the digest of the bytes. */
    static LocalModelDescriptor.Builder descriptorBuilder() {
        return LocalModelDescriptor.builder(
                "test-model", "Test Model", "test.litertlm", "litertlm");
    }

    static LocalModelDescriptor descriptor(@Nullable String sha256,
                                           @Nullable Long sizeBytes,
                                           @Nullable Long memoryEstimate) {
        return descriptorBuilder()
                .sha256(sha256)
                .sizeBytes(sizeBytes)
                .estimatedMemoryBytes(memoryEstimate)
                .build();
    }

    /** Imports the given model bytes with a descriptor pinned to their digest. */
    static LocalModelDescriptor importModel(LocalModelStore store,
                                            byte[] bytes,
                                            @Nullable Long memoryEstimate) throws Exception {
        LocalModelDescriptor descriptor =
                descriptor(sha256Hex(bytes), (long) bytes.length, memoryEstimate);
        store.importModel(descriptor, new ByteArrayInputStream(bytes), 0);
        return descriptor;
    }

    static byte[] bytes(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }

    static String sha256Hex(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    static String sha256Hex(String content) {
        return sha256Hex(content.getBytes(StandardCharsets.UTF_8));
    }
}
