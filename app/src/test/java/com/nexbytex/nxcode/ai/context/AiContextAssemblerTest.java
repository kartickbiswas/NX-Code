package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Assembly semantics: explicit-only selection, deterministic order, size caps,
 * redaction-before-size, workspace isolation, structured outcome mapping,
 * cancellation and concurrency safety.
 */
public class AiContextAssemblerTest {

    private static List<AssemblableContextSource> sources(AssemblableContextSource... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    private static ContextTestFakes.CountingSource ok(String id, String content) {
        return new ContextTestFakes.CountingSource(id, ContextReadResult.ok(content));
    }

    // --------------------------------------------------------- explicit + order

    @Test
    public void emptySourceListYieldsEmptyContext() {
        AssembledAiContext context =
                new AiContextAssembler().assemble(Collections.<AssemblableContextSource>emptyList());

        assertTrue(context.isEmpty());
        assertFalse(context.hasContent());
        assertEquals(0, context.getSegments().size());
        assertEquals(0, context.getTotalIncludedChars());
        assertFalse(context.isCancelled());
    }

    @Test
    public void sourcesCombineInGivenOrderDeterministically() {
        AiContextAssembler assembler = new AiContextAssembler();
        List<AssemblableContextSource> input =
                sources(ok("a", "alpha"), ok("b", "beta"), ok("c", "gamma"));

        AssembledAiContext first = assembler.assemble(input);
        AssembledAiContext second = assembler.assemble(input);

        List<String> ids = new ArrayList<>();
        for (ContextSegment segment : first.getSegments()) {
            ids.add(segment.getId());
        }
        assertEquals(Arrays.asList("a", "b", "c"), ids);
        assertEquals(AiContextKind.EDITOR, first.getSegments().get(0).getKind());
        // Deterministic: same inputs, same segment order and totals.
        assertEquals(first.getTotalIncludedChars(), second.getTotalIncludedChars());
        assertEquals(AiContextRenderer.render(first), AiContextRenderer.render(second));
        assertEquals(first.getSegments().get(1).getContent(),
                second.getSegments().get(1).getContent());
    }

    // ------------------------------------------------------------- size limits

    @Test
    public void oversizedSegmentIsTruncatedWithHeadKeptAndNote() {
        AiContextLimits limits = AiContextLimits.builder()
                .maxSegmentChars(10).maxTotalChars(100).build();
        ContextTestFakes.CountingSource source = ok("big", "0123456789ABCDEF");

        AssembledAiContext context =
                new AiContextAssembler(limits).assemble(sources(source));

        ContextSegment segment = context.getSegments().get(0);
        assertEquals(ContextOutcome.TRUNCATED, segment.getOutcome());
        assertEquals("0123456789", segment.getContent());
        assertEquals(16, segment.getOriginalChars());
        assertEquals(10, segment.getIncludedChars());
        assertNotNull(segment.getOmissionNote());
        assertTrue("note reports omitted chars",
                segment.getOmissionNote().contains("6"));
        assertEquals(10, context.getTotalIncludedChars());
        assertTrue(context.anyTruncated());
    }

    @Test
    public void exhaustedBudgetOmitsLaterSourcesEntirely() {
        AiContextLimits limits = AiContextLimits.builder()
                .maxSegmentChars(10).maxTotalChars(10).build();
        ContextTestFakes.CountingSource first = ok("first", "1234567890");
        ContextTestFakes.CountingSource second = ok("second", "abcdefghij");

        AssembledAiContext context = new AiContextAssembler(limits)
                .assemble(sources(first, second));

        assertEquals(ContextOutcome.INCLUDED, context.getSegments().get(0).getOutcome());
        assertEquals(ContextOutcome.OMITTED, context.getSegments().get(1).getOutcome());
        assertNull(context.getSegments().get(1).getContent());
        assertEquals(0, context.getSegments().get(1).getIncludedChars());
        assertTrue(context.getSegments().get(1).getOmissionNote().contains("budget"));
        assertEquals(10, context.getTotalIncludedChars());
    }

    @Test
    public void limitsAreValidatedAtBuildTime() {
        try {
            AiContextLimits.builder().maxSegmentChars(0).build();
            org.junit.Assert.fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("maxSegmentChars"));
        }
        try {
            AiContextLimits.builder().maxSegmentChars(100).maxTotalChars(10).build();
            org.junit.Assert.fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("maxTotalChars"));
        }
    }

    // --------------------------------------------------------------- redaction

    @Test
    public void secretsAreRedactedBeforeSizeAccounting() {
        String raw = "key = AKIA" + "ABCDEFGHIJKLMNOP" + "; rest";
        ContextTestFakes.CountingSource source = ok("s", raw);

        AssembledAiContext context =
                new AiContextAssembler().assemble(sources(source));

        ContextSegment segment = context.getSegments().get(0);
        assertEquals(ContextOutcome.INCLUDED, segment.getOutcome());
        assertTrue(segment.isRedacted());
        assertNotNull(segment.getContent());
        assertFalse(segment.getContent().contains("AKIA"));
        assertTrue(segment.getContent().contains(SecretRedactor.MASK));
        // Size accounting uses the redacted length.
        assertEquals(segment.getContent().length(), segment.getIncludedChars());
        assertTrue(segment.getOriginalChars() > segment.getIncludedChars());
    }

    // ----------------------------------------------------------- cancellation

    @Test
    public void preCancelledTokenMarksAllSourcesCancelledWithoutReading() {
        AiCancellationToken token = new AiCancellationToken();
        token.cancel();
        ContextTestFakes.CountingSource first = ok("a", "alpha");
        ContextTestFakes.CountingSource second = ok("b", "beta");

        AssembledAiContext context = new AiContextAssembler()
                .assemble(sources(first, second), null, token);

        assertTrue(context.isCancelled());
        assertEquals(0, first.reads.get());
        assertEquals(0, second.reads.get());
        for (ContextSegment segment : context.getSegments()) {
            assertEquals(ContextOutcome.CANCELLED, segment.getOutcome());
        }
        assertTrue(context.isEmpty());
    }

    @Test
    public void cancellationBetweenSourcesKeepsEarlierSegments() {
        AiCancellationToken token = new AiCancellationToken();
        // A source that cancels mid-assembly simulates the user pressing stop.
        AssemblableContextSource cancelling = new AssemblableContextSource() {
            @NonNull
            @Override
            public String getId() {
                return "canceller";
            }

            @NonNull
            @Override
            public AiContextKind getKind() {
                return AiContextKind.EDITOR;
            }

            @Nullable
            @Override
            public String getWorkspaceId() {
                return null;
            }

            @NonNull
            @Override
            public String getDescription() {
                return "Cancelling source";
            }

            @NonNull
            @Override
            public ContextReadResult readContent() {
                token.cancel();
                return ContextReadResult.ok("kept");
            }
        };
        ContextTestFakes.CountingSource later = ok("later", "lost");

        AssembledAiContext context = new AiContextAssembler()
                .assemble(sources(cancelling, later), null, token);

        assertTrue(context.isCancelled());
        assertEquals(ContextOutcome.INCLUDED, context.getSegments().get(0).getOutcome());
        assertEquals("kept", context.getSegments().get(0).getContent());
        assertEquals(ContextOutcome.CANCELLED, context.getSegments().get(1).getOutcome());
        assertEquals(0, later.reads.get());
    }

    // ------------------------------------------------------- workspace isolation

    @Test
    public void foreignWorkspaceSourcesAreExcludedAsOutOfScope() {
        List<AssemblableContextSource> input = Arrays.asList(
                ContextTestFakes.workspaceSource("active", "ws-1", "mine"),
                ContextTestFakes.workspaceSource("foreign", "ws-2", "theirs"),
                ok("unscoped", "editor buffer"));

        AssembledAiContext context = new AiContextAssembler()
                .assemble(input, "ws-1", null);

        assertEquals(ContextOutcome.INCLUDED, context.getSegments().get(0).getOutcome());
        assertEquals(ContextOutcome.OUT_OF_SCOPE, context.getSegments().get(1).getOutcome());
        assertNull("foreign content must not be read into the result",
                context.getSegments().get(1).getContent());
        // Unscoped editor content stays allowed.
        assertEquals(ContextOutcome.INCLUDED, context.getSegments().get(2).getOutcome());
    }

    // ------------------------------------------------------- outcome mapping

    @Test
    public void readFailuresMapToStructuredOutcomes() {
        List<AssemblableContextSource> input = Arrays.asList(
                new ContextTestFakes.CountingSource("missing", ContextReadResult.missing()),
                new ContextTestFakes.CountingSource("denied", ContextReadResult.noPermission()),
                new ContextTestFakes.CountingSource("io", ContextReadResult.unreadable()),
                new ContextTestFakes.CountingSource("stale", ContextReadResult.changed()),
                new ContextTestFakes.CountingSource("none", ContextReadResult.unavailable()),
                new ContextTestFakes.CountingSource("secret", ContextReadResult.excluded()));

        AssembledAiContext context = new AiContextAssembler().assemble(input);

        List<ContextOutcome> expected = Arrays.asList(
                ContextOutcome.MISSING, ContextOutcome.NO_PERMISSION,
                ContextOutcome.UNREADABLE, ContextOutcome.CHANGED,
                ContextOutcome.UNAVAILABLE, ContextOutcome.EXCLUDED);
        List<ContextOutcome> actual = new ArrayList<>();
        for (ContextSegment segment : context.getSegments()) {
            actual.add(segment.getOutcome());
            assertEquals(0, segment.getIncludedChars());
        }
        assertEquals(expected, actual);
        assertTrue(context.isEmpty());
    }

    @Test
    public void emptyContentYieldsEmptyOutcomeNotIncluded() {
        AssembledAiContext context = new AiContextAssembler()
                .assemble(sources(ok("blank", "")));

        assertEquals(ContextOutcome.EMPTY, context.getSegments().get(0).getOutcome());
        assertTrue(context.isEmpty());
    }

    // ------------------------------------------------- concurrency + log safety

    @Test
    public void concurrentAssemblyIsStatelessAndIdentical() throws Exception {
        final AiContextAssembler assembler = new AiContextAssembler();
        final List<AssemblableContextSource> input =
                sources(ok("a", "alpha"), ok("b", "beta"));
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(2);
        final AtomicReference<AssembledAiContext> first = new AtomicReference<>();
        final AtomicReference<AssembledAiContext> second = new AtomicReference<>();

        Runnable jobA = assemblyJob(assembler, input, start, done, first);
        Runnable jobB = assemblyJob(assembler, input, start, done, second);
        new Thread(jobA, "ctx-a").start();
        new Thread(jobB, "ctx-b").start();

        start.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertNotNull(first.get());
        assertNotNull(second.get());
        assertEquals(AiContextRenderer.render(first.get()),
                AiContextRenderer.render(second.get()));
    }

    private static Runnable assemblyJob(final AiContextAssembler assembler,
                                        final List<AssemblableContextSource> input,
                                        final CountDownLatch start,
                                        final CountDownLatch done,
                                        final AtomicReference<AssembledAiContext> sink) {
        return () -> {
            try {
                start.await();
                sink.set(assembler.assemble(input));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        };
    }

    @Test
    public void toStringNeverContainsContent() {
        String secret = "hunter2-super-secret-selection";
        AssembledAiContext context = new AiContextAssembler()
                .assemble(sources(ok("s", secret)));

        assertFalse(context.toString().contains(secret));
        assertFalse(context.getSegments().get(0).toString().contains(secret));
    }

    @Test
    public void countByOutcomeSupportsPreviewUI() {
        List<AssemblableContextSource> input = Arrays.asList(
                ok("a", "alpha"),
                new ContextTestFakes.CountingSource("b", ContextReadResult.missing()));

        AssembledAiContext context = new AiContextAssembler().assemble(input);

        assertEquals(Integer.valueOf(1), context.countByOutcome().get(ContextOutcome.INCLUDED));
        assertEquals(Integer.valueOf(1), context.countByOutcome().get(ContextOutcome.MISSING));
    }
}
