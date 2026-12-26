package com.nexbytex.nxcode.ui.editor;

import java.util.Arrays;

/**
 * Pure geometry for the editor's displayed tab width.
 *
 * <p>Android's text layout advances a tab to the next {@code TabStopSpan} on its line, or a
 * fixed 20px increment when the line has none. Expressing the tab-size preference therefore
 * means placing one stop per tab at the pixel column that tab should land on: a tab at
 * column {@code c} advances to {@code (c / tabSize + 1) * tabSize}, exactly like the indent
 * width the user picked. The text itself is never rewritten — only paragraph spans change.
 *
 * <p>Kept free of Android types so the column arithmetic is pinned by JVM tests.
 */
public final class EditorTabStops {

    public static final int DEFAULT_TAB_SIZE = 4;
    public static final int MIN_TAB_SIZE = 1;
    public static final int MAX_TAB_SIZE = 16;

    /**
     * Upper bound on the stops one document may carry. Every stop costs an object plus a
     * line reflow when it changes, so a pathological file stops receiving new stops rather
     * than making the editor unusable; the tabs beyond the bound keep the platform default.
     */
    public static final int MAX_SPANS = 4096;

    private static final int[] NO_COLUMNS = new int[0];

    private EditorTabStops() {
        // Static geometry only.
    }

    /** Clamps an unknown preference value back to the documented default. */
    public static int sanitizedTabSize(int tabSize) {
        return tabSize < MIN_TAB_SIZE || tabSize > MAX_TAB_SIZE ? DEFAULT_TAB_SIZE : tabSize;
    }

    /**
     * Returns the 0-based column each tab in {@code [start, end)} moves the caret to.
     *
     * <p>The target of a tab depends on everything before it on its line, so columns are
     * counted from the line start even when the range begins mid-line. The range itself
     * must not cross a newline.
     */
    public static int[] targetColumns(CharSequence text, int start, int end, int tabSize) {
        if (text == null) {
            return NO_COLUMNS;
        }
        int size = sanitizedTabSize(tabSize);
        int from = Math.max(0, start);
        int to = Math.min(text.length(), end);
        if (from >= to) {
            return NO_COLUMNS;
        }
        int lineStart = from;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') {
            lineStart--;
        }
        int[] columns = new int[8];
        int count = 0;
        int column = 0;
        for (int i = lineStart; i < to; i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                column = (column / size + 1) * size;
                if (i >= from) {
                    if (count == columns.length) {
                        columns = Arrays.copyOf(columns, count * 2);
                    }
                    columns[count++] = column;
                }
            } else if (c == '\n') {
                column = 0;
            } else {
                column++;
            }
        }
        return count == columns.length ? columns : Arrays.copyOf(columns, count);
    }

    /**
     * Converts a column to the pixel offset a tab stop needs. {@code spaceWidthPx} is the
     * advance of one character cell; the editor draws monospace text, so columns and pixels
     * stay proportional. A stop must be positive to be reachable by the layout.
     */
    public static int pixelOffset(int column, float spaceWidthPx) {
        if (column <= 0 || spaceWidthPx <= 0f || Float.isNaN(spaceWidthPx)) {
            return 1;
        }
        double px = Math.rint((double) column * spaceWidthPx);
        if (px < 1d) {
            return 1;
        }
        return px > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) px;
    }
}
