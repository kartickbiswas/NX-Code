package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pins the opt-in behaviour rules the editor applies to new keystrokes. Each rule must
 * only ever grow the typed text, only fire at a collapsed caret, and stay silent when the
 * preference is off — the editor's default behaviour is to insert exactly what the
 * keyboard sends.
 */
public class EditorBehaviorEngineTest {

    private static EditorBehaviorEngine.Config everything(int tabSize, boolean indentWithTabs) {
        return new EditorBehaviorEngine.Config(tabSize, indentWithTabs, true, true, true);
    }

    private static String expand(String text, int start, int end, String typed,
                                 EditorBehaviorEngine.Config config) {
        return EditorBehaviorEngine.expandInsertion(text, start, end, typed, config);
    }

    @Test
    public void defaultsMatchTheEditorsExistingBehaviour() {
        EditorBehaviorEngine.Config config = EditorBehaviorEngine.Config.none();

        assertEquals("    ", EditorBehaviorEngine.indentUnit(config));
        assertEquals("(", expand("x", 1, 1, "(", config));
        assertEquals("\"", expand("", 0, 0, "\"", config));
        assertEquals("\n", expand("if (x) {", 8, 8, "\n", config));
    }

    @Test
    public void indentUnitUsesTheConfiguredWidthInSpaces() {
        assertEquals("  ", EditorBehaviorEngine.indentUnit(everything(2, false)));
        assertEquals("    ", EditorBehaviorEngine.indentUnit(everything(4, false)));
        assertEquals("        ", EditorBehaviorEngine.indentUnit(everything(8, false)));
    }

    @Test
    public void indentUnitUsesOneTabWhenIndentingWithTabs() {
        assertEquals("\t", EditorBehaviorEngine.indentUnit(everything(4, true)));
    }

    // ------------------------------------------------------------ auto close

    @Test
    public void autoCloseAddsTheMatchingBracket() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("()", expand("", 0, 0, "(", config));
        assertEquals("()", expand("x(", 2, 2, "(", config));
        assertEquals("[]", expand("", 0, 0, "[", config));
        assertEquals("{}", expand("", 0, 0, "{", config));
    }

    @Test
    public void autoCloseAddsTheMatchingQuote() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("\"\"", expand("", 0, 0, "\"", config));
        assertEquals("''", expand("", 0, 0, "'", config));
        assertEquals("``", expand("", 0, 0, "`", config));
    }

    @Test
    public void autoCloseStaysQuietWhenTheCloserIsAlreadyThere() {
        EditorBehaviorEngine.Config config = everything(4, false);

        // A closer on its own is not an opener, so it is never doubled.
        assertEquals(")", expand(")", 0, 0, ")", config));
        // Typing the opener right before an existing closer must not double it up.
        assertEquals("(", expand("()", 1, 1, "(", config));
        assertEquals("\"", expand("\"\"", 1, 1, "\"", config));
    }

    @Test
    public void autoCloseIsSilentWhenReplacingASelection() {
        EditorBehaviorEngine.Config config = everything(4, false);

        // A selection replacement is an explicit edit and must stay exactly as asked.
        assertEquals("x", expand("()", 0, 2, "x", config));
        assertEquals("[", expand("()", 0, 2, "[", config));
    }

    @Test
    public void autoCloseIsSilentForPasteAndForPlainCharacters() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("hello(", expand("", 0, 0, "hello(", config));
        assertEquals("a", expand("", 0, 0, "a", config));
        assertEquals("1", expand("", 0, 0, "1", config));
    }

    @Test
    public void autoCloseHonoursEachSwitchSeparately() {
        EditorBehaviorEngine.Config bracketsOnly =
                new EditorBehaviorEngine.Config(4, false, false, true, false);
        EditorBehaviorEngine.Config quotesOnly =
                new EditorBehaviorEngine.Config(4, false, false, false, true);

        assertEquals("()", expand("", 0, 0, "(", bracketsOnly));
        assertEquals("\"", expand("", 0, 0, "\"", bracketsOnly));
        assertEquals("\"\"", expand("", 0, 0, "\"", quotesOnly));
        assertEquals("(", expand("", 0, 0, "(", quotesOnly));
    }

    // ------------------------------------------------------------- auto indent

    @Test
    public void autoIndentCarriesTheCurrentLinesLeadingWhitespace() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("\n    ", expand("    x", 4, 4, "\n", config));
        assertEquals("\n\t\t", expand("\t\tx", 2, 2, "\n", config));
        assertEquals("\n", expand("x", 1, 1, "\n", config));
    }

    @Test
    public void autoIndentAddsOneLevelAfterAnOpeningBracket() {
        assertEquals("\n    ", expand("if (x) {", 8, 8, "\n", everything(4, false)));
        assertEquals("\n\t    ", expand("\tif (x) {", 9, 9, "\n", everything(4, false)));
        assertEquals("\n        ", expand("{", 1, 1, "\n", everything(8, false)));
    }

    @Test
    public void autoIndentUsesATabForTheExtraLevelWhenIndentingWithTabs() {
        EditorBehaviorEngine.Config config = everything(4, true);

        assertEquals("\n\t", expand("{", 1, 1, "\n", config));
    }

    @Test
    public void autoIndentOnlyGrowsTheInsertedText() {
        EditorBehaviorEngine.Config config = everything(4, false);

        // Nothing before the caret may be rewritten: the result is the newline plus the
        // indentation, never the line above with a closing brace re-indented.
        String result = expand("    if (x) {", 12, 12, "\n", config);
        assertEquals("\n        ", result);
        assertTrue(result.startsWith("\n"));
    }

    @Test
    public void autoIndentIsSilentWhenReplacingASelection() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("\n", expand("    {x}", 0, 7, "\n", config));
    }

    @Test
    public void autoIndentIgnoresNonNewlineInsertions() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("x", expand("    ", 4, 4, "x", config));
    }

    @Test
    public void autoIndentLeavesMultiLinePastesAlone() {
        EditorBehaviorEngine.Config config = everything(4, false);

        assertEquals("a\nb", expand("    ", 4, 4, "a\nb", config));
    }
}
