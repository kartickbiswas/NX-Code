package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The rules behind the gutter width and the tap-to-line mapping. Touch injection needs
 * a real window, so the arithmetic that decides which line a gutter tap means is covered
 * here and the gesture itself is covered by EditorGutterTapAndroidTest on a device.
 */
public class EditorGutterTest {

    @Test
    public void widthFitsTheWidestNumberPlusItsInsets() {
        // 4 digits at 8px each, 4dp of left inset and 8dp before the divider.
        assertEquals(44, EditorGutter.width(32f, 4, 8, 0));
    }

    @Test
    public void widthNeverDropsBelowTheTapMinimum() {
        assertEquals(32, EditorGutter.width(8f, 4, 8, 32));
        assertEquals(44, EditorGutter.width(32f, 4, 8, 32));
    }

    @Test
    public void widthFollowsTheLineCount() {
        assertEquals("1", EditorGutter.widestLabel(0));
        assertEquals("9", EditorGutter.widestLabel(9));
        assertEquals("10", EditorGutter.widestLabel(10));
        assertEquals("1234", EditorGutter.widestLabel(1234));
    }

    @Test
    public void lineCountCountsEveryBlankLine() {
        assertEquals(1, EditorGutter.lineCount(""));
        assertEquals(1, EditorGutter.lineCount(null));
        assertEquals(3, EditorGutter.lineCount("a\nb\nc"));
        assertEquals(4, EditorGutter.lineCount("a\nb\nc\n"));
        // A blank line in the middle still gets a number of its own.
        assertEquals(4, EditorGutter.lineCount("a\n\n\nb"));
    }

    @Test
    public void lineNumberIsOneBasedAndConsecutive() {
        CharSequence text = "one\ntwo\n\nfour";
        assertEquals(1, EditorGutter.lineNumberAt(text, 0));
        assertEquals(1, EditorGutter.lineNumberAt(text, 2));
        // The offset of the newline still belongs to the line it ends.
        assertEquals(1, EditorGutter.lineNumberAt(text, 3));
        assertEquals(2, EditorGutter.lineNumberAt(text, 4));
        assertEquals(3, EditorGutter.lineNumberAt(text, 8));
        assertEquals(4, EditorGutter.lineNumberAt(text, 9));
    }

    @Test
    public void lineStartWalksBackToTheRealLineStart() {
        CharSequence text = "class A {\n    int x = 1;\n}\n";
        assertEquals(0, EditorGutter.lineStartAt(text, 0));
        assertEquals(0, EditorGutter.lineStartAt(text, 9));
        assertEquals(10, EditorGutter.lineStartAt(text, 12));
        // "}" starts at 25, so a tap on that row lands at 25 and one just past it walks back.
        assertEquals(25, EditorGutter.lineStartAt(text, 25));
        assertEquals(25, EditorGutter.lineStartAt(text, 26));
        assertEquals(text.length(), EditorGutter.lineStartAt(text, text.length()));
    }

    @Test
    public void lineStartMapsAWrappedContinuationToItsSourceLine() {
        // A long logical line broken by the layout: row 2 begins mid-line, and a tap there
        // must still land at column zero of the same source line.
        CharSequence wrapped = "abcdefgh";
        assertEquals(0, EditorGutter.lineStartAt(wrapped, 5));

        CharSequence afterBreak = "short\nabcdefgh";
        assertEquals(6, EditorGutter.lineStartAt(afterBreak, 11));
    }

    @Test
    public void offsetsOutsideTheBufferClampInsteadOfThrowing() {
        CharSequence text = "abc";
        assertEquals(1, EditorGutter.lineNumberAt(text, -5));
        assertEquals(1, EditorGutter.lineNumberAt(text, 99));
        assertEquals(0, EditorGutter.lineStartAt(text, -5));
        assertEquals(0, EditorGutter.lineStartAt(text, 99));
        assertEquals(0, EditorGutter.lineStartAt("", 3));
        assertEquals(0, EditorGutter.lineStartAt(null, 3));
    }

    @Test
    public void multiDigitFilesGetAWiderGutterThanShortOnes() {
        float nine = EditorGutter.width(8f, 4, 8, 0);
        float tenThousand = EditorGutter.width(48f, 4, 8, 0);
        assertTrue("the gutter must grow with the highest line number",
                tenThousand > nine);
    }
}
