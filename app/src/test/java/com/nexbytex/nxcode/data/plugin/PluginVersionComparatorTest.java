package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Version ordering for downgrade detection: numeric segments, prereleases, invalid input. */
public class PluginVersionComparatorTest {

    private final PluginVersionComparator comparator = new PluginVersionComparator();

    @Test
    public void comparesNumericSegmentsNotLexicographically() {
        assertTrue(comparator.compare("1.0.1", "1.0.0") > 0);
        assertTrue(comparator.compare("1.1.0", "1.0.9") > 0);
        assertTrue(comparator.compare("2.0.0", "1.99.99") > 0);
        assertTrue(comparator.compare("10.0.0", "9.9.9") > 0);
        assertEquals(0, comparator.compare("1.2.3", "1.2.3"));
    }

    @Test
    public void releaseOutranksItsPrerelease() {
        assertTrue(comparator.compare("1.0.0", "1.0.0-beta") > 0);
        assertTrue(comparator.compare("1.0.0-alpha", "1.0.0") < 0);
        assertTrue(comparator.compare("1.0.0-beta.2", "1.0.0-beta.1") > 0);
        assertTrue(comparator.compare("1.0.0-beta.10", "1.0.0-beta.2") > 0);
        assertTrue(comparator.compare("1.0.0-alpha", "1.0.0-beta") < 0);
        assertTrue(comparator.compare("1.0.0-beta", "1.0.0-beta.1") < 0);
    }

    @Test
    public void invalidVersionsCompareEqualSoTheyNeverBlockRepair() {
        assertEquals(0, comparator.compare("1.0", "1.0.0"));
        assertEquals(0, comparator.compare("not-a-version", "2.0.0"));
        assertEquals(0, comparator.compare("1.0.0", ""));
        assertFalse(comparator.isDowngrade("not-a-version", "2.0.0"));
    }

    @Test
    public void isDowngradeIsStrict() {
        assertTrue(comparator.isDowngrade("0.9.9", "1.0.0"));
        assertFalse(comparator.isDowngrade("1.0.0", "1.0.0"));
        assertFalse(comparator.isDowngrade("1.0.1", "1.0.0"));
        assertFalse(comparator.isDowngrade("1.0.0", "1.0.0-rc1"));
    }
}
