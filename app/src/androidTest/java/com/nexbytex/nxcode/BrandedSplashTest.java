package com.nexbytex.nxcode;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class BrandedSplashTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void coldStartShowsBrandedSplashThenDismisses() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertNotNull("Branded splash overlay missing on cold start.",
                    findSplashOverlay(scenario));
            awaitSplashDismissed(scenario);
        }
    }

    @Test
    public void recreationDoesNotShowBrandedSplashAgain() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitSplashDismissed(scenario);
            scenario.recreate();
            assertNull("Branded splash must not reappear on recreation.",
                    findSplashOverlay(scenario));
        }
    }

    private View findSplashOverlay(ActivityScenario<MainActivity> scenario) {
        final View[] overlay = new View[1];
        scenario.onActivity(activity ->
                overlay[0] = activity.findViewById(R.id.splash_overlay));
        return overlay[0];
    }

    private void awaitSplashDismissed(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (findSplashOverlay(scenario) == null) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertNull("Branded splash overlay was not dismissed in time.",
                findSplashOverlay(scenario));
    }
}
