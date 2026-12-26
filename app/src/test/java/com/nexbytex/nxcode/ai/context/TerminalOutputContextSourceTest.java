package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

import java.util.Collections;

/**
 * Terminal context is a read-only snapshot: existing output only, honest when
 * there is none, bounded to the most recent lines with an explicit omission
 * marker, and never leaking transcript text through labels.
 */
public class TerminalOutputContextSourceTest {

    private static final String MARKER = "[earlier terminal output omitted]\n";

    @Test
    public void capturesExistingTranscriptExactly() {
        TerminalOutputContextSource source = new TerminalOutputContextSource(
                "ws-1", "bash", "$ ls\napp  build");

        ContextReadResult result = source.readContent();

        assertTrue(result.isOk());
        assertEquals("$ ls\napp  build", result.getContent());
        assertEquals("ws-1", source.getWorkspaceId());
        assertEquals(AiContextKind.WORKSPACE, source.getKind());
        assertEquals("terminal.output:bash", source.getId());
        assertEquals("Terminal output (bash)", source.getDescription());
    }

    @Test
    public void noSessionIsUnavailableNotEmpty() {
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", null, null);

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
        assertEquals("terminal.output", source.getId());
        assertEquals("Terminal output", source.getDescription());
    }

    @Test
    public void emptyTranscriptStaysOkForTheAssemblerToMarkEmpty() {
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", "bash", "");

        ContextReadResult result = source.readContent();

        assertTrue(result.isOk());
        assertEquals("", result.getContent());

        AssembledAiContext context = new AiContextAssembler()
                .assemble(Collections.singletonList(source));
        assertEquals(ContextOutcome.EMPTY,
                context.getSegments().get(0).getOutcome());
        assertFalse("nothing to send", context.hasContent());
    }

    @Test
    public void longTranscriptKeepsTheTailWithAnOmissionMarker() {
        String transcript = "START\n" + repeat('x', 7000) + "\nLATEST OUTPUT\n";
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", "bash", transcript);

        String content = source.readContent().getContent();

        assertTrue(content.startsWith(MARKER));
        assertTrue("the most recent line survives", content.endsWith("\nLATEST OUTPUT\n"));
        assertFalse("old output is not silently kept", content.contains("START"));
        assertTrue(content.length() <= MARKER.length()
                + TerminalOutputContextSource.MAX_TRANSCRIPT_CHARS);
    }

    @Test
    public void tailBoundaryDropsThePartialFirstLine() {
        // The retained window starts mid-line; the cut line is dropped so the
        // shared text begins at a complete line.
        String transcript = repeat('A', 150) + "\n" + repeat('B', 5949);
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", "bash", transcript);

        String content = source.readContent().getContent();

        assertEquals(MARKER + repeat('B', 5949), content);
    }

    @Test
    public void descriptionAndIdCarryTheTitleButNeverTheOutput() {
        String output = "SECRET_TOKEN_IN_TERMINAL_OUTPUT";
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", "npm run build", output);

        assertFalse(source.getDescription().contains(output));
        assertFalse(source.getId().contains(output));
        assertFalse(source.toString().contains(output));
    }

    @Test
    public void longSessionTitlesAreTrimmedInTheLabel() {
        String title = repeat('T', 100);
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", title, "output");

        assertEquals("Terminal output (" + repeat('T', 60) + ")",
                source.getDescription());
        assertTrue(source.getId().endsWith(repeat('T', 60)));
    }

    @Test
    public void multilineTitlesAreCollapsed() {
        TerminalOutputContextSource source =
                new TerminalOutputContextSource("ws-1", "bash\none\rtwo", "out");

        assertEquals("Terminal output (bash one two)", source.getDescription());
    }

    private static String repeat(char value, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(value);
        }
        return out.toString();
    }
}
