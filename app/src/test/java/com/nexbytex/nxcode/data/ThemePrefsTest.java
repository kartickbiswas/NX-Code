package com.nexbytex.nxcode.data;

import static org.junit.Assert.assertEquals;

import androidx.appcompat.app.AppCompatDelegate;

import org.junit.Test;

public class ThemePrefsTest {

    @Test
    public void lightModeMapsToNightNo() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO,
                ThemePrefs.toNightMode(ThemePrefs.MODE_LIGHT));
    }

    @Test
    public void darkModeMapsToNightYes() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES,
                ThemePrefs.toNightMode(ThemePrefs.MODE_DARK));
    }

    @Test
    public void systemModeFollowsSystem() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                ThemePrefs.toNightMode(ThemePrefs.MODE_SYSTEM));
    }

    @Test
    public void unknownModeFallsBackToFollowSystem() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                ThemePrefs.toNightMode("not-a-mode"));
    }
}
