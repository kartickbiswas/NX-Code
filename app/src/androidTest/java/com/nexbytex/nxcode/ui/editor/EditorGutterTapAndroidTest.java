package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.text.Layout;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.MainActivity;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.WorkspaceSeed;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Connected coverage for the line-number gutter as a tap target. Real touch injection needs
 * a measured, focused window, so this drives MotionEvents through {@link
 * EditorSurfaceView#dispatchTouchEvent} — the same entry point the input stack uses — and
 * checks the caret the surface ends up with. The pure maths behind those expectations
 * (width, line count, line starts) is covered by {@code EditorGutterTest} on the JVM.
 *
 * <p>Only the gutter branch owns its events outright, so it is the branch this class can
 * observe end to end. A synthetic tap that passes the divider reaches the text field but does
 * not move the caret on its own — a real text tap needs the window focus the input stack
 * provides — so the "not claimed by the gutter" case asserts only that the caret is not
 * forced to a line start. Caret placement from real text taps stays with the Espresso editor
 * suites.
 *
 * <p>Navigation uses {@code performClick()} rather than an injected tap so the class does not
 * fail on a device with window animations enabled. Only untitled tabs are used, so nothing
 * here touches a Storage Access Framework tree, a workspace file or a saved draft.
 */
@RunWith(AndroidJUnit4.class)
public class EditorGutterTapAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    /** Five source lines with a blank line in the middle, so blank rows must be tappable too. */
    private static final String SAMPLE = "const alpha = 1;\nconst beta = 2;\nconst gamma = 3;\n"
            + "\nconst delta = 4;\nconst eps = 5;";

    private boolean hadLineNumbers;
    private boolean hadWordWrap;

    @Before
    public void rememberAndEnableGutterPreferences() {
        AppSettings settings = AppSettings.persisted(context());
        hadLineNumbers = settings.editorLineNumbers();
        hadWordWrap = settings.editorWordWrap();
        settings.editorLineNumbers(true);
        settings.editorWordWrap(false);
    }

    @After
    public void restoreEditorPreferences() {
        AppSettings settings = AppSettings.persisted(context());
        settings.editorLineNumbers(hadLineNumbers);
        settings.editorWordWrap(hadWordWrap);
    }

    @Test
    public void tappingTheGutterPlacesTheCaretAtTheStartOfTheTouchedLine() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                for (int row = 0; row < 6; row++) {
                    int gutter = surface.getGutterWidth();
                    assertTrue("gutter must offer a real tap strip", gutter > 0);
                    boolean consumed = tap(surface, gutter / 2f, rowCenterY(surface, field, row));
                    assertTrue("the gutter must claim the touch", consumed);
                    int caret = field.getSelectionStart();
                    assertEquals("tapping row " + row + " must land on that row's start",
                            lineStart(SAMPLE, row), caret);
                }
            });
        }
    }

    @Test
    public void everyColumnOfTheGutterMapsToTheSameLineIncludingBlankLines() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int gutter = surface.getGutterWidth();
                // Row 3 is the empty line: it still shows a number and still takes a tap.
                int blankRow = 3;
                float y = rowCenterY(surface, field, blankRow);
                int expected = lineStart(SAMPLE, blankRow);
                for (float x : new float[]{1f, gutter / 4f, gutter / 2f, gutter - 1f}) {
                    tap(surface, x, y);
                    assertEquals("x=" + x + " inside the gutter must mean line "
                            + (blankRow + 1), expected, field.getSelectionStart());
                }
            });
        }
    }

    @Test
    public void tapsRightOfTheDividerAreNotClaimedByTheGutter() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int gutter = surface.getGutterWidth();
                tap(surface, gutter + (surface.getWidth() - gutter) / 2f,
                        rowCenterY(surface, field, 2));

                // The gutter's signature is a jump to the start of the touched line, so that
                // offset is the proof the strip claimed a touch outside its own divider.
                // Whether the text field then places the caret under the finger is Espresso's
                // job and belongs to the existing editor suites; this class only proves the
                // gutter does not reach past its divider.
                assertNotEquals("a touch right of the divider must not be numbered by the gutter",
                        lineStart(SAMPLE, 2), field.getSelectionStart());
            });
        }
    }

    @Test
    public void draggingInTheGutterScrollsAndLaterTapsFollowTheVisibleLines() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            // Every line is short enough that a layout row is one logical line, so the gutter's
            // numbering and the tap mapping have to agree on it. The length comes from the
            // measured viewport: the same 40 lines that overflow a phone fit inside a tablet,
            // where a drag has nothing to scroll.
            final String content = threeScreensOfLines(scenario);
            setContent(scenario, content);
            AtomicReference<Integer> caretBefore = new AtomicReference<>();
            AtomicReference<Integer> caretAfter = new AtomicReference<>();
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int gutter = surface.getGutterWidth();
                float y = rowCenterY(surface, field, 2);
                tap(surface, gutter / 2f, y);
                caretBefore.set(field.getSelectionStart());

                int scrolled = scrollGutterBy(surface, gutter / 2f, y, -8 * rowHeight(field));
                assertTrue("a gutter drag must scroll the buffer, scrollY="
                        + surface.getScrollY(), scrolled > 0);

                tap(surface, gutter / 2f, y);
                caretAfter.set(field.getSelectionStart());
                int expected = lineStart(content, rowUnder(surface, field, y));
                assertEquals("after scrolling, the tap must map to the row under the finger",
                        expected, caretAfter.get().intValue());
            });

            assertTrue("after scrolling, the same screen position must mean a later line: "
                            + caretBefore.get() + " -> " + caretAfter.get(),
                    caretAfter.get() > caretBefore.get());
        }
    }

    @Test
    public void gutterGrowsWithMultiDigitNumbersWithoutKeepingDeadSpace() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            // Exactly 120 logical lines, so "120" is the widest number the gutter has to fit.
            StringBuilder many = new StringBuilder();
            for (int i = 1; i < 120; i++) {
                many.append("x;\n");
            }
            many.append("x;");
            AtomicReference<Integer> shortWidth = new AtomicReference<>();
            setContent(scenario, "one;\ntwo;\nthree;");
            scenario.onActivity(activity -> shortWidth.set(surface(activity).getGutterWidth()));
            setContent(scenario, many.toString());
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int gutter = surface.getGutterWidth();
                int leftInset = resources().getDimensionPixelSize(
                        R.dimen.nx_editor_gutter_left_padding);
                int rightInset = resources()
                        .getDimensionPixelSize(R.dimen.nx_editor_gutter_padding);
                int minimum = resources()
                        .getDimensionPixelSize(R.dimen.nx_editor_gutter_min_width);
                float widest = field.getPaint().measureText("120");
                int needed = (int) Math.ceil(widest) + leftInset + rightInset;

                assertTrue("120 lines must get more room than 3 lines: " + shortWidth.get()
                        + " -> " + gutter, gutter > shortWidth.get());
                assertTrue("the gutter must never fall under the tap floor",
                        gutter >= minimum);
                assertEquals("beyond the floor the strip must be exactly the digits plus "
                                + "their insets, got " + gutter + " for a needed " + needed,
                        needed, gutter);
                assertEquals("the code column must start at the gutter's divider",
                        gutter, field.getPaddingLeft());
            });
        }
    }

    @Test
    public void lineNumbersFollowAnEditedBuffer() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            String grown = "inserted first line\n" + SAMPLE;
            setContent(scenario, grown);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                for (int row = 0; row < 6; row++) {
                    tap(surface, surface.getGutterWidth() / 2f, rowCenterY(surface, field, row));
                    assertEquals("after the buffer gained a line, row " + row
                                    + " must number and tap that line",
                            lineStart(grown, row), field.getSelectionStart());
                }
            });
        }
    }

    // ---------------------------------------------------------------- touches

    private static ActivityScenario<MainActivity> launchWithEmptyTab() {
        LaunchPrefs.setSetupCompleted(context(), true);
        WorkspaceSeed.ensureSeeded(context());
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        // Navigation is driven through performClick(), not an injected tap, so this class does
        // not depend on the device's window-animation scale. The behaviour under test — the
        // gutter gesture — is still injected as real MotionEvents below.
        clickView(scenario, R.id.ide_nav_editor);
        awaitViewVisible(scenario, R.id.editor_tab_add);
        clickView(scenario, R.id.editor_tab_add);
        awaitTabCount(scenario, 1);
        return scenario;
    }

    private static void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicBoolean clicked = new AtomicBoolean(false);
        while (SystemClock.elapsedRealtime() < deadline && !clicked.get()) {
            scenario.onActivity(activity -> {
                View view = activity.findViewById(viewId);
                if (view != null && view.isShown()) {
                    view.performClick();
                    clicked.set(true);
                }
            });
            if (!clicked.get()) {
                SystemClock.sleep(100);
            }
        }
        assertTrue("never able to click view " + context().getResources().getResourceEntryName(viewId),
                clicked.get());
    }

    private static void setContent(ActivityScenario<MainActivity> scenario, String text) {
        scenario.onActivity(activity -> surface(activity).setContent(text));
        scenario.onActivity(activity -> {
            EditText field = editField(surface(activity));
            assertNotNull(field);
            // A tap is only meaningful once the surface has been measured and its text laid
            // out; the row maths below reads that Layout.
            awaitLayout(field);
        });
    }

    /**
     * A document three viewports tall, so the surface always has somewhere to scroll. A fixed
     * line count is device-dependent: 40 short lines overflow a phone but fit inside a tablet's
     * taller viewport, where a scroll assertion could never hold. The placeholder text only
     * exists so the real row height and viewport can be measured on this device.
     */
    private static String threeScreensOfLines(ActivityScenario<MainActivity> scenario) {
        setContent(scenario, "line 1;\nline 2;\n");
        int[] viewport = new int[2];
        scenario.onActivity(activity -> {
            EditorSurfaceView surface = surface(activity);
            EditText field = editField(surface);
            viewport[0] = surface.getHeight()
                    - surface.getPaddingTop() - surface.getPaddingBottom();
            viewport[1] = rowHeight(field);
        });
        int rowsPerScreen = Math.max(8, viewport[0] / Math.max(1, viewport[1]));
        StringBuilder file = new StringBuilder();
        for (int i = 1; i <= rowsPerScreen * 3; i++) {
            file.append("line ").append(i).append(";\n");
        }
        return file.toString();
    }

    private static boolean tap(EditorSurfaceView surface, float x, float y) {
        long down = SystemClock.uptimeMillis();
        boolean consumed = surface.dispatchTouchEvent(
                touch(down, down, MotionEvent.ACTION_DOWN, x, y));
        surface.dispatchTouchEvent(touch(down, down + 20, MotionEvent.ACTION_UP, x, y));
        return consumed;
    }

    /** Drags inside the gutter by {@code dy} view pixels and returns the resulting scrollY. */
    private static int scrollGutterBy(EditorSurfaceView surface, float x, float y, float dy) {
        long down = SystemClock.uptimeMillis();
        surface.dispatchTouchEvent(touch(down, down, MotionEvent.ACTION_DOWN, x, y));
        int steps = 6;
        for (int i = 1; i <= steps; i++) {
            surface.dispatchTouchEvent(touch(down, down + i * 15L, MotionEvent.ACTION_MOVE,
                    x, y + dy * i / steps));
        }
        surface.dispatchTouchEvent(touch(down, down + steps * 15L + 10,
                MotionEvent.ACTION_UP, x, y + dy));
        return surface.getScrollY();
    }

    private static MotionEvent touch(long downTime, long eventTime, int action, float x, float y) {
        MotionEvent.PointerProperties[] properties =
                new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()};
        properties[0].id = 0;
        properties[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords[] coords =
                new MotionEvent.PointerCoords[]{new MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        return MotionEvent.obtain(downTime, eventTime, action, 1, properties, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    // ---------------------------------------------------------------- geometry
    // Both helpers locate the text through the laid-out child's real window position, so the
    // test never re-derives the caret maths it is checking.

    /** View-space y inside the surface of the middle of layout row {@code row}. */
    private static float rowCenterY(EditorSurfaceView surface, EditText field, int row) {
        Layout layout = field.getLayout();
        assertNotNull("the text must be laid out before a row can be tapped", layout);
        assertTrue("row " + row + " is past the laid-out rows", row < layout.getLineCount());
        int center = textTopInSurface(surface, field) + layout.getLineTop(row)
                + (layout.getLineBottom(row) - layout.getLineTop(row)) / 2;
        assertTrue("row " + row + " must be on screen to be tapped (y=" + center
                        + ", height=" + surface.getHeight() + ")",
                center >= 0 && center < surface.getHeight());
        return center;
    }

    /** Which layout row is painted at a given surface-space y right now. */
    private static int rowUnder(EditorSurfaceView surface, EditText field, float viewY) {
        return field.getLayout().getLineForVertical(
                Math.max(0, (int) viewY - textTopInSurface(surface, field)));
    }

    /** Where the first line of text sits inside the surface, scroll included. */
    private static int textTopInSurface(EditorSurfaceView surface, EditText field) {
        int[] surfaceLocation = new int[2];
        int[] fieldLocation = new int[2];
        surface.getLocationInWindow(surfaceLocation);
        field.getLocationInWindow(fieldLocation);
        return fieldLocation[1] - surfaceLocation[1] + field.getCompoundPaddingTop();
    }

    private static int rowHeight(EditText field) {
        Layout layout = field.getLayout();
        assertNotNull(layout);
        assertTrue("two rows are needed to measure a line height",
                layout.getLineCount() > 1);
        return Math.max(1, layout.getLineBottom(1) - layout.getLineBottom(0));
    }

    private static void awaitLayout(EditText field) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (field.getLayout() != null && field.getLayout().getLineCount() > 0) {
                return;
            }
            SystemClock.sleep(50);
        }
        assertNotNull("the editor text never got a Layout", field.getLayout());
    }

    // ---------------------------------------------------------------- oracle
    // Deliberately independent of EditorGutter: the test states what the gutter must mean.

    /** Zero-based start offset of logical line {@code index} (0 is the first line). */
    private static int lineStart(String text, int index) {
        int start = 0;
        for (int seen = 0; seen < index; seen++) {
            int newline = text.indexOf('\n', start);
            if (newline < 0) {
                return text.length();
            }
            start = newline + 1;
        }
        return start;
    }

    // ---------------------------------------------------------------- harness

    private static EditorSurfaceView surface(MainActivity activity) {
        View view = activity.findViewById(R.id.editor_surface);
        assertTrue(view instanceof EditorSurfaceView);
        return (EditorSurfaceView) view;
    }

    private static EditText editField(View root) {
        if (root instanceof EditText) {
            return (EditText) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = editField(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void awaitTabCount(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (tabCount(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, tabCount(scenario));
    }

    private static int tabCount(ActivityScenario<MainActivity> scenario) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            View container = activity.findViewById(R.id.editor_tab_container);
            count.set(container instanceof ViewGroup
                    ? ((ViewGroup) container).getChildCount() : -1);
        });
        return count.get();
    }

    private static void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBoolean visible = new AtomicBoolean(false);
            scenario.onActivity(activity -> {
                View view = activity.findViewById(viewId);
                visible.set(view != null && view.getVisibility() == View.VISIBLE);
            });
            if (visible.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
    }

    private static void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destinationOf(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, destinationOf(scenario));
    }

    private static int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicInteger current = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            androidx.fragment.app.Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof androidx.navigation.fragment.NavHostFragment) {
                androidx.navigation.NavController controller =
                        ((androidx.navigation.fragment.NavHostFragment) fragment)
                                .getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }

    private static boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario,
                                             String label) {
        AtomicBoolean clicked = new AtomicBoolean(false);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline && !clicked.get()) {
            scenario.onActivity(activity -> {
                View list = activity.findViewById(R.id.home_list);
                if (!(list instanceof androidx.recyclerview.widget.RecyclerView)) {
                    return;
                }
                androidx.recyclerview.widget.RecyclerView recycler =
                        (androidx.recyclerview.widget.RecyclerView) list;
                for (int i = 0; i < recycler.getChildCount(); i++) {
                    View child = recycler.getChildAt(i);
                    if (child.findViewById(R.id.row_name) != null
                            && containsText(child, label)) {
                        child.performClick();
                        clicked.set(true);
                        return;
                    }
                }
            });
            if (!clicked.get()) {
                SystemClock.sleep(100);
            }
        }
        return clicked.get();
    }

    private static boolean containsText(View root, String label) {
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.toString().contains(label)) {
                return true;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), label)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private static android.content.res.Resources resources() {
        return context().getResources();
    }
}
