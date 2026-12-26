package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Registration, duplicate handling, lookup, removal and thread-safety. */
public class AiProviderRegistryTest {

    @Test
    public void registerAndFindById() {
        AiProviderRegistry registry = new AiProviderRegistry();
        AiProvider provider = AiTestFakes.FakeProvider.completing("local.fake");

        assertTrue(registry.register(provider));
        assertEquals(1, registry.size());
        assertSame(provider, registry.find("local.fake"));
        assertNull(registry.find("missing"));
        assertNull(registry.find(null));
    }

    @Test
    public void duplicateIdIsRejectedAndFirstWins() {
        AiProviderRegistry registry = new AiProviderRegistry();
        AiProvider first = AiTestFakes.FakeProvider.completing("dup");
        AiProvider second = AiTestFakes.FakeProvider.completing("dup");

        assertTrue(registry.register(first));
        assertFalse("duplicate id must be rejected", registry.register(second));
        assertEquals(1, registry.size());
        assertSame("original registration must survive", first, registry.find("dup"));
    }

    @Test
    public void blankOrNullProviderIsRejected() {
        AiProviderRegistry registry = new AiProviderRegistry();
        assertFalse(registry.register(null));
        assertFalse(registry.register(AiTestFakes.FakeProvider.completing("   ")));
        assertEquals(0, registry.size());
    }

    @Test
    public void unregisterRemovesOnlyExistingIds() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(AiTestFakes.FakeProvider.completing("a"));

        assertTrue(registry.unregister("a"));
        assertFalse("second removal must fail", registry.unregister("a"));
        assertFalse(registry.unregister(null));
        assertNull(registry.find("a"));
        assertEquals(0, registry.size());
    }

    @Test
    public void providersSnapshotPreservesOrderAndIsImmutable() {
        AiProviderRegistry registry = new AiProviderRegistry();
        registry.register(AiTestFakes.FakeProvider.completing("first"));
        registry.register(AiTestFakes.FakeProvider.completing("second"));
        registry.register(AiTestFakes.FakeProvider.completing("third"));

        List<AiProvider> snapshot = registry.getProviders();
        assertEquals(3, snapshot.size());
        assertEquals("first", snapshot.get(0).getId());
        assertEquals("second", snapshot.get(1).getId());
        assertEquals("third", snapshot.get(2).getId());
        try {
            snapshot.add(AiTestFakes.FakeProvider.completing("fourth"));
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // expected
        }

        // Unregistering later must not mutate an existing snapshot.
        registry.unregister("second");
        assertEquals(3, snapshot.size());
    }

    @Test
    public void unavailableProviderIsStillListedButReportsAvailability() {
        AiProviderRegistry registry = new AiProviderRegistry();
        AiProvider offline = new AiTestFakes.FakeProvider("remote.api", false,
                (request, observer, cancellation) -> { });
        assertTrue(registry.register(offline));

        List<AiProvider> listed = registry.getProviders();
        assertEquals(1, listed.size());
        assertNotNull(registry.find("remote.api"));
        assertFalse("unavailability is explicit, not hidden",
                registry.find("remote.api").isAvailable());
    }

    @Test
    public void concurrentRegistrationAndRemovalStayConsistent() throws Exception {
        final AiProviderRegistry registry = new AiProviderRegistry();
        final int threadCount = 4;
        final int perThread = 10;
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch registered = new CountDownLatch(threadCount);
        final CountDownLatch removed = new CountDownLatch(threadCount);
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);

        try {
            for (int t = 0; t < threadCount; t++) {
                final int index = t;
                pool.execute(() -> {
                    awaitQuiet(start);
                    for (int i = 0; i < perThread; i++) {
                        registry.register(AiTestFakes.FakeProvider.completing("p" + index + "-" + i));
                    }
                    registered.countDown();
                });
            }
            start.countDown();
            assertTrue("registrations finish", registered.await(5, TimeUnit.SECONDS));
            assertEquals(threadCount * perThread, registry.size());

            // Every thread removes a different thread's ids concurrently.
            for (int t = 0; t < threadCount; t++) {
                final int victim = (t + 2) % threadCount;
                pool.execute(() -> {
                    awaitQuiet(start);
                    for (int i = 0; i < perThread; i++) {
                        registry.unregister("p" + victim + "-" + i);
                    }
                    removed.countDown();
                });
            }
            assertTrue("removals finish", removed.await(5, TimeUnit.SECONDS));
            assertEquals(0, registry.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private static void awaitQuiet(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
