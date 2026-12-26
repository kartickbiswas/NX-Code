package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.ai.AiCancellationToken;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Background assembly: off-thread execution, callback-executor delivery,
 * cancellation wiring, and shutdown semantics.
 */
public class AiContextRunnerTest {

    private static final long WAIT_MS = 5000;

    private static List<AssemblableContextSource> oneSource() {
        return Collections.<AssemblableContextSource>singletonList(
                new ContextTestFakes.CountingSource("a", ContextReadResult.ok("payload")));
    }

    @Test
    public void runsOffCallerThreadAndDeliversThroughCallbackExecutor() {
        // Background executor records the work; we run it on a separate thread
        // to prove the caller thread never performs assembly itself.
        List<Runnable> queuedJobs = new ArrayList<>();
        List<Runnable> queuedCallbacks = new ArrayList<>();
        AiContextRunner runner = new AiContextRunner(null,
                queuedJobs::add, queuedCallbacks::add);
        AtomicReference<AssembledAiContext> delivered = new AtomicReference<>();

        runner.submit(oneSource(), null, delivered::set);

        assertEquals("assembly not run on the caller", 1, queuedJobs.size());
        assertEquals("callback is queued by the job, not the submitter",
                0, queuedCallbacks.size());
        Thread worker = new Thread(queuedJobs.get(0), "test-bg");
        worker.start();
        try {
            worker.join(WAIT_MS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        assertEquals("callback queued once assembly finished", 1, queuedCallbacks.size());
        assertEquals("callback still waits for its executor", null, delivered.get());
        queuedCallbacks.get(0).run();

        assertNotNull(delivered.get());
        assertTrue(delivered.get().hasContent());
        assertEquals("payload", delivered.get().getSegments().get(0).getContent());
        runner.shutdown();
    }

    @Test
    public void cancelledTokenDeliversCancelledResult() {
        List<Runnable> queuedJobs = new ArrayList<>();
        AiContextRunner runner = new AiContextRunner(null,
                queuedJobs::add, Runnable::run);
        AtomicReference<AssembledAiContext> delivered = new AtomicReference<>();

        AiCancellationToken token = runner.submit(oneSource(), null, delivered::set);
        token.cancel();
        queuedJobs.get(0).run();

        assertNotNull(delivered.get());
        assertTrue(delivered.get().isCancelled());
        assertTrue(delivered.get().isEmpty());
        runner.shutdown();
    }

    @Test
    public void submitAfterShutdownThrows() {
        AiContextRunner runner = new AiContextRunner(null, Runnable::run, Runnable::run);
        runner.shutdown();
        runner.shutdown(); // idempotent

        try {
            runner.submit(oneSource(), null, context -> fail("no delivery expected"));
            fail("expected IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("shut down"));
        }
    }

    @Test
    public void ownedWorkerRunsOnNamedDaemonThread() throws Exception {
        AiContextRunner runner = new AiContextRunner();
        CountDownLatch delivered = new CountDownLatch(1);
        AtomicReference<Thread> callbackThread = new AtomicReference<>();

        runner.submit(oneSource(), null, context -> {
            callbackThread.set(Thread.currentThread());
            delivered.countDown();
        });

        assertTrue(delivered.await(WAIT_MS, TimeUnit.MILLISECONDS));
        Thread thread = callbackThread.get();
        assertNotNull(thread);
        assertFalse("callback thread must be the owned worker", thread == Thread.currentThread());
        assertEquals("nx-ai-context", thread.getName());
        assertTrue("owned worker must be a daemon", thread.isDaemon());
        runner.shutdown();
    }

    @Test
    public void workspaceFilterIsForwardedToAssembly() {
        List<Runnable> queuedJobs = new ArrayList<>();
        AiContextRunner runner = new AiContextRunner(null,
                queuedJobs::add, Runnable::run);
        List<AssemblableContextSource> input = Arrays.asList(
                ContextTestFakes.workspaceSource("mine", "ws-1", "x"),
                ContextTestFakes.workspaceSource("theirs", "ws-2", "y"));
        AtomicReference<AssembledAiContext> delivered = new AtomicReference<>();

        runner.submit(input, "ws-1", delivered::set);
        queuedJobs.get(0).run();

        assertNotNull(delivered.get());
        assertEquals(ContextOutcome.INCLUDED, delivered.get().getSegments().get(0).getOutcome());
        assertEquals(ContextOutcome.OUT_OF_SCOPE, delivered.get().getSegments().get(1).getOutcome());
        runner.shutdown();
    }

    @Test
    public void assemblerInstanceIsHonored() {
        AiContextLimits tiny = AiContextLimits.builder()
                .maxSegmentChars(3).maxTotalChars(3).build();
        List<Runnable> queuedJobs = new ArrayList<>();
        AiContextRunner runner = new AiContextRunner(new AiContextAssembler(tiny),
                queuedJobs::add, Runnable::run);
        AtomicReference<AssembledAiContext> delivered = new AtomicReference<>();

        runner.submit(oneSource(), null, delivered::set);
        queuedJobs.get(0).run();

        assertNotNull(delivered.get());
        assertEquals(ContextOutcome.TRUNCATED, delivered.get().getSegments().get(0).getOutcome());
        assertEquals("pay", delivered.get().getSegments().get(0).getContent());
        assertSame(tiny, delivered.get().getLimits());
        runner.shutdown();
    }
}
