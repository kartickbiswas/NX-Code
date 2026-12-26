package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.text.Layout;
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

/**
 * Connected coverage for how much of the editor a tap has to land on before it edits.
 *
 * <p>The text field is the only view that owns the caret and the soft keyboard, so every
 * point the user reads as "the code area" has to fall inside it: the whole width of a line
 * including the empty space after the last character, and the empty space under the last
 * line. These tests assert that from the laid-out geometry rather than from an injected
 * tap, because a synthetic {@link MotionEvent} only moves a caret once the window really
 * has focus, which the instrumented runner does not give it.
 *
 * <p>Navigation uses {@code performClick()} so the class does not depend on the device's
 * window-animation scale, and only untitled tabs are used, so nothing touches a Storage
 * Access Framework tree, a workspace file or a saved draft.
 */
@RunWith(AndroidJUnit4.class)
public class EditorTapAreaAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    /** Short lines on purpose: the widest one leaves most of the viewport empty. */
    private static final String SAMPLE = "const alpha = 1;\nconst beta = 2;\nconst gamma = 3;\n"
            + "\nconst delta = 4;";

    private boolean hadWordWrap;

    @Before
    public void rememberAndDisableWordWrap() {
        AppSettings settings = AppSettings.persisted(context());
        hadWordWrap = settings.editorWordWrap();
        settings.editorWordWrap(false);
    }

    @After
    public void restoreEditorPreferences() {
        AppSettings.persisted(context()).editorWordWrap(hadWordWrap);
    }

    @Test
    public void theTextFieldCoversEveryColumnOfTheVisibleLine() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int viewport = surface.getWidth()
                        - surface.getPaddingLeft() - surface.getPaddingRight();
                assertTrue("the surface must be laid out to judge its tap area, width="
                        + surface.getWidth(), viewport > 0);
                assertTrue("a line must be editable across its whole width, not only where "
                                + "characters are drawn: field=" + field.getWidth()
                                + " viewport=" + viewport,
                        field.getWidth() >= viewport);

                // The same claim in the user's terms: the last visible column of the second
                // row belongs to the field, so a tap there reaches the caret and the IME.
                Layout layout = field.getLayout();
                assertNotNull(layout);
                float rightOfText = layout.getLineRight(1) + field.getPaddingLeft();
                float farEdge = viewport - 1f;
                assertTrue("the sample line must leave room to test: lineRight=" + rightOfText
                                + " farEdge=" + farEdge,
                        rightOfText < farEdge);
                assertTrue("tapping the empty part of a line must be inside the text field",
                        farEdge < field.getWidth());
            });
        }
    }

    @Test
    public void theTextFieldCoversTheEmptyAreaBelowTheLastLine() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, SAMPLE);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                Layout layout = field.getLayout();
                assertNotNull(layout);
                int viewportHeight = surface.getHeight()
                        - surface.getPaddingTop() - surface.getPaddingBottom();
                int textBottom = field.getPaddingTop() + layout.getHeight();
                assertTrue("the buffer must leave empty space below it to test: textBottom="
                                + textBottom + " viewportHeight=" + viewportHeight,
                        textBottom < viewportHeight);
                assertTrue("tapping under the last line must still be inside the text field, "
                                + "field=" + field.getHeight() + " needed=" + viewportHeight,
                        field.getHeight() >= viewportHeight);
            });
        }
    }

    /**
     * The tap-area fix must only ever widen the field. A line longer than the viewport still
     * has to stay on one layout row rather than being re-wrapped by a wider field, so this
     * guards the behaviour the fix is not supposed to touch.
     */
    @Test
    public void aLineWiderThanTheViewportStillStaysOnOneRow() {
        try (ActivityScenario<MainActivity> scenario = launchWithEmptyTab()) {
            setContent(scenario, "short;");
            // Built from the measured viewport and glyph advance so it overflows on any device
            // and at any font size; the point is only that one logical line is wider than the
            // area the user can see.
            AtomicInteger wide = new AtomicInteger(0);
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int viewport = surface.getWidth()
                        - surface.getPaddingLeft() - surface.getPaddingRight();
                float advance = field.getPaint().measureText("x");
                wide.set((int) ((2d * viewport) / Math.max(1f, advance)) + 20);
            });
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < wide.get(); i++) {
                line.append('x');
            }
            setContent(scenario, line.toString());
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = surface(activity);
                EditText field = editField(surface);
                int viewport = surface.getWidth()
                        - surface.getPaddingLeft() - surface.getPaddingRight();
                Layout layout = field.getLayout();
                assertNotNull(layout);
                assertEquals("a long line must not be wrapped into extra rows",
                        1, layout.getLineCount());
                assertTrue("the line must really overflow the viewport: right="
                                + layout.getLineRight(0) + " viewport=" + viewport,
                        layout.getLineRight(0) + field.getPaddingLeft() > viewport);
                assertTrue("an overflowing line must not cost the editor its baseline tap "
                                + "area: field=" + field.getWidth() + " viewport=" + viewport,
                        field.getWidth() >= viewport);
            });
        }
    }

    // ---------------------------------------------------------------- harness

    private static ActivityScenario<MainActivity> launchWithEmptyTab() {
        LaunchPrefs.setSetupCompleted(context(), true);
        WorkspaceSeed.ensureSeeded(context());
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        clickView(scenario, R.id.ide_nav_editor);
        awaitViewVisible(scenario, R.id.editor_tab_add);
        clickView(scenario, R.id.editor_tab_add);
        awaitTabCount(scenario, 1);
        return scenario;
    }

    private static void setContent(ActivityScenario<MainActivity> scenario, String text) {
        scenario.onActivity(activity -> surface(activity).setContent(text));
        scenario.onActivity(activity -> awaitLayout(editField(surface(activity))));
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
        assertTrue("never able to click view "
                + context().getResources().getResourceEntryName(viewId), clicked.get());
    }

    private static void awaitLayout(EditText field) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (field.getLayout() != null && field.getLayout().getLineCount() > 0
                    && field.getWidth() > 0) {
                return;
            }
            SystemClock.sleep(50);
        }
        assertNotNull("the editor text never got a Layout", field.getLayout());
    }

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
}
