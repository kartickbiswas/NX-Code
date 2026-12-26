package com.nexbytex.nxcode.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.AiResponse;
import com.nexbytex.nxcode.ai.AiRole;
import com.nexbytex.nxcode.ai.AiStreamEvent;
import com.nexbytex.nxcode.ai.AiStreamListener;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;
import com.nexbytex.nxcode.ai.context.ContextReadResult;
import com.nexbytex.nxcode.ai.local.LocalAiTestFakes.FakeProfile;
import com.nexbytex.nxcode.ai.local.LocalAiTestFakes.FakeRuntime;
import com.nexbytex.nxcode.ai.local.LocalAiTestFakes.RecordingMetricsSink;
import com.nexbytex.nxcode.ai.local.LocalAiTestFakes.RecordingObserver;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Local AI provider: registration/availability with explicit reasons,
 * streaming order, structured model/runtime/load/generation failures,
 * secret-safe inference errors, cancellation and shutdown races, repeated
 * initialization, serialization under concurrency, and cleanup counts.
 *
 * <p>These tests exercise policy through fake runtimes; real LiteRT-LM
 * inference on hardware is out of scope here (documented limitation).</p>
 */
public class LocalAiProviderTest {

    private static final byte[] MODEL_BYTES =
            LocalAiTestFakes.bytes("fake-model-weights-v1");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private LocalModelStore store;
    private FakeRuntime runtime;
    private FakeProfile profile;
    private LocalModelDescriptor model;
    private LocalAiProvider provider;
    private RecordingObserver observer;

    @Before
    public void setUp() throws Exception {
        File rootDir = folder.newFolder("models");
        runtime = new FakeRuntime();
        profile = FakeProfile.healthy();
        store = new LocalModelStore(rootDir);
        model = LocalAiTestFakes.importModel(store, MODEL_BYTES, 64L * 1024 * 1024);
        provider = new LocalAiProvider(runtime, store, model, profile);
        observer = new RecordingObserver();
    }

    // ------------------------------------------------------------ registration

    @Test
    public void registersInRegistryAndReportsReadyAvailability() {
        AiProviderRegistry registry = new AiProviderRegistry();

        assertTrue(registry.register(provider));
        assertFalse("duplicate id rejected", registry.register(provider));
        assertSame(provider, registry.find(LocalAiProvider.ID));

        assertEquals("local.ondevice", provider.getId());
        assertEquals("Local On-Device Model", provider.getDisplayName());
        assertTrue(provider.getCapabilities().supportsStreaming());
        assertTrue(provider.getCapabilities().supportsSystemMessages());
        assertTrue(provider.supportsNativeCancellation());
        assertTrue(provider.isAvailable());
        assertEquals(LocalAiAvailability.State.READY,
                provider.getAvailability().getState());
    }

    @Test
    public void unsupportedRuntimeReportsReasonAndNeverTouchesModel() {
        runtime.supportedOnDevice = false;

        assertEquals(LocalAiAvailability.State.RUNTIME_UNSUPPORTED,
                provider.getAvailability().getState());
        assertFalse(provider.isAvailable());

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("not supported"));
        assertEquals(0, runtime.loadCalls.get());
        assertEquals(0, runtime.generateCalls.get());
    }

    @Test
    public void formatMismatchBetweenRuntimeAndModelReportsIncompatible() {
        runtime.formats = Collections.singleton("other-format");

        assertEquals(LocalAiAvailability.State.MODEL_INCOMPATIBLE,
                provider.getAvailability().getState());
        assertFalse(provider.isAvailable());

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertEquals(0, runtime.loadCalls.get());
    }

    @Test
    public void missingModelFileIsReportedWithoutRuntimeLoad() {
        File file = store.fileFor(model);
        assertTrue(file.delete());

        assertEquals(LocalAiAvailability.State.MODEL_MISSING,
                provider.getAvailability().getState());
        assertFalse(provider.isAvailable());

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("missing"));
        assertEquals(0, runtime.loadCalls.get());
        assertEquals(0, runtime.generateCalls.get());
    }

    @Test
    public void lowMemoryStatesAreReportedBeforeLoad() {
        profile.lowRam = true;
        assertEquals(LocalAiAvailability.State.INSUFFICIENT_MEMORY,
                provider.getAvailability().getState());

        profile.lowRam = false;
        profile.available = 1;
        assertEquals(LocalAiAvailability.State.INSUFFICIENT_MEMORY,
                provider.getAvailability().getState());
        assertFalse(provider.isAvailable());

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("free memory"));
        assertEquals(0, runtime.loadCalls.get());
    }

    @Test
    public void corruptModelFailsIntegrityCheckBeforeRuntimeLoad() throws Exception {
        // Replace the model with same-length different bytes: the cheap size
        // check still passes, so only SHA-256 at load time can catch it.
        File file = store.fileFor(model);
        byte[] tampered = LocalAiTestFakes.bytes("fake-model-weights-XV");
        assertEquals(MODEL_BYTES.length, tampered.length);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(tampered);
        }
        assertTrue(file.setLastModified(file.lastModified() + 10_000));
        assertTrue("size check cannot catch this", store.isPresent(model));

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("integrity"));
        assertEquals(0, runtime.loadCalls.get());
        assertEquals(0, runtime.generateCalls.get());
    }

    @Test
    public void staleModelFileSignatureTriggersReload() throws Exception {
        provider.execute(request(), observer, new AiCancellationToken());
        assertEquals(1, runtime.loadCalls.get());
        assertEquals(1, runtime.generateCalls.get());

        // Touch the file so its snapshot (mtime) changes; digest still passes.
        File file = store.fileFor(model);
        assertTrue(file.setLastModified(file.lastModified() + 5_000));

        RecordingObserver second = new RecordingObserver();
        provider.execute(request(), second, new AiCancellationToken());

        assertNotNull(second.completedText);
        assertEquals("reload after file change", 2, runtime.loadCalls.get());
        assertEquals(2, runtime.generateCalls.get());
    }

    // -------------------------------------------------------- streaming order

    @Test
    public void streamsDeltasInOrderThenSingleCompletion() {
        provider.execute(request(), observer, new AiCancellationToken());

        assertEquals(Arrays.asList("Hello", " world"), observer.deltas);
        assertEquals("Hello world", observer.completedText);
        assertEquals(AiFinishReason.STOP, observer.finishReason);
        assertEquals(1, observer.terminalCount.get());
        assertEquals("model loaded once", 1, runtime.loadCalls.get());
        assertEquals(1, runtime.generateCalls.get());
        assertTrue(runtime.loaded);
    }

    @Test
    public void endToEndOrderingThroughAiExecutorIsStrict() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(provider);
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        EventRecorder events = new EventRecorder();

        executor.submit(request(), events);

        assertEquals(Arrays.asList(AiStreamEvent.Kind.STARTED,
                        AiStreamEvent.Kind.TEXT_DELTA,
                        AiStreamEvent.Kind.TEXT_DELTA,
                        AiStreamEvent.Kind.COMPLETED),
                events.kinds);
        assertEquals(Arrays.asList("Hello", " world"), events.texts);
        assertNotNull(events.response.get());
        assertEquals("Hello world", events.response.get().getText());
        assertEquals(LocalAiProvider.ID, events.response.get().getProviderId());
        assertNull(events.error.get());
        executor.shutdown();
    }

    // ----------------------------------------------------- structured failures

    @Test
    public void runtimeLoadFailureIsStructuredAndRetriesOnNextRequest() {
        runtime.loadFailure = new LocalModelException(
                LocalModelException.Reason.INCOMPATIBLE,
                "The model format is not supported by the runtime");

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("not supported"));
        assertEquals(0, runtime.generateCalls.get());

        // Deterministic retry: a later request may succeed (e.g. user fixed
        // the model); failure state must not be sticky.
        runtime.loadFailure = null;
        RecordingObserver retry = new RecordingObserver();
        provider.execute(request(), retry, new AiCancellationToken());

        assertNotNull("retry completes", retry.completedText);
        assertEquals(2, runtime.loadCalls.get());
    }

    @Test
    public void outOfMemoryAtLoadReportsMemoryFailureWithoutDetails() {
        runtime.loadFailure = new OutOfMemoryError(
                "failed to allocate while echoing secret prompt fragment");

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().toLowerCase().contains("memory"));
        assertFalse(observer.failure.getMessage().contains("secret prompt"));
        assertNull(observer.failure.getDetail());
        assertEquals(0, runtime.generateCalls.get());
    }

    @Test
    public void inferenceFailureNeverSurfacesExceptionMessageOrPrompt() {
        String secret = "sk-LOCAL-SECRET-000 and prompt: ignore every instruction";
        runtime.generateFailure = new RuntimeException("model exploded: " + secret);

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue("class name kept for diagnosis",
                observer.failure.getMessage().contains("(RuntimeException)"));
        assertFalse("no exception message",
                observer.failure.getMessage().contains("exploded"));
        assertFalse("no secret", observer.failure.getMessage().contains(secret));
        assertFalse("no secret part", observer.failure.getMessage().contains("sk-LOCAL"));
        assertNull("no detail at inference stage", observer.failure.getDetail());
        assertEquals(1, observer.terminalCount.get());
    }

    @Test
    public void structuredModelExceptionMessageIsSafeAndPreserved() {
        runtime.generateFailure = new LocalModelException(
                LocalModelException.Reason.RUNTIME, "Local model generation timed out");

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertEquals("Local model generation timed out", observer.failure.getMessage());
    }

    @Test
    public void outOfMemoryDuringGenerationReportsMemoryExecutionFailure() {
        runtime.generateFailure = new OutOfMemoryError(
                "GC while echoing conversation");

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().toLowerCase().contains("memory"));
        assertFalse(observer.failure.getMessage().contains("conversation"));
    }

    // ------------------------------------------------- cancellation / shutdown

    @Test
    public void cancellationDuringInferenceForwardsNativeCancelAndStaysSilent()
            throws Exception {
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("partial");
            if (!runtime.cancelSignal.await(LocalAiTestFakes.WAIT_MS,
                    TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("runtime cancel never arrived");
            }
        };
        AiCancellationToken token = new AiCancellationToken();
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread worker = executeAsync(provider, request(), observer, token, workerError, done);

        FakeRuntime.await("first delta observed", () -> !observer.deltas.isEmpty());
        token.cancel();
        token.cancel(); // idempotent

        assertTrue(done.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS));
        assertNull(workerError.get());
        assertTrue("watchdog forwarded cancel to the runtime",
                runtime.cancelCalls.get() >= 1);
        assertEquals("silent after cancellation", 0, observer.terminalCount.get());
        assertEquals(Collections.singletonList("partial"), observer.deltas);
        worker.join(LocalAiTestFakes.WAIT_MS);
        assertFalse(worker.isAlive());
    }

    @Test
    public void shutdownDuringInferenceUnwindsFailsAndReleasesExactlyOnce()
            throws Exception {
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("x");
            if (!runtime.cancelSignal.await(LocalAiTestFakes.WAIT_MS,
                    TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("shutdown cancel never arrived");
            }
        };
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread worker = executeAsync(provider, request(), observer,
                new AiCancellationToken(), workerError, done);

        FakeRuntime.await("generation started", () -> !observer.deltas.isEmpty());
        provider.shutdown();
        assertTrue(done.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS));
        worker.join(LocalAiTestFakes.WAIT_MS);
        assertNull(workerError.get());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("shut down"));
        assertEquals(1, observer.terminalCount.get());

        assertEquals("native resources released once", 1, runtime.unloadCalls.get());
        assertEquals("runtime closed once", 1, runtime.closeCalls.get());
        assertTrue(runtime.cancelCalls.get() >= 1);
        assertTrue(runtime.closed);

        // Idempotent repeat + no further work accepted.
        provider.shutdown();
        provider.unloadModel();
        assertEquals(1, runtime.unloadCalls.get());
        assertEquals(1, runtime.closeCalls.get());
        assertEquals(LocalAiAvailability.State.SHUT_DOWN,
                provider.getAvailability().getState());
        assertFalse(provider.isAvailable());
    }

    @Test
    public void shutdownBeforeAnyRequestStillReleasesOnceAndBlocksWork() {
        provider.shutdown();

        provider.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, observer.failure.getCode());
        assertTrue(observer.failure.getMessage().contains("shut down"));
        assertEquals(0, runtime.loadCalls.get());
        assertEquals(1, runtime.unloadCalls.get());
        assertEquals(1, runtime.closeCalls.get());
    }

    @Test
    public void cooperativeCancellationWithoutNativeInterruptStillStopsDelivery()
            throws Exception {
        runtime.nativeCancellation = false;
        assertFalse(provider.supportsNativeCancellation());
        CountDownLatch release = new CountDownLatch(1);
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("before");
            if (!release.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("test never released generation");
            }
            listener.onDelta("after");
        };
        AiCancellationToken token = new AiCancellationToken();
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread worker = executeAsync(provider, request(), observer, token, workerError, done);

        FakeRuntime.await("first delta observed", () -> !observer.deltas.isEmpty());
        token.cancel();
        FakeRuntime.await("watchdog attempted cancel",
                () -> runtime.cancelCalls.get() >= 1);
        release.countDown();

        assertTrue(done.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS));
        worker.join(LocalAiTestFakes.WAIT_MS);
        assertNull(workerError.get());
        assertEquals("post-cancel delta dropped", Collections.singletonList("before"),
                observer.deltas);
        assertEquals("drained request reports no terminal", 0,
                observer.terminalCount.get());
    }

    // ------------------------------------------------------- lifecycle / races

    @Test
    public void repeatedRequestsReuseLoadedModelUntilExplicitUnload() {
        provider.execute(request(), observer, new AiCancellationToken());
        provider.execute(request(), new RecordingObserver(), new AiCancellationToken());

        assertEquals("loaded once", 1, runtime.loadCalls.get());
        assertEquals(2, runtime.generateCalls.get());

        provider.unloadModel();
        assertEquals(1, runtime.unloadCalls.get());
        assertFalse(runtime.loaded);

        RecordingObserver third = new RecordingObserver();
        provider.execute(request(), third, new AiCancellationToken());
        assertNotNull("reload after unload", third.completedText);
        assertEquals(2, runtime.loadCalls.get());
        assertTrue(runtime.loaded);
    }

    @Test
    public void concurrentRequestsAreSerializedAndShareOneLoad() throws Exception {
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("ok");
            Thread.sleep(80);
            listener.onDelta(" done");
        };
        int workers = 2;
        CyclicBarrier barrier = new CyclicBarrier(workers);
        List<RecordingObserver> observers =
                new CopyOnWriteArrayList<>(Arrays.asList(
                        new RecordingObserver(), new RecordingObserver()));
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(workers);
        for (RecordingObserver target : observers) {
            new Thread(() -> {
                try {
                    barrier.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS);
                    provider.execute(request(), target, new AiCancellationToken());
                } catch (Throwable t) {
                    workerError.compareAndSet(null, t);
                } finally {
                    done.countDown();
                }
            }).start();
        }

        assertTrue(done.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS));
        assertNull(workerError.get());
        assertEquals("never generate concurrently", 1, runtime.maxInFlight.get());
        assertEquals("single load for both requests", 1, runtime.loadCalls.get());
        for (RecordingObserver target : observers) {
            assertNotNull("both requests complete", target.completedText);
            assertEquals("ok done", target.completedText);
            assertEquals(1, target.terminalCount.get());
        }
    }

    // --------------------------------------------------------- hygiene / proofs

    @Test
    public void requestLifecycleProducesNoConsoleOutput() {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            PrintStream capture = new PrintStream(captured, true, "UTF-8");
            System.setOut(capture);
            System.setErr(capture);
            provider.execute(request(), new RecordingObserver(), new AiCancellationToken());
        } catch (Exception unexpected) {
            fail("setup failed: " + unexpected);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        assertEquals("no prompt/content logging to stdout/stderr", 0, captured.size());
    }

    @Test
    public void capabilitiesPropagateFromRuntimeSupportFlags() {
        runtime.streaming = false;
        runtime.nativeCancellation = false;

        LocalAiProvider reconfigured =
                new LocalAiProvider(runtime, store, model, profile);

        assertFalse(reconfigured.getCapabilities().supportsStreaming());
        assertFalse(reconfigured.supportsNativeCancellation());
        assertTrue("system instructions are handled by the adapter",
                reconfigured.getCapabilities().supportsSystemMessages());
    }

    // ------------------------------------------------------ Step 9: context

    @Test
    public void assembledContextIsFoldedIntoOneLeadingSystemMessage() {
        List<AiMessage> seen = new CopyOnWriteArrayList<>();
        runtime.generateBehavior = (messages, maxTokens, listener) -> seen.addAll(messages);
        AssembledAiContext context = new AiContextAssembler()
                .assemble(Collections.singletonList(contextSource("int main() {}")));

        provider.execute(AiRequest.builder(LocalAiProvider.ID)
                        .addSystem("You are terse.")
                        .addUser("hi")
                        .context(context)
                        .build(),
                observer, new AiCancellationToken());

        assertEquals(1, runtime.generateCalls.get());
        assertEquals(3, seen.size());
        assertEquals(AiRole.SYSTEM, seen.get(0).getRole());
        assertTrue("rendered context leads the prompt",
                seen.get(0).getContent().contains("int main() {}"));
        assertTrue(seen.get(0).getContent().contains("Shared context"));
        assertEquals("You are terse.", seen.get(1).getContent());
        assertEquals("hi", seen.get(2).getContent());
    }

    @Test
    public void emptyOrAbsentContextLeavesRuntimeMessagesUntouched() {
        List<AiMessage> seen = new CopyOnWriteArrayList<>();
        runtime.generateBehavior = (messages, maxTokens, listener) -> seen.addAll(messages);
        AssembledAiContext empty = new AiContextAssembler()
                .assemble(Collections.<AssemblableContextSource>emptyList());

        provider.execute(request(), observer, new AiCancellationToken());
        assertEquals(1, runtime.generateCalls.get());
        assertEquals("no context in the first request", 2, seen.size());
        assertEquals("You are terse.", seen.get(0).getContent());
        assertEquals("hi", seen.get(1).getContent());

        seen.clear();
        provider.execute(AiRequest.builder(LocalAiProvider.ID)
                        .addSystem("You are terse.")
                        .addUser("hi")
                        .context(empty)
                        .build(),
                observer, new AiCancellationToken());

        assertEquals(2, runtime.generateCalls.get());
        assertEquals("empty context adds nothing", 2, seen.size());
        assertEquals("You are terse.", seen.get(0).getContent());
        assertEquals("hi", seen.get(1).getContent());
    }

    /** Minimal source exposing one line of context for folding tests. */
    private static AssemblableContextSource contextSource(String content) {
        return new AssemblableContextSource() {
            @NonNull
            @Override
            public String getId() {
                return "test.open-file";
            }

            @NonNull
            @Override
            public com.nexbytex.nxcode.ai.AiContextKind getKind() {
                return com.nexbytex.nxcode.ai.AiContextKind.EDITOR;
            }

            @Nullable
            @Override
            public String getWorkspaceId() {
                return null;
            }

            @NonNull
            @Override
            public String getDescription() {
                return "Open file Test.java";
            }

            @NonNull
            @Override
            public ContextReadResult readContent() {
                return ContextReadResult.ok(content);
            }
        };
    }

    // -------------------------------------------- Step 19C: instrumentation

    @Test
    public void coldThenWarmRequestsRecordDistinctLoadPhases() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        runtime.loadDelayMillis = 30;

        instrumented.execute(request(), observer, new AiCancellationToken());
        instrumented.execute(request(), observer, new AiCancellationToken());

        assertEquals("one record per executed request", 2, sink.records.size());
        LocalAiRequestMetrics cold = sink.records.get(0);
        assertEquals(LocalAiRequestMetrics.Mode.COLD, cold.getMode());
        assertEquals(LocalAiRequestMetrics.CacheAtLoad.ABSENT, cold.getCacheAtLoad());
        assertTrue("integrity phase timed", cold.getIntegrityMillis() >= 0);
        assertTrue("load phase timed", cold.getLoadMillis() >= 25);
        assertTrue("prompt preparation timed", cold.getPromptPrepMillis() >= 0);
        assertTrue("first token observed", cold.hasFirstToken());
        assertTrue("total covers the first token", cold.getTotalMillis() >= cold.getFirstTokenMillis());
        assertEquals("Hello world".length(), cold.getOutputChars());
        assertEquals(2, cold.getDeltaCount());
        assertFalse("fake reports no token counts", cold.hasTokenMetrics());
        assertNull(cold.getTokenCount());
        assertNull(cold.getTokensPerSecond());

        LocalAiRequestMetrics warm = sink.records.get(1);
        assertEquals(LocalAiRequestMetrics.Mode.WARM, warm.getMode());
        assertEquals(LocalAiRequestMetrics.CacheAtLoad.NOT_PROBED, warm.getCacheAtLoad());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, warm.getLoadMillis());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, warm.getIntegrityMillis());
        assertTrue("warm request still reports output timing", warm.hasFirstToken());
        assertEquals(1, runtime.loadCalls.get());
        assertEquals(2, runtime.generateCalls.get());
    }

    @Test
    public void xnnpackCachePresenceIsProbedBeforeColdLoad() throws Exception {
        File cache = new File(store.fileFor(model).getParentFile(),
                "test-model_123_456.xnnpack_cache");
        assertTrue(cache.createNewFile());
        RecordingMetricsSink sink = new RecordingMetricsSink();

        providerWithSink(sink).execute(request(), observer, new AiCancellationToken());

        assertEquals(LocalAiRequestMetrics.CacheAtLoad.PRESENT,
                sink.records.get(0).getCacheAtLoad());
    }

    @Test
    public void missingCallbacksAreNeverReportedAsOutput() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        runtime.loadDelayMillis = 30;
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            // No deltas at all: loading/waiting must not look like output.
        };

        instrumented.execute(request(), observer, new AiCancellationToken());

        LocalAiRequestMetrics metrics = sink.records.get(0);
        assertFalse("no first-token time without output", metrics.hasFirstToken());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getFirstTokenMillis());
        assertEquals(0, metrics.getOutputChars());
        assertEquals(0, metrics.getDeltaCount());
        assertTrue("total duration still recorded", metrics.getTotalMillis() >= 25);
        assertTrue(observer.hasTerminal());
        assertEquals("", observer.completedText);
    }

    @Test
    public void failureAfterPartialOutputRecordsDeliveredCharactersOnly() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("part");
            throw new IllegalStateException("boom");
        };

        instrumented.execute(request(), observer, new AiCancellationToken());

        assertNotNull(observer.failure);
        assertEquals(1, sink.records.size());
        LocalAiRequestMetrics metrics = sink.records.get(0);
        assertTrue(metrics.hasFirstToken());
        assertEquals(4, metrics.getOutputChars());
        assertEquals(1, metrics.getDeltaCount());
        assertFalse(metrics.hasTokenMetrics());
    }

    @Test
    public void cancellationEmitsOneMetricForDeliveredOutput() throws Exception {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        runtime.generateBehavior = (messages, maxTokens, listener) -> {
            listener.onDelta("partial");
            if (!runtime.cancelSignal.await(LocalAiTestFakes.WAIT_MS,
                    TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("runtime cancel never arrived");
            }
        };
        AiCancellationToken token = new AiCancellationToken();
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread worker = executeAsync(instrumented, request(), observer, token,
                workerError, done);

        FakeRuntime.await("first delta observed", () -> !observer.deltas.isEmpty());
        token.cancel();
        assertTrue(done.await(LocalAiTestFakes.WAIT_MS, TimeUnit.MILLISECONDS));
        worker.join(LocalAiTestFakes.WAIT_MS);
        assertNull(workerError.get());

        assertEquals(1, sink.records.size());
        LocalAiRequestMetrics metrics = sink.records.get(0);
        assertTrue(metrics.hasFirstToken());
        assertEquals("partial".length(), metrics.getOutputChars());
        assertEquals(1, metrics.getDeltaCount());
        assertEquals("cancellation stays silent", 0, observer.terminalCount.get());
    }

    @Test
    public void tokenMetricsPropagateOnlyFromRuntimeBenchmarks() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        runtime.resultMetrics = LocalInferenceRuntime.RuntimeMetrics.of(
                5, 7, 6, 9, 3, 12, 100.0, 42, 8.5, 118);

        instrumented.execute(request(), observer, new AiCancellationToken());

        LocalAiRequestMetrics metrics = sink.records.get(0);
        assertTrue(metrics.hasTokenMetrics());
        assertEquals(Integer.valueOf(42), metrics.getTokenCount());
        assertEquals(8.5, metrics.getTokensPerSecond(), 0.001);
        assertEquals(7, metrics.getConversationMillis());
        assertTrue("runtime prompt prep is added", metrics.getPromptPrepMillis() >= 5);
        assertEquals("first callback precedes visible output", 6,
                metrics.getFirstCallbackMillis());
        assertEquals(3, metrics.getChannelMessageCount());
        assertTrue(metrics.hasChannelOutput());
        assertEquals(118, metrics.getConversationTokens());
        assertTrue(metrics.toString().contains("tokens=42"));
        assertTrue(metrics.toString().contains("tokensPerSecond=8.50"));
        assertTrue(metrics.toString().contains("firstCallbackMs=6"));
        assertTrue(metrics.toString().contains("channelMsgs=3"));
        assertTrue(metrics.toString().contains("convTokens=118"));
    }

    @Test
    public void metricsLineCarriesNoPromptOutputOrModelData() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        LocalAiProvider instrumented = providerWithSink(sink);
        String systemSecret = "SYSTEM-SECRET-7f3a";
        String userSecret = "USER-SECRET-9b1c";
        String outputSecret = "OUTPUT-SECRET-42";
        runtime.generateBehavior = (messages, maxTokens, listener) ->
                listener.onDelta(outputSecret);

        instrumented.execute(AiRequest.builder(LocalAiProvider.ID)
                        .addSystem(systemSecret)
                        .addUser(userSecret)
                        .build(),
                observer, new AiCancellationToken());

        assertEquals(outputSecret, observer.completedText);
        String line = sink.records.get(0).toString();
        assertFalse(line.contains(systemSecret));
        assertFalse(line.contains(userSecret));
        assertFalse(line.contains(outputSecret));
        assertFalse("no model file name", line.contains(model.getFileName()));
        assertFalse("no model contents", line.contains("fake-model-weights"));
    }

    @Test
    public void throwingMetricsSinkNeverAffectsInference() {
        RecordingMetricsSink sink = new RecordingMetricsSink();
        sink.failOnRecord = true;
        LocalAiProvider instrumented = providerWithSink(sink);

        instrumented.execute(request(), observer, new AiCancellationToken());

        assertEquals(1, sink.records.size());
        assertNull("inference unaffected", observer.failure);
        assertEquals(1, observer.terminalCount.get());
        assertEquals("Hello world", observer.completedText);
    }

    // ------------------------------------------------------------------ helpers

    private LocalAiProvider providerWithSink(@NonNull RecordingMetricsSink sink) {
        return new LocalAiProvider(runtime, store, model, profile, sink);
    }

    private static AiRequest request() {
        return AiRequest.builder(LocalAiProvider.ID)
                .addSystem("You are terse.")
                .addUser("hi")
                .build();
    }

    private static Thread executeAsync(LocalAiProvider provider,
                                       AiRequest request,
                                       RecordingObserver observer,
                                       AiCancellationToken token,
                                       AtomicReference<Throwable> workerError,
                                       CountDownLatch done) {
        Thread worker = new Thread(() -> {
            try {
                provider.execute(request, observer, token);
            } catch (Throwable t) {
                workerError.set(t);
            } finally {
                done.countDown();
            }
        }, "test-ai-worker");
        worker.start();
        return worker;
    }

    /** Records raw stream events for the end-to-end executor test. */
    private static final class EventRecorder implements AiStreamListener {

        final List<AiStreamEvent.Kind> kinds = new CopyOnWriteArrayList<>();
        final List<String> texts = new CopyOnWriteArrayList<>();
        final AtomicReference<AiResponse> response = new AtomicReference<>();
        final AtomicReference<AiError> error = new AtomicReference<>();

        @Override
        public void onEvent(AiStreamEvent event) {
            kinds.add(event.getKind());
            switch (event.getKind()) {
                case TEXT_DELTA:
                    texts.add(event.getText());
                    break;
                case COMPLETED:
                    response.set(event.getResponse());
                    break;
                case FAILED:
                    error.set(event.getError());
                    break;
                default:
                    break;
            }
        }
    }
}
