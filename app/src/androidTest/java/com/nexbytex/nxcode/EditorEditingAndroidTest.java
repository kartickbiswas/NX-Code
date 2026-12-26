package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.pressKey;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.ViewInteraction;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.hamcrest.Matchers;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Connected coverage for real editing in the editor surface: keystrokes injected through
 * Espresso reach the AppCompatEditText behind {@link EditorSurfaceView}, update the
 * document behind the tab, and drive the dirty marker. Uses untitled tabs only, so it
 * needs no Storage Access Framework tree and cannot touch user files. Storage-backed
 * flows (save, reopen, Save All) are covered by the JVM suite and the manual device
 * checklist.
 */
@RunWith(AndroidJUnit4.class)
public class EditorEditingAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    @Test
    public void typingIntoNewTabEditsTextAndMarksDirty() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            assertFalse("untitled tab must start clean", tabName(scenario, 0).contains("•"));

            editorField().perform(click(), typeTextIntoFocusedView("hello 42;"));

            assertEquals("hello 42;", surfaceText(scenario));
            awaitTabNameContains(scenario, 0, "•");
        }
    }

    @Test
    public void enterKeyStartsANewLine() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            // Keys go in through one focus-preserving chain. Espresso's plain typeText()
            // taps the field on every call, which moves the caret and would mask the
            // Enter/caret behaviour this test exists to pin down.
            editorField().perform(click(), typeTextIntoFocusedView("line one"),
                    pressKey(KeyEvent.KEYCODE_ENTER), typeTextIntoFocusedView("line two"));

            String content = surfaceText(scenario);
            assertEquals("line one\nline two", content);
            assertFalse("text after Enter must not be inserted at the start",
                    content.startsWith("line twoline"));
            assertEquals("gutter counts two lines after an inserted newline",
                    2, content.split("\n", -1).length);
            assertEquals("caret must stay at the end of the new line",
                    content.length(), selectionStart(scenario));
        }
    }

    @Test
    public void enterCaretIsAtTheNewLineBeforeFurtherTyping() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            editorField().perform(click(), typeTextIntoFocusedView("first"), pressKey(KeyEvent.KEYCODE_ENTER));

            assertEquals("first\n", surfaceText(scenario));
            assertEquals("Enter leaves the caret after the newline character",
                    "first\n".length(), selectionStart(scenario));

            editorField().perform(typeTextIntoFocusedView("second"));
            assertEquals("first\nsecond", surfaceText(scenario));
            assertEquals("first\nsecond".length(), selectionStart(scenario));
        }
    }

    @Test
    public void consecutiveEnterKeysKeepEmptyLinesAndDirtyState() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            editorField().perform(click(), typeTextIntoFocusedView("a"),
                    pressKey(KeyEvent.KEYCODE_ENTER),
                    pressKey(KeyEvent.KEYCODE_ENTER),
                    typeTextIntoFocusedView("b"));

            String content = surfaceText(scenario);
            assertEquals("two consecutive Enters must keep the empty line", "a\n\nb", content);
            assertEquals(3, content.split("\n", -1).length);
            assertEquals(content.length(), selectionStart(scenario));
            assertTrue("editing after Enter still marks the tab dirty",
                    tabName(scenario, 0).contains("•"));
        }
    }

    @Test
    public void zoomInOutAndResetChangeOnlyPresentation() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            editorField().perform(click(), typeTextIntoFocusedView("const a = 1;"));

            int baseSp = fontSizeSp(scenario);
            float basePx = textSizePx(scenario);
            int caret = selectionStart(scenario);
            assertEquals(AppSettings.EDITOR_FONT_SIZE_DEFAULT, baseSp);
            assertEquals("const a = 1;".length(), caret);

            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());

            assertEquals(baseSp + 1, fontSizeSp(scenario));
            assertTrue("zoom in must enlarge the rendered text",
                    textSizePx(scenario) > basePx);
            assertEquals("zoom must not touch the buffer", "const a = 1;",
                    surfaceText(scenario));
            assertEquals("zoom must not move the caret", caret, selectionStart(scenario));
            assertTrue("zoom must not clear the dirty marker",
                    tabName(scenario, 0).contains("•"));
            assertEquals("zoom is persisted immediately", baseSp + 1, persistedFontSize());

            openZoomMenu();
            onView(withText(R.string.editor_zoom_out)).perform(click());
            assertEquals(baseSp, fontSizeSp(scenario));
            assertEquals(baseSp, persistedFontSize());
            assertEquals("const a = 1;", surfaceText(scenario));
            assertEquals(caret, selectionStart(scenario));

            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());
            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());
            assertEquals(baseSp + 2, fontSizeSp(scenario));

            openZoomMenu();
            clickResetZoom();
            assertEquals("reset returns to the documented default",
                    AppSettings.EDITOR_FONT_SIZE_DEFAULT, fontSizeSp(scenario));
            assertEquals(AppSettings.EDITOR_FONT_SIZE_DEFAULT, persistedFontSize());
            assertEquals("const a = 1;", surfaceText(scenario));
            assertEquals(caret, selectionStart(scenario));
        }
    }

    @Test
    public void zoomPreferenceSurvivesRestartAndAppliesToNewTabs() {
        setSetupCompleted(true);
        int zoomed = AppSettings.EDITOR_FONT_SIZE_DEFAULT + 2;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());
            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());
            assertEquals(zoomed, fontSizeSp(scenario));
            assertEquals(zoomed, persistedFontSize());
        }

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            // The fragment applies the persisted zoom before any tab is opened.
            assertEquals("restart must restore the persisted zoom", zoomed,
                    fontSizeSp(scenario));

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            assertEquals("a new tab uses the same zoom", zoomed, fontSizeSp(scenario));
            editorField().perform(click(), typeTextIntoFocusedView("x"));
            assertEquals("x", surfaceText(scenario));
            assertEquals(zoomed, fontSizeSp(scenario));
        }
    }

    @Test
    public void zoomInAtMaximumKeepsTheCeiling() {
        setSetupCompleted(true);
        setEditorFontSize(AppSettings.EDITOR_FONT_SIZE_MAX);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            assertEquals(AppSettings.EDITOR_FONT_SIZE_MAX, fontSizeSp(scenario));

            openZoomMenu();
            onView(withText(R.string.editor_zoom_in)).perform(click());

            assertEquals("zoom in at the ceiling must not grow past the maximum",
                    AppSettings.EDITOR_FONT_SIZE_MAX, fontSizeSp(scenario));
            assertEquals(AppSettings.EDITOR_FONT_SIZE_MAX, persistedFontSize());
        }
    }

    @Test
    public void zoomOutStillWorksAtTheCeiling() {
        setSetupCompleted(true);
        setEditorFontSize(AppSettings.EDITOR_FONT_SIZE_MAX);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            openZoomMenu();
            onView(withText(R.string.editor_zoom_out)).perform(click());

            assertEquals("zoom out still works at the ceiling",
                    AppSettings.EDITOR_FONT_SIZE_MAX - 1, fontSizeSp(scenario));
            assertEquals(AppSettings.EDITOR_FONT_SIZE_MAX - 1, persistedFontSize());
        }
    }

    @Test
    public void zoomOutAtMinimumKeepsTheFloor() {
        setSetupCompleted(true);
        setEditorFontSize(AppSettings.EDITOR_FONT_SIZE_MIN);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            assertEquals(AppSettings.EDITOR_FONT_SIZE_MIN, fontSizeSp(scenario));

            openZoomMenu();
            onView(withText(R.string.editor_zoom_out)).perform(click());

            assertEquals("zoom out at the floor must not shrink past the minimum",
                    AppSettings.EDITOR_FONT_SIZE_MIN, fontSizeSp(scenario));
            assertEquals(AppSettings.EDITOR_FONT_SIZE_MIN, persistedFontSize());
        }
    }

    @Test
    public void pinchToZoomResizesTextAndPersistsWithoutChangingBuffer() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            editorField().perform(click(), typeTextIntoFocusedView("pinch me"));

            int baseSp = fontSizeSp(scenario);
            int caret = selectionStart(scenario);

            scenario.onActivity(activity -> {
                View surface = activity.findViewById(R.id.editor_surface);
                pinch(surface, 300f, 480f);
            });

            assertTrue("spreading two fingers must enlarge the text",
                    fontSizeSp(scenario) > baseSp);
            assertEquals("pinch must not touch the buffer", "pinch me", surfaceText(scenario));
            assertEquals("pinch must not move the caret", caret, selectionStart(scenario));
            assertEquals("the pinch result must be persisted",
                    fontSizeSp(scenario), persistedFontSize());
        }
    }

    @Test
    public void switchingTabsPreservesEachTypedText() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            onView(withId(R.id.editor_tab_add)).perform(click());
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 2);

            editorField().perform(click(), typeTextIntoFocusedView("first tab text"));

            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                ((ViewGroup) container).getChildAt(0).performClick();
            });
            editorField().perform(click(), typeTextIntoFocusedView("second tab text"));

            assertEquals("second tab text", surfaceText(scenario));

            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                ((ViewGroup) container).getChildAt(1).performClick();
            });
            assertEquals("first tab text", surfaceText(scenario));
        }
    }

    private ViewInteraction editorField() {
        return onView(Matchers.allOf(
                isAssignableFrom(EditText.class),
                isDescendantOfA(withId(R.id.editor_surface))));
    }

    /**
     * Opens the zoom menu with the IME dismissed. The anchor lives in the editor's bottom
     * status bar, so while the keyboard is up a tap can land on the IME window instead of
     * the button. The menu item views carry the platform title id, not the menu item id,
     * so presence is checked by text.
     */
    private void openZoomMenu() {
        closeSoftKeyboard();
        onView(withId(R.id.editor_zoom)).perform(click());
        onView(withText(R.string.editor_zoom_in)).check(matches(isDisplayed()));
    }

    /** The reset label is dynamic ("Reset zoom (13 sp)"), so match its rendered text. */
    private void clickResetZoom() {
        onView(withText(context().getString(R.string.editor_zoom_reset_to,
                AppSettings.EDITOR_FONT_SIZE_DEFAULT))).perform(click());
    }

    private int fontSizeSp(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> value = new AtomicReference<>(-1);
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                value.set(((EditorSurfaceView) surface).getFontSizeSp());
            }
        });
        return value.get();
    }

    private float textSizePx(ActivityScenario<MainActivity> scenario) {
        EditText field = editTextField(scenario);
        return field == null ? -1f : field.getTextSize();
    }

    private int selectionStart(ActivityScenario<MainActivity> scenario) {
        EditText field = editTextField(scenario);
        return field == null ? -1 : field.getSelectionStart();
    }

    private EditText editTextField(ActivityScenario<MainActivity> scenario) {
        AtomicReference<EditText> value = new AtomicReference<>(null);
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            value.set(findEditText(surface));
        });
        return value.get();
    }

    private static EditText findEditText(View root) {
        if (root instanceof EditText) {
            return (EditText) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findEditText(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private int persistedFontSize() {
        return AppSettings.persisted(context()).editorFontSize();
    }

    private void setEditorFontSize(int sp) {
        AppSettings.persisted(context()).editorFontSize(sp);
    }

    /**
     * Drives a two-finger spread through the surface's real dispatch path: the first
     * finger reaches the EditText, the second is claimed by the zoom detector, and the
     * child gesture is cancelled so it cannot place a caret or selection mid-pinch.
     */
    private static void pinch(View surface, float startSpan, float endSpan) {
        long downTime = SystemClock.uptimeMillis();
        float cx = surface.getWidth() / 2f;
        float cy = surface.getHeight() / 2f;
        float start = startSpan / 2f;
        float end = endSpan / 2f;
        float mid = (start + end) / 2f;

        surface.dispatchTouchEvent(touch(downTime, downTime,
                MotionEvent.ACTION_DOWN, new float[]{cx - start}, new float[]{cy}));
        surface.dispatchTouchEvent(touch(downTime, downTime + 20,
                MotionEvent.ACTION_POINTER_DOWN
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new float[]{cx - start, cx + start}, new float[]{cy, cy}));
        surface.dispatchTouchEvent(touch(downTime, downTime + 40,
                MotionEvent.ACTION_MOVE,
                new float[]{cx - mid, cx + mid}, new float[]{cy, cy}));
        surface.dispatchTouchEvent(touch(downTime, downTime + 60,
                MotionEvent.ACTION_MOVE,
                new float[]{cx - end, cx + end}, new float[]{cy, cy}));
        surface.dispatchTouchEvent(touch(downTime, downTime + 80,
                MotionEvent.ACTION_POINTER_UP
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new float[]{cx - end, cx + end}, new float[]{cy, cy}));
        surface.dispatchTouchEvent(touch(downTime, downTime + 100,
                MotionEvent.ACTION_UP, new float[]{cx - end}, new float[]{cy}));
    }

    private static MotionEvent touch(long downTime, long eventTime, int action,
                                     float[] xs, float[] ys) {
        int count = xs.length;
        MotionEvent.PointerProperties[] properties =
                new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        return MotionEvent.obtain(downTime, eventTime, action, count, properties, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private void openEditorPanel(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.ide_nav_editor)).perform(click());
        awaitViewVisible(scenario, R.id.editor_tab_add);
    }

    private String surfaceText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                String text = ((EditorSurfaceView) surface).getContent();
                value.set(text == null ? "" : text);
            }
        });
        return value.get();
    }

    private void enterIdeWorkspace(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
    }

    private boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario, String label) {
        java.util.concurrent.atomic.AtomicBoolean clicked =
                new java.util.concurrent.atomic.AtomicBoolean(false);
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

    private int tabCount(ActivityScenario<MainActivity> scenario) {
        java.util.concurrent.atomic.AtomicInteger count =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        scenario.onActivity(activity -> {
            View container = activity.findViewById(R.id.editor_tab_container);
            count.set(container instanceof ViewGroup
                    ? ((ViewGroup) container).getChildCount() : -1);
        });
        return count.get();
    }

    private void awaitTabCount(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (tabCount(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, tabCount(scenario));
    }

    private String tabName(ActivityScenario<MainActivity> scenario, int index) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            View container = activity.findViewById(R.id.editor_tab_container);
            if (container instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) container;
                if (index < group.getChildCount()) {
                    TextView name = group.getChildAt(index).findViewById(R.id.tab_name);
                    if (name != null && name.getText() != null) {
                        value.set(name.getText().toString());
                    }
                }
            }
        });
        return value.get();
    }

    private void awaitTabNameContains(ActivityScenario<MainActivity> scenario,
                                      int index, String needle) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (tabName(scenario, index).contains(needle)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("tab " + index + " should contain \"" + needle + "\" but was \""
                + tabName(scenario, index) + "\"", tabName(scenario, index).contains(needle));
    }

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBooleanRef visible = new AtomicBooleanRef();
            scenario.onActivity(activity -> {
                View view = activity.findViewById(viewId);
                visible.set(view != null && view.getVisibility() == View.VISIBLE);
            });
            if (visible.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
        AtomicBooleanRef visible = new AtomicBooleanRef();
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            visible.set(view != null && view.getVisibility() == View.VISIBLE);
        });
        assertTrue("view not visible: " + viewId, visible.get());
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destinationOf(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, destinationOf(scenario));
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        java.util.concurrent.atomic.AtomicInteger current =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                androidx.navigation.NavController controller =
                        ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        // Every test starts from the documented zoom so persisted state from an earlier
        // test cannot change the expected font size.
        setEditorFontSize(AppSettings.EDITOR_FONT_SIZE_DEFAULT);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    /** Tiny mutable boolean for onActivity plumbing. */
    private static final class AtomicBooleanRef {
        private boolean value;

        void set(boolean next) {
            value = next;
        }

        boolean get() {
            return value;
        }
    }
}
