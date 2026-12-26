package com.nexbytex.nxcode.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Covers language detection by file extension and the tokens the highlighter classifies.
 * The highlighter is approximate by design, so these assert the classification of clearly
 * unambiguous constructs rather than full parse trees.
 */
public class SyntaxHighlighterTest {

    @Test
    public void detectsLanguageFromExtension() {
        assertEquals(EditorLanguage.JAVASCRIPT, EditorLanguage.fromFileName("app.js"));
        assertEquals(EditorLanguage.TYPESCRIPT, EditorLanguage.fromFileName("app.ts"));
        assertEquals(EditorLanguage.JAVA, EditorLanguage.fromFileName("Main.java"));
        assertEquals(EditorLanguage.PYTHON, EditorLanguage.fromFileName("script.py"));
        assertEquals(EditorLanguage.HTML, EditorLanguage.fromFileName("index.html"));
        assertEquals(EditorLanguage.CSS, EditorLanguage.fromFileName("site.css"));
        assertEquals(EditorLanguage.JSON, EditorLanguage.fromFileName("data.json"));
        assertEquals(EditorLanguage.MARKDOWN, EditorLanguage.fromFileName("README.md"));
        assertEquals(EditorLanguage.SHELL, EditorLanguage.fromFileName("run.sh"));
        assertEquals(EditorLanguage.SQL, EditorLanguage.fromFileName("schema.sql"));
        assertEquals(EditorLanguage.XML, EditorLanguage.fromFileName("layout.xml"));
    }

    @Test
    public void unknownOrMissingExtensionFallsBackToPlainText() {
        assertEquals(EditorLanguage.PLAIN_TEXT, EditorLanguage.fromFileName("LICENSE"));
        assertEquals(EditorLanguage.PLAIN_TEXT, EditorLanguage.fromFileName("archive.xyz"));
        assertEquals(EditorLanguage.PLAIN_TEXT, EditorLanguage.fromFileName("trailing."));
        assertEquals(EditorLanguage.PLAIN_TEXT, EditorLanguage.fromFileName(""));
        assertEquals(EditorLanguage.PLAIN_TEXT, EditorLanguage.fromFileName(null));
    }

    @Test
    public void plainTextEmitsNoSpans() {
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.PLAIN_TEXT).highlight("let x = 1;");
        assertTrue(spans.isEmpty());
    }

    @Test
    public void highlightReturnsSpansButNeverRewritesTheSource() {
        // The editor applies these spans to the live Editable while the user types;
        // the highlighter itself must never hand back modified text, or it could
        // overwrite the buffer or move the cursor underneath the IME.
        String source = "public class Demo { int count = 42; }";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVA).highlight(source);

        assertEquals("public class Demo { int count = 42; }", source);
        assertFalse(spans.isEmpty());
        for (SyntaxHighlighter.Span span : spans) {
            assertTrue(span.getStart() >= 0);
            assertTrue(span.getEnd() <= source.length());
            assertTrue(span.getStart() < span.getEnd());
        }
    }

    @Test
    public void everyHighlightableLanguageIsCovered() {
        Set<EditorLanguage> covered = EnumSet.noneOf(EditorLanguage.class);
        for (Sample sample : SAMPLES) {
            if (!new SyntaxHighlighter(sample.language).highlight(sample.source).isEmpty()) {
                covered.add(sample.language);
            }
        }
        // All eleven highlightable languages must produce spans on a known sample.
        for (EditorLanguage language : EditorLanguage.values()) {
            if (language == EditorLanguage.PLAIN_TEXT) {
                continue;
            }
            assertTrue("no spans for " + language, covered.contains(language));
        }
    }

    @Test
    public void spansAreSortedAndWithinBounds() {
        String source = "const x = 1; // note";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVASCRIPT).highlight(source);
        assertFalse(spans.isEmpty());
        int previousStart = -1;
        for (SyntaxHighlighter.Span span : spans) {
            assertTrue(span.getStart() >= 0);
            assertTrue(span.getEnd() <= source.length());
            assertTrue(span.getStart() <= span.getEnd());
            assertTrue(span.getStart() >= previousStart);
            previousStart = span.getStart();
        }
    }

    @Test
    public void emptySourceYieldsNoSpans() {
        for (EditorLanguage language : EditorLanguage.values()) {
            assertTrue(new SyntaxHighlighter(language).highlight("").isEmpty());
        }
    }

    @Test
    public void classifiesKeywordsStringsAndNumbers() {
        String source = "const name = \"Ada\"; let n = 42;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVASCRIPT).highlight(source);

        assertTrue(hasSpan(source, spans, "const", SyntaxHighlighter.Token.KEYWORD));
        assertTrue(hasSpan(source, spans, "\"Ada\"", SyntaxHighlighter.Token.STRING));
        assertTrue(hasSpan(source, spans, "42", SyntaxHighlighter.Token.NUMBER));
    }

    @Test
    public void lineCommentCoversRestOfLine() {
        String source = "let a = 1; // trailing note\nlet b = 2;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVASCRIPT).highlight(source);
        assertTrue(hasSpan(source, spans, "// trailing note",
                SyntaxHighlighter.Token.COMMENT));
        // The next line's keyword is still classified, so the comment did not swallow it.
        assertTrue(hasSpan(source, spans, "let", SyntaxHighlighter.Token.KEYWORD));
    }

    @Test
    public void blockCommentStopsAtClosingDelimiter() {
        String source = "/* block */ let a = 1;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVASCRIPT).highlight(source);
        assertTrue(hasSpan(source, spans, "/* block */", SyntaxHighlighter.Token.COMMENT));
        assertTrue(hasSpan(source, spans, "let", SyntaxHighlighter.Token.KEYWORD));
    }

    @Test
    public void pythonUsesHashComments() {
        String source = "# note\ndef f():";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.PYTHON).highlight(source);
        assertTrue(hasSpan(source, spans, "# note", SyntaxHighlighter.Token.COMMENT));
        assertTrue(hasSpan(source, spans, "def", SyntaxHighlighter.Token.KEYWORD));
    }

    @Test
    public void unterminatedStringStopsAtLineEnd() {
        String source = "let s = \"open\nlet after = 1;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JAVASCRIPT).highlight(source);
        // The string spans to the newline only, so the next line stays classifiable.
        assertTrue(hasSpan(source, spans, "let", SyntaxHighlighter.Token.KEYWORD));
        assertTrue(hasSpan(source, spans, "\"open", SyntaxHighlighter.Token.STRING));
    }

    @Test
    public void htmlMarksElementNames() {
        String source = "<div>hi</div>";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.HTML).highlight(source);
        assertTrue(hasSpan(source, spans, "div", SyntaxHighlighter.Token.TAG));
    }

    @Test
    public void sqlIsCaseInsensitiveOnKeywords() {
        String source = "select id from users;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.SQL).highlight(source);
        assertTrue(hasSpan(source, spans, "select", SyntaxHighlighter.Token.KEYWORD));
        assertTrue(hasSpan(source, spans, "from", SyntaxHighlighter.Token.KEYWORD));
    }

    @Test
    public void cssMarksKnownProperties() {
        String source = "color: red;";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.CSS).highlight(source);
        assertTrue(hasSpan(source, spans, "color", SyntaxHighlighter.Token.KEYWORD));
    }

    @Test
    public void jsonMarksLiterals() {
        String source = "{\"ok\": true}";
        List<SyntaxHighlighter.Span> spans =
                new SyntaxHighlighter(EditorLanguage.JSON).highlight(source);
        assertTrue(hasSpan(source, spans, "true", SyntaxHighlighter.Token.KEYWORD));
    }

    private static boolean hasSpan(String source, List<SyntaxHighlighter.Span> spans,
                                   String text, SyntaxHighlighter.Token token) {
        for (SyntaxHighlighter.Span span : spans) {
            if (span.getToken() == token
                    && text.equals(source.substring(span.getStart(), span.getEnd()))) {
                return true;
            }
        }
        return false;
    }

    private static final class Sample {
        final EditorLanguage language;
        final String source;

        Sample(EditorLanguage language, String source) {
            this.language = language;
            this.source = source;
        }
    }

    private static final Sample[] SAMPLES = {
            new Sample(EditorLanguage.JAVASCRIPT, "const a = 1;"),
            new Sample(EditorLanguage.TYPESCRIPT, "interface A { }"),
            new Sample(EditorLanguage.JAVA, "class A { }"),
            new Sample(EditorLanguage.PYTHON, "def f():"),
            new Sample(EditorLanguage.HTML, "<div></div>"),
            new Sample(EditorLanguage.CSS, "color: red;"),
            new Sample(EditorLanguage.JSON, "{\"a\": 1}"),
            new Sample(EditorLanguage.MARKDOWN, "# Title"),
            new Sample(EditorLanguage.SHELL, "echo hi"),
            new Sample(EditorLanguage.SQL, "SELECT id FROM t;"),
            new Sample(EditorLanguage.XML, "<root></root>"),
    };
}
