package com.nexbytex.nxcode.ui.common;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppearanceThemeTest {

    @Test
    public void dynamicColorIsUnsupportedBeforeAndroid12() {
        assertFalse(AppearanceTheme.isDynamicColorSupported(30));
    }

    @Test
    public void dynamicColorIsSupportedFromAndroid12() {
        assertTrue(AppearanceTheme.isDynamicColorSupported(31));
        assertTrue(AppearanceTheme.isDynamicColorSupported(37));
    }
}
