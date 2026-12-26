package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiMessage;
import com.nexbytex.nxcode.ai.AiRole;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic rendering and the additive message-pipeline bridge.
 */
public class AiContextRendererTest {

    private static AssembledAiContext assemble(AssemblableContextSource... sources) {
        return new AiContextAssembler()
                .assemble(new ArrayList<>(Arrays.asList(sources)));
    }

    @Test
    public void renderIncludesLabelsAndContentInSourceOrder() {
        AssembledAiContext context = assemble(
                new ContextTestFakes.CountingSource("a", ContextReadResult.ok("line one"),
                        null, "Open file A.java"),
                new ContextTestFakes.CountingSource("b", ContextReadResult.ok("line two"),
                        null, "Workspace file B.md"));

        String rendered = AiContextRenderer.render(context);

        int header = rendered.indexOf("Shared context");
        int labelA = rendered.indexOf("[Open file A.java]");
        int contentA = rendered.indexOf("line one");
        int labelB = rendered.indexOf("[Workspace file B.md]");
        int contentB = rendered.indexOf("line two");
        assertTrue("header first", header >= 0 && header < labelA);
        assertTrue("label before content", labelA < contentA);
        assertTrue("source order preserved", contentA < labelB && labelB < contentB);
    }

    @Test
    public void renderReportsTruncationInline() {
        AiContextLimits limits = AiContextLimits.builder()
                .maxSegmentChars(5).maxTotalChars(50).build();
        AssembledAiContext context = new AiContextAssembler(limits)
                .assemble(Collections.singletonList(
                        new ContextTestFakes.CountingSource(
                                "big", ContextReadResult.ok("abcdefghij"))));

        String rendered = AiContextRenderer.render(context);

        assertTrue(rendered.contains("abcde"));
        assertTrue("truncation is reported, not silent",
                rendered.contains("omitted 5 trailing characters"));
    }

    @Test
    public void renderNotesOmittedAndExcludedButSilencesPlainFailures() {
        AssembledAiContext context = assemble(
                new ContextTestFakes.CountingSource("kept", ContextReadResult.ok("here")),
                new ContextTestFakes.CountingSource("denied", ContextReadResult.noPermission()),
                new ContextTestFakes.CountingSource("env", ContextReadResult.excluded()));

        String rendered = AiContextRenderer.render(context);

        assertTrue(rendered.contains("here"));
        assertFalse("no noise line for permission failures", rendered.contains("permission"));
        assertTrue("exclusion is reported",
                rendered.contains("excluded: sensitive file"));
    }

    @Test
    public void renderIsEmptyWithoutContent() {
        assertEquals("", AiContextRenderer.render(null));
        assertEquals("", AiContextRenderer.render(
                assemble(new ContextTestFakes.CountingSource(
                        "x", ContextReadResult.unavailable()))));
    }

    @Test
    public void prependPassesThroughUntouchedWhenNoContent() {
        List<AiMessage> messages = new ArrayList<>();
        messages.add(AiMessage.user("hi"));

        assertSame("null context keeps the same list",
                messages, AiContextRenderer.prependToMessages(null, messages));
        assertSame("empty context keeps the same list",
                messages,
                AiContextRenderer.prependToMessages(
                        assemble(new ContextTestFakes.CountingSource(
                                "x", ContextReadResult.unavailable())),
                        messages));
    }

    @Test
    public void prependAddsOneLeadingSystemMessage() {
        List<AiMessage> original = new ArrayList<>(Arrays.asList(
                AiMessage.system("You are terse."),
                AiMessage.user("hi")));
        AssembledAiContext context = assemble(
                new ContextTestFakes.CountingSource("f", ContextReadResult.ok("file body")));

        List<AiMessage> combined =
                AiContextRenderer.prependToMessages(context, original);

        assertEquals(3, combined.size());
        assertEquals(AiRole.SYSTEM, combined.get(0).getRole());
        assertTrue(combined.get(0).getContent().contains("file body"));
        assertEquals("You are terse.", combined.get(1).getContent());
        assertEquals("hi", combined.get(2).getContent());
        assertEquals("input list untouched", 2, original.size());
    }

    @Test
    public void renderingIsDeterministicAcrossCalls() {
        AssembledAiContext context = assemble(
                new ContextTestFakes.CountingSource("a", ContextReadResult.ok("x")),
                new ContextTestFakes.CountingSource("b", ContextReadResult.ok("y")));

        assertEquals(AiContextRenderer.render(context),
                AiContextRenderer.render(context));
    }
}
