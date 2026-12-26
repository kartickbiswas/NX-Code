package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Pins the column arithmetic that lets the tab-size preference change how existing tab
 * characters are displayed without rewriting them.
 */
public class EditorTabStopsTest {

    @Test
    public void sanitizedTabSizeKeepsSupportedWidthsAndRejectsUnknownOnes() {
        assertEquals(2, EditorTabStops.sanitizedTabSize(2));
        assertEquals(4, EditorTabStops.sanitizedTabSize(4));
        assertEquals(8, EditorTabStops.sanitizedTabSize(8));

        assertEquals(EditorTabStops.DEFAULT_TAB_SIZE, EditorTabStops.sanitizedTabSize(0));
        assertEquals(EditorTabStops.DEFAULT_TAB_SIZE, EditorTabStops.sanitizedTabSize(-4));
        assertEquals(EditorTabStops.DEFAULT_TAB_SIZE,
                EditorTabStops.sanitizedTabSize(EditorTabStops.MAX_TAB_SIZE + 1));
    }

    @Test
    public void aSingleTabAdvancesToTheNextMultipleOfTheWidth() {
        assertArrayEquals(new int[]{2}, EditorTabStops.targetColumns("\tX", 0, 2, 2));
        assertArrayEquals(new int[]{4}, EditorTabStops.targetColumns("\tX", 0, 2, 4));
        assertArrayEquals(new int[]{8}, EditorTabStops.targetColumns("\tX", 0, 2, 8));
    }

    @Test
    public void aTabMidLineRoundsUpFromTheColumnsBeforeIt() {
        assertArrayEquals(new int[]{4}, EditorTabStops.targetColumns("ab\tc", 0, 4, 4));
        assertArrayEquals(new int[]{8}, EditorTabStops.targetColumns("abcd\t", 0, 5, 4));
        assertArrayEquals(new int[]{8}, EditorTabStops.targetColumns("abcde\t", 0, 6, 4));
        assertArrayEquals(new int[]{6}, EditorTabStops.targetColumns("abcde\t", 0, 6, 2));
    }

    @Test
    public void consecutiveTabsAdvanceOneLevelEach() {
        assertArrayEquals(new int[]{4, 8, 12}, EditorTabStops.targetColumns("\t\t\tX", 0, 4, 4));
        assertArrayEquals(new int[]{2, 4}, EditorTabStops.targetColumns("\t\t", 0, 2, 2));
    }

    @Test
    public void onlyTabsInsideTheRangeAreReportedButColumnsCountFromTheLineStart() {
        // Line start is offset 0; the range starts at the 'b' after the first tab.
        assertArrayEquals(new int[]{8}, EditorTabStops.targetColumns("a\tb\tc", 2, 5, 4));
        assertArrayEquals(new int[]{}, EditorTabStops.targetColumns("abc", 0, 3, 4));
    }

    @Test
    public void linesWithoutTabsProduceNoStops() {
        assertArrayEquals(new int[]{}, EditorTabStops.targetColumns("plain text", 0, 10, 4));
        assertArrayEquals(new int[]{}, EditorTabStops.targetColumns("", 0, 0, 4));
    }

    @Test
    public void pixelOffsetsScaleTheColumnByTheCellWidth() {
        assertEquals(40, EditorTabStops.pixelOffset(4, 10f));
        assertEquals(38, EditorTabStops.pixelOffset(4, 9.6f));
        assertEquals(20, EditorTabStops.pixelOffset(2, 10f));
    }

    @Test
    public void unusableOffsetsStillProduceAPositiveStop() {
        assertEquals(1, EditorTabStops.pixelOffset(0, 10f));
        assertEquals(1, EditorTabStops.pixelOffset(-3, 10f));
        assertEquals(1, EditorTabStops.pixelOffset(4, 0f));
        assertEquals(1, EditorTabStops.pixelOffset(4, Float.NaN));
    }
}
