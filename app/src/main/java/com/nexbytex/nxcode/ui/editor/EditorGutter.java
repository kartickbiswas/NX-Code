package com.nexbytex.nxcode.ui.editor;

/**
 * Geometry and line maths for the editor's line-number gutter. Kept free of view
 * classes so the rules behind the gutter width and the tap-to-line mapping can be
 * tested on the JVM; the surface itself only supplies measured text widths, insets
 * and its own layout.
 */
public final class EditorGutter {

    private EditorGutter() {
    }

    /**
     * Width that fits the widest number the gutter has to show, plus its insets, and never
     * falls below the minimum strip that makes the gutter comfortable to tap. Numbers are
     * right-aligned inside this width, so the room for the digits always belongs to them.
     */
    public static int width(float widestNumberPx, int leftInsetPx, int rightInsetPx,
                            int minPx) {
        int needed = (int) Math.ceil(widestNumberPx) + leftInsetPx + rightInsetPx;
        return Math.max(minPx, needed);
    }

    /** Label of the widest number in a buffer with {@code lineCount} logical lines. */
    public static String widestLabel(int lineCount) {
        return String.valueOf(Math.max(1, lineCount));
    }

    /**
     * Logical lines in the buffer. A trailing newline starts one more empty line, which is
     * what the editor shows and what the gutter has to number.
     */
    public static int lineCount(CharSequence text) {
        if (text == null) {
            return 1;
        }
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    /** One-based number of the logical line holding {@code offset}. */
    public static int lineNumberAt(CharSequence text, int offset) {
        if (text == null || text.length() == 0) {
            return 1;
        }
        int end = clampOffset(offset, text.length());
        int number = 1;
        for (int i = 0; i < end; i++) {
            if (text.charAt(i) == '\n') {
                number++;
            }
        }
        return number;
    }

    /**
     * First offset of the logical line holding {@code offset}. With word wrap a tap can land
     * on a continuation row; walking back to the newline keeps the caret at the real start of
     * the source line instead of the middle of it.
     */
    public static int lineStartAt(CharSequence text, int offset) {
        if (text == null || text.length() == 0) {
            return 0;
        }
        int start = clampOffset(offset, text.length());
        while (start > 0 && text.charAt(start - 1) != '\n') {
            start--;
        }
        return start;
    }

    private static int clampOffset(int offset, int length) {
        if (offset < 0) {
            return 0;
        }
        return Math.min(offset, length);
    }
}
