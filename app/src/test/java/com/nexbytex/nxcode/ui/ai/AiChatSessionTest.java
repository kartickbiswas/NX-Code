package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiError;
import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiFinishReason;
import com.nexbytex.nxcode.ai.AiProvider;
import com.nexbytex.nxcode.ai.AiProviderCapabilities;
import com.nexbytex.nxcode.ai.AiProviderObserver;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.AiRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Step 19A: the chat session owns every guarantee the screen depends on —
 * one request at a time, accumulated streamed text, stop/cancel and no late
 * output after a terminal event.
 */
public class AiChatSessionTest {

    private static final String PROVIDER_ID = "fake.chat";
    private static final long WAIT_MS = 5_000L;

    private ExecutorService worker;
    private AiProviderRegistry registry;
    private AiExecutor executor;
    private AiChatSession session;

    @Before
    public void setUp() {
        worker = Executors.newSingleThreadExecutor();
        registry = new AiProviderRegistry();
        // Callbacks run directly on the worker thread; listener assertions use
        // latches, so no Android main looper is needed.
        executor = new AiExecutor(registry, worker, Runnable::run);
        session = new AiChatSession(executor);
    }

    @After
    public void tearDown() {
        session.cancel();
        executor.shutdown();
        worker.shutdownNow();
    }

    @Test
    public void streamsAccumulatedTextAndCompletesOnce() {
        registry.register(new FakeProvider((observer, token) -> {
            observer.onTextDelta("Hello");
            observer.onTextDelta(" world");
            observer.onCompleted("Hello world", AiFinishReason.STOP);
        }));
        RecordingListener listener = new RecordingListener();

        assertTrue(session.send(request(), 7L, listener));
        listener.awaitCompleted();

        assertEquals(2, listener.texts.size());
        assertEquals("Hello", listener.texts.get(0));
        assertEquals("Hello world", listener.texts.get(1));
        assertEquals(Long.valueOf(7L), listener.completedId);
        assertEquals("Hello world", listener.completedText);
        assertFalse(session.isRunning());
    }

    @Test
    public void duplicateSendWhileRunningIsRejected() {
        CountDownLatch release = new CountDownLatch(1);
        registry.register(new FakeProvider((observer, token) -> {
            observer.onTextDelta("start");
            await(release);
            observer.onCompleted("start done", AiFinishReason.STOP);
        }));
        RecordingListener listener = new RecordingListener();

        assertTrue(session.send(request(), 1L, listener));
        listener.awaitTextCount(1);
        assertFalse("a second send must not start", session.send(request(), 2L,
                new RecordingListener()));
        release.countDown();
        listener.awaitCompleted();
        assertFalse(session.isRunning());
    }

    @Test
    public void cancelDeliversPartialTextAndStopsFurtherOutput() {
        CountDownLatch firstDelta = new CountDownLatch(1);
        registry.register(new FakeProvider((observer, token) -> {
            observer.onTextDelta("partial");
            firstDelta.countDown();
            while (!token.isCancelled()) {
                sleep();
            }
            // Late output after cancellation must never reach the listener.
            observer.onTextDelta(" late");
            observer.onCompleted("partial late", AiFinishReason.STOP);
        }));
        RecordingListener listener = new RecordingListener();

        assertTrue(session.send(request(), 3L, listener));
        await(firstDelta);
        session.cancel();
        listener.awaitCancelled();

        assertTrue(listener.cancelled);
        assertEquals("partial", listener.cancelledText);
        assertEquals(1, listener.texts.size());
        await(() -> !session.isRunning());
        assertEquals(1, listener.texts.size());
        assertFalse(listener.completed);
    }

    @Test
    public void failureKeepsPartialTextAndReportsError() {
        registry.register(new FakeProvider((observer, token) -> {
            observer.onTextDelta("half");
            observer.onFailed(AiError.of(AiErrorCode.EXECUTION_FAILED, "boom"));
        }));
        AiExecutor failing = new AiExecutor(registry, Runnable::run, Runnable::run);
        AiChatSession failingSession = new AiChatSession(failing);
        RecordingListener listener = new RecordingListener();

        assertTrue(failingSession.send(request(), 4L, listener));
        await(() -> listener.failed);

        assertEquals("half", listener.failedText);
        assertNotNull(listener.failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, listener.failure.getCode());
        assertFalse(failingSession.isRunning());
    }

    @Test
    public void providerReturningWithoutTerminalIsReportedAsFailure() {
        registry.register(new FakeProvider((observer, token) -> { }));
        RecordingListener listener = new RecordingListener();

        assertTrue(session.send(request(), 5L, listener));
        await(() -> listener.failed);

        assertNotNull(listener.failure);
        assertEquals(AiErrorCode.EXECUTION_FAILED, listener.failure.getCode());
        assertTrue(listener.texts.isEmpty());
    }

    @Test
    public void completedRequestIgnoresLateDeltasFromItsProvider() {
        Holder<AiProviderObserver> stored = new Holder<>();
        registry.register(new FakeProvider((observer, token) -> {
            stored.value = observer;
            observer.onTextDelta("done");
            observer.onCompleted("done", AiFinishReason.STOP);
        }));
        RecordingListener listener = new RecordingListener();

        assertTrue(session.send(request(), 6L, listener));
        listener.awaitCompleted();

        if (stored.value != null) {
            stored.value.onTextDelta("late");
            stored.value.onCompleted("late", AiFinishReason.STOP);
        }
        sleep();
        assertEquals(1, listener.texts.size());
        assertEquals("done", listener.completedText);
        assertEquals(1, listener.completions);
    }

    @Test
    public void nextRequestAfterCompletionStartsCleanly() {
        registry.register(new FakeProvider((observer, token) -> {
            observer.onTextDelta("one");
            observer.onCompleted("one", AiFinishReason.STOP);
        }));
        RecordingListener first = new RecordingListener();
        assertTrue(session.send(request(), 10L, first));
        first.awaitCompleted();

        RecordingListener second = new RecordingListener();
        assertTrue("session must accept a request after completion",
                session.send(request(), 11L, second));
        second.awaitCompleted();

        assertEquals(Long.valueOf(11L), second.completedId);
        assertEquals("one", second.completedText);
        assertEquals(1, second.texts.size());
    }

    @Test
    public void requestCarriesUserMessage() {
        Holder<AiRequest> seen = new Holder<>();
        AiProvider capturing = new FakeProvider((observer, token) ->
                observer.onCompleted("ok", AiFinishReason.STOP)) {
            @Override
            public void execute(@NonNull AiRequest request,
                                @NonNull AiProviderObserver observer,
                                @NonNull AiCancellationToken cancellation) {
                seen.value = request;
                super.execute(request, observer, cancellation);
            }
        };
        registry.register(capturing);

        assertTrue(session.send(AiRequest.builder(capturing.getId())
                .addUser("hi")
                .build(), 12L, new RecordingListener()));
        await(() -> seen.value != null);

        assertNotNull(seen.value);
        assertEquals(1, seen.value.getMessages().size());
        assertEquals("hi", seen.value.getMessages().get(0).getContent());
    }

    // ------------------------------------------------------------------ helpers

    @NonNull
    private static AiRequest request() {
        return AiRequest.builder(PROVIDER_ID).addUser("hello").build();
    }

    private interface Script {
        void run(@NonNull AiProviderObserver observer, @NonNull AiCancellationToken token)
                throws Exception;
    }

    private static class FakeProvider implements AiProvider {

        private final String id;
        private final Script script;

        FakeProvider(Script script) {
            this(PROVIDER_ID, script);
        }

        FakeProvider(String id, Script script) {
            this.id = id;
            this.script = script;
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Fake " + id;
        }

        @NonNull
        @Override
        public AiProviderCapabilities getCapabilities() {
            return AiProviderCapabilities.of(true, true);
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public void execute(@NonNull AiRequest request,
                            @NonNull AiProviderObserver observer,
                            @NonNull AiCancellationToken cancellation) {
            try {
                script.run(observer, cancellation);
            } catch (RuntimeException | Error unchecked) {
                throw unchecked;
            } catch (Exception checked) {
                throw new IllegalStateException(checked);
            }
        }
    }

    private static final class RecordingListener implements AiChatSession.Listener {

        final List<String> texts = new CopyOnWriteArrayList<>();
        final CountDownLatch completedLatch = new CountDownLatch(1);
        final CountDownLatch cancelledLatch = new CountDownLatch(1);
        volatile Long completedId;
        volatile String completedText;
        volatile int completions;
        volatile boolean completed;
        volatile boolean cancelled;
        volatile String cancelledText;
        volatile boolean failed;
        volatile String failedText;
        volatile AiError failure;

        @Override
        public void onText(long messageId, @NonNull String accumulatedText) {
            texts.add(accumulatedText);
        }

        @Override
        public void onCompleted(long messageId, @NonNull String text) {
            completedId = messageId;
            completedText = text;
            completed = true;
            completions++;
            completedLatch.countDown();
        }

        @Override
        public void onFailed(long messageId, String partialText, @NonNull AiError error) {
            failed = true;
            failedText = partialText;
            failure = error;
        }

        @Override
        public void onCancelled(long messageId, String partialText) {
            cancelled = true;
            cancelledText = partialText;
            cancelledLatch.countDown();
        }

        void awaitCompleted() {
            await(completedLatch);
        }

        void awaitCancelled() {
            await(cancelledLatch);
        }

        void awaitTextCount(int count) {
            await(() -> texts.size() >= count);
        }
    }

    /** Small mutable holder so a lambda can publish a value to the test. */
    private static final class Holder<T> {
        volatile T value;
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("condition not met within " + WAIT_MS + "ms");
            }
            sleep();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_MS, TimeUnit.MILLISECONDS)) {
                fail("latch not released within " + WAIT_MS + "ms");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting");
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("interrupted");
        }
    }
}
