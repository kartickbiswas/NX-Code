package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** API-version compatibility for the v1 plugin API. */
public class PluginCompatibilityCheckerTest {

    private final PluginCompatibilityChecker checker = new PluginCompatibilityChecker();

    @Test
    public void currentVersionIsCompatible() {
        assertEquals(PluginCompatibilityChecker.Compatibility.COMPATIBLE,
                checker.check(PluginApiVersion.CURRENT));
        assertTrue(checker.ensureCompatible(PluginApiVersion.CURRENT).isSuccess());
    }

    @Test
    public void minSupportedVersionIsCompatible() {
        assertEquals(PluginCompatibilityChecker.Compatibility.COMPATIBLE,
                checker.check(PluginApiVersion.MIN_SUPPORTED));
        assertTrue(checker.ensureCompatible(PluginApiVersion.MIN_SUPPORTED).isSuccess());
    }

    @Test
    public void futureVersionIsTooNew() {
        int future = PluginApiVersion.CURRENT + 1;
        assertEquals(PluginCompatibilityChecker.Compatibility.TOO_NEW, checker.check(future));
        assertEquals(PluginError.INCOMPATIBLE_API, checker.ensureCompatible(future).getError());
    }

    @Test
    public void nonPositiveVersionIsInvalid() {
        assertEquals(PluginCompatibilityChecker.Compatibility.INVALID, checker.check(0));
        assertEquals(PluginCompatibilityChecker.Compatibility.INVALID, checker.check(-1));
        assertEquals(PluginError.INCOMPATIBLE_API, checker.ensureCompatible(0).getError());
    }

    @Test
    public void versionsBelowSupportedRangeAreRejected() {
        assertNotEquals(PluginCompatibilityChecker.Compatibility.COMPATIBLE,
                checker.check(PluginApiVersion.MIN_SUPPORTED - 1));
    }

    @Test
    public void incompatibilityDetailMentionsVersions() {
        String detail = checker.ensureCompatible(99).getDetail();
        assertTrue(detail.contains("99"));
        assertTrue(detail.contains(String.valueOf(PluginApiVersion.CURRENT)));
    }
}
