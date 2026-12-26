package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.ai.AiStreamEvent.Kind;
import com.nexbytex.nxcode.ai.AiTestFakes.FakeProvider;
import com.nexbytex.nxcode.ai.AiTestFakes.RecordingListener;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Executor lifecycle: ordered streaming events, structured failures,
 * cancellation (mid-stream, queued, repeated, after completion), provider
 * contract violations with cleanup, callback indirection, shutdown, and
 * concurrent requests.
 */
public class AiExecutorTest {

    private static final long WAIT_MS = 5000;

    // ------------------------------------------------------------ happy path

    @Test
    public void streamingEventsArriveInStrictOrder() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            observer.onTextDelta("Hel");
            observer.onTextDelta("lo");
            observer.onCompleted("Hello", AiFinishReason.STOP);
        }));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);

        assertEquals(AiRequestState.COMPLETED, execution.getState());
        assertEquals(Arrays.asList(Kind.STARTED, Kind.TEXT_DELTA, Kind.TEXT_DELTA, Kind.COMPLETED),
                listener.kinds());
        assertEquals("Hel", listener.events.get(1).getText());
        assertEquals("lo", listener.events.get(2).getText());

        AiResponse response = listener.events.get(3).getResponse();
        assertNotNull(response);
        assertEquals("executor normalizes ids", execution.getRequestId(), response.getRequestId());
        assertEquals("fake", response.getProviderId());
        assertEquals("Hello", response.getText());
        assertEquals(AiFinishReason.STOP, response.getFinishReason());
        executor.shutdown();
    }

    @Test
    public void eventsAreDeliveredThroughTheCallbackExecutor() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            observer.onTextDelta("chunk");
            observer.onCompleted("chunk", AiFinishReason.STOP);
        }));
        List<Runnable> queued = new ArrayList<>();
        AiExecutor executor = new AiExecutor(registry, Runnable::run, queued::add);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);

        // Worker side finished, but nothing reached the listener yet.
        assertEquals(AiRequestState.COMPLETED, execution.getState());
        assertTrue("listener untouched before drain", listener.events.isEmpty());
        assertEquals(3, queued.size());

        for (Runnable callback : new ArrayList<>(queued)) {
            callback.run();
        }
        assertEquals(Arrays.asList(Kind.STARTED, Kind.TEXT_DELTA, Kind.COMPLETED),
                listener.kinds());
    }

    // -------------------------------------------------------- structured failures

    @Test
    public void unknownProviderFailsWithoutStarting() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(FakeProvider.completing("other"));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("missing"), listener);

        assertEquals(AiRequestState.FAILED, execution.getState());
        assertEquals(Collections.singletonList(Kind.FAILED), listener.kinds());
        AiError error = listener.events.get(0).getError();
        assertNotNull(error);
        assertEquals(AiErrorCode.PROVIDER_NOT_FOUND, error.getCode());
        assertTrue(error.getMessage().contains("missing"));
    }

    @Test
    public void unavailableProviderFailsExplicitlyWithoutExecution() {
        AiProviderRegistry registry = new AiProviderRegistry();
        FakeProvider offline = new FakeProvider("remote.api", false,
                (request, observer, cancellation) -> observer.onCompleted("x", AiFinishReason.STOP));
        registry.register(offline);
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("remote.api"), listener);

        assertEquals(AiRequestState.FAILED, execution.getState());
        assertEquals(Collections.singletonList(Kind.FAILED), listener.kinds());
        assertEquals(AiErrorCode.PROVIDER_UNAVAILABLE, listener.events.get(0).getError().getCode());
        assertEquals("unavailable provider must not run", 0, offline.executions);
    }

    @Test
    public void providerExceptionBecomesSanitizedFailure() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            throw new RuntimeException("auth failed Bearer abcSECRET123 sk-abcdef123456");
        }));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);

        assertEquals(AiRequestState.FAILED, execution.getState());
        assertEquals("provider was running when it threw",
                Arrays.asList(Kind.STARTED, Kind.FAILED), listener.kinds());
        AiError error = listener.events.get(1).getError();
        assertNotNull(error);
        assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
        String detail = error.getDetail();
        assertNotNull(detail);
        assertTrue(detail.contains("RuntimeException"));
        assertFalse("bearer token must not leak", detail.contains("abcSECRET123"));
        assertFalse("api key must not leak", detail.contains("sk-abcdef123456"));
        assertTrue(detail.contains("[redacted]"));
        assertFalse(error.toString().contains("abcSECRET123"));
    }

    @Test
    public void providerReturningWithoutTerminalResultFails() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(FakeProvider.silent("fake"));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);

        assertEquals(AiRequestState.FAILED, execution.getState());
        assertEquals("provider started before the contract violation",
                Arrays.asList(Kind.STARTED, Kind.FAILED), listener.kinds());
        AiError error = listener.events.get(1).getError();
        assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
        assertTrue(error.getMessage().contains("terminal result"));
    }

    @Test
    public void executorRemainsUsableAfterProviderFailure() {
        AiProviderRegistry registry = new AiProviderRegistry();
        int[] calls = {0};
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            if (calls[0]++ == 0) {
                throw new IllegalStateException("first run explodes");
            }
            observer.onCompleted("recovered", AiFinishReason.STOP);
        }));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);

        RecordingListener first = new RecordingListener();
        executor.submit(request("fake"), first);
        assertEquals(Arrays.asList(Kind.STARTED, Kind.FAILED), first.kinds());

        RecordingListener second = new RecordingListener();
        AiExecution retry = executor.submit(request("fake"), second);
        assertEquals("cleanup must not poison later requests",
                AiRequestState.COMPLETED, retry.getState());
        assertEquals(Arrays.asList(Kind.STARTED, Kind.COMPLETED), second.kinds());
        assertEquals("recovered", second.events.get(1).getResponse().getText());
        executor.shutdown();
    }

    @Test
    public void rejectedWorkerDeliversFailedTerminalEvent() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(FakeProvider.completing("fake"));
        AiExecutor executor = new AiExecutor(registry,
                task -> {
                    throw new RejectedExecutionException("worker closed");
                },
                Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);

        assertEquals(AiRequestState.FAILED, execution.getState());
        assertEquals(Collections.singletonList(Kind.FAILED), listener.kinds());
        AiError error = listener.events.get(0).getError();
        assertEquals(AiErrorCode.EXECUTION_FAILED, error.getCode());
        assertTrue(error.getMessage().contains("rejected"));
    }

    // ------------------------------------------------------------- cancellation

    @Test
    public void cancelWhileQueuedNeverStartsProviderAndRepeatedCancelIsNoOp() throws Exception {
        AiProviderRegistry registry = new AiProviderRegistry();
        FakeProvider provider = FakeProvider.completing("fake");
        registry.register(provider);

        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch occupyStarted = new CountDownLatch(1);
        CountDownLatch occupyRelease = new CountDownLatch(1);
        worker.execute(() -> {
            occupyStarted.countDown();
            try {
                occupyRelease.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        AiExecutor executor = new AiExecutor(registry, worker, Runnable::run);
        RecordingListener listener = new RecordingListener();
        try {
            assertTrue(occupyStarted.await(5, TimeUnit.SECONDS));
            AiExecution execution = executor.submit(request("fake"), listener);

            assertEquals("queued request starts IDLE", AiRequestState.IDLE, execution.getState());
            assertTrue("no events before the worker starts", listener.events.isEmpty());

            execution.cancel();
            execution.cancel(); // repeated cancellation is a no-op

            assertEquals(AiRequestState.CANCELLED, execution.getState());
            assertEquals("exactly one CANCELLED event",
                    Collections.singletonList(Kind.CANCELLED), listener.kinds());

            // Graceful shutdown drains the queued task; when the worker is done,
            // the cancelled submission has been processed (and skipped).
            occupyRelease.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));

            assertEquals("provider must never run", 0, provider.executions);
            assertEquals("no events after cancellation",
                    Collections.singletonList(Kind.CANCELLED), listener.kinds());
        } finally {
            occupyRelease.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    public void cancelDuringStreamingDeliversSingleCancelledAndDropsLateEvents() throws Exception {
        AiProviderRegistry registry = new AiProviderRegistry();
        CountDownLatch streaming = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<AiCancellationToken> seenToken = new AtomicReference<>();
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            seenToken.set(cancellation);
            observer.onTextDelta("one");
            streaming.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // Both of these race the cancellation and must be dropped.
            observer.onTextDelta("two");
            observer.onCompleted("late", AiFinishReason.STOP);
        }));

        ExecutorService worker = Executors.newSingleThreadExecutor();
        AiExecutor executor = new AiExecutor(registry, worker, Runnable::run);
        RecordingListener listener = new RecordingListener();
        try {
            AiExecution execution = executor.submit(request("fake"), listener);
            assertTrue(streaming.await(5, TimeUnit.SECONDS));
            await(() -> execution.getState() == AiRequestState.RUNNING, "request running");

            execution.cancel();
            await(() -> execution.getState() == AiRequestState.CANCELLED, "cancelled state");
            assertTrue("provider sees the flipped token",
                    seenToken.get() != null && seenToken.get().isCancelled());

            release.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));

            assertEquals(Arrays.asList(Kind.STARTED, Kind.TEXT_DELTA, Kind.CANCELLED),
                    listener.kinds());
            assertEquals("one", listener.events.get(1).getText());
        } finally {
            release.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    public void cancelAfterCompletionIsNoOp() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(FakeProvider.completing("fake"));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);
        RecordingListener listener = new RecordingListener();

        AiExecution execution = executor.submit(request("fake"), listener);
        assertEquals(AiRequestState.COMPLETED, execution.getState());

        execution.cancel();
        execution.cancel();

        assertEquals("terminal state is final", AiRequestState.COMPLETED, execution.getState());
        assertEquals("no CANCELLED event after completion",
                Arrays.asList(Kind.STARTED, Kind.COMPLETED), listener.kinds());
        executor.shutdown();
    }

    // ----------------------------------------------------------------- lifecycle

    @Test
    public void shutdownRejectsSubmitsAndIsIdempotent() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(FakeProvider.completing("fake"));
        AiExecutor executor = new AiExecutor(registry, Runnable::run, Runnable::run);

        executor.shutdown();
        executor.shutdown(); // idempotent

        try {
            executor.submit(request("fake"), new RecordingListener());
            fail("expected IllegalStateException after shutdown");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("shut down"));
        }
        executor.close(); // also idempotent via AutoCloseable
    }

    @Test
    public void concurrentRequestsCompleteIndependently() throws Exception {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(new FakeProvider("fake", true, (request, observer, cancellation) -> {
            observer.onTextDelta("d:" + request.getId());
            observer.onCompleted("done-" + request.getId(), AiFinishReason.STOP);
        }));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        AiExecutor executor = new AiExecutor(registry, pool, Runnable::run);
        try {
            int count = 8;
            List<AiExecution> executions = new ArrayList<>();
            List<RecordingListener> listeners = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                RecordingListener listener = new RecordingListener();
                listeners.add(listener);
                executions.add(executor.submit(request("fake"), listener));
            }

            for (int i = 0; i < count; i++) {
                AiExecution execution = executions.get(i);
                await(() -> execution.getState() == AiRequestState.COMPLETED,
                        "request " + i + " completed");
            }

            for (int i = 0; i < count; i++) {
                AiExecution execution = executions.get(i);
                RecordingListener listener = listeners.get(i);
                assertEquals("request " + i,
                        Arrays.asList(Kind.STARTED, Kind.TEXT_DELTA, Kind.COMPLETED),
                        listener.kinds());
                AiResponse response = listener.events.get(2).getResponse();
                assertNotNull(response);
                assertEquals("request " + i + " keeps its own id",
                        execution.getRequestId(), response.getRequestId());
                assertEquals("done-" + execution.getRequestId(), response.getText());
            }
        } finally {
            executor.shutdown();
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AiRequest request(String providerId) {
        return AiRequest.builder(providerId).addUser("hello").build();
    }

    private interface Condition {
        boolean ok();
    }

    private static void await(Condition condition, String what) {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (!condition.ok()) {
            if (System.currentTimeMillis() > deadline) {
                fail("timed out waiting for " + what);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
    }
}
