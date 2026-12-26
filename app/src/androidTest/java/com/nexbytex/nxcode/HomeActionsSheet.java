package com.nexbytex.nxcode;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Home's project actions sit behind the add button, so a test that wants the create form or the
 * folder import has to raise the sheet first. The sheet is driven with {@code performClick()} and
 * polled on {@link #onScreen} rather than with Espresso: the animation scales on the test devices
 * make {@code onView(...).perform(click())} fail outright, and the poll also proves the sheet is
 * genuinely on screen instead of merely present in the view tree.
 */
final class HomeActionsSheet {

    private static final long TIMEOUT_MS = 5000L;

    private HomeActionsSheet() {
    }

    static void open(ActivityScenario<MainActivity> scenario) {
        click(scenario, R.id.home_add_action);
        awaitOnScreen(scenario, R.id.home_new_project);
    }

    static void pick(ActivityScenario<MainActivity> scenario, int rowId) {
        open(scenario);
        awaitOnScreen(scenario, rowId);
        click(scenario, rowId);
    }

    static View view(ActivityScenario<MainActivity> scenario, int id) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(id)));
        return value.get();
    }

    /**
     * Whether the view has actually reached the screen.
     *
     * {@code isShown()} is not enough here: a collapsed BottomSheetBehavior sheet stays VISIBLE
     * and is only translated below its parent, so it reads as shown while nothing of it can be
     * seen or tapped. This compares the drawn, ancestor-clipped bounds instead, and asks for most
     * of the view rather than a single entering pixel.
     */
    static boolean onScreen(ActivityScenario<MainActivity> scenario, int id) {
        AtomicReference<Boolean> value = new AtomicReference<>(Boolean.FALSE);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(id);
            value.set(view != null && view.isShown() && mostlyOnScreen(view));
        });
        return value.get();
    }

    static void click(ActivityScenario<MainActivity> scenario, int id) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(id);
            assertNotNull("no view for id " + id, view);
            view.performClick();
        });
    }

    static void awaitOnScreen(ActivityScenario<MainActivity> scenario, int id) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onScreen(scenario, id)) {
                return;
            }
            SystemClock.sleep(50);
        }
        assertTrue("never reached the screen: " + id, onScreen(scenario, id));
    }

    static void awaitOffScreen(ActivityScenario<MainActivity> scenario, int id) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!onScreen(scenario, id)) {
                return;
            }
            SystemClock.sleep(50);
        }
        assertTrue("never left the screen: " + id, !onScreen(scenario, id));
    }

    private static boolean mostlyOnScreen(View view) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        Rect drawn = new Rect();
        if (!view.getGlobalVisibleRect(drawn)) {
            return false;
        }
        return (long) drawn.width() * drawn.height() * 2
                >= (long) view.getWidth() * view.getHeight();
    }
}
