package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.pressKey;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.text.Editable;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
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
import com.nexbytex.nxcode.editor.EditorLanguage;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.hamcrest.Matchers;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Connected coverage for Undo/Redo through the real editor surface: the tab-strip
 * actions, text restoration, caret and selection restoration, dirty markers, syntax
 * refreshing and per-tab isolation. Uses untitled tabs only, so no Storage Access
 * Framework tree is required and no user file can be touched.
 */
@RunWith(AndroidJUnit4.class)
public class EditorUndoRedoAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    @Test
    public void undoAndRedoButtonsTrackTheEditHistory() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);

            assertFalse("undo starts disabled on a fresh tab",
                    viewEnabled(scenario, R.id.editor_undo));
            assertFalse("redo starts disabled on a fresh tab",
                    viewEnabled(scenario, R.id.editor_redo));

            editorField().perform(click(), typeTextIntoFocusedView("hello"));

            assertEquals("hello", surfaceText(scenario));
            assertTrue("typing enables undo", viewEnabled(scenario, R.id.editor_undo));
            assertFalse(viewEnabled(scenario, R.id.editor_redo));
            assertTrue(tabName(scenario, 0).contains("•"));

            int undoSteps = undoAll(scenario);

            assertTrue("continuous typing must not produce one undo step per character",
                    undoSteps < "hello".length());
            assertEquals("", surfaceText(scenario));
            assertFalse("undoing the only step disables undo",
                    viewEnabled(scenario, R.id.editor_undo));
            assertTrue("the undone step becomes redoable",
                    viewEnabled(scenario, R.id.editor_redo));
            assertFalse("undoing back to the empty baseline clears the dirty marker",
                    tabName(scenario, 0).contains("•"));

            redoAll(scenario);

            assertEquals("hello", surfaceText(scenario));
            assertTrue(viewEnabled(scenario, R.id.editor_undo));
            assertFalse(viewEnabled(scenario, R.id.editor_redo));
            assertTrue("redo reapplies the edit and its dirty state",
                    tabName(scenario, 0).contains("•"));
        }
    }

    @Test
    public void undoRestoresCaretAndSelectionAndRedoRestoresTheEditSelection() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("abcdef"));

            scenario.onActivity(activity -> {
                View view = activity.findViewById(R.id.editor_surface);
                if (view instanceof EditorSurfaceView) {
                    EditorSurfaceView surface = (EditorSurfaceView) view;
                    surface.selectRange(2, 4);
                    surface.replaceRange(2, 4, "X");
                    surface.setCaret(3);
                }
            });

            assertEquals("abXef", surfaceText(scenario));
            assertEquals(3, selectionStart(scenario));
            assertEquals(3, selectionEnd(scenario));

            undo(scenario);

            assertEquals("abcdef", surfaceText(scenario));
            assertEquals("undo restores the replaced selection", 2, selectionStart(scenario));
            assertEquals(4, selectionEnd(scenario));

            redo(scenario);

            assertEquals("abXef", surfaceText(scenario));
            assertEquals("redo restores the caret left by the edit",
                    3, selectionStart(scenario));
            assertEquals(3, selectionEnd(scenario));
        }
    }

    @Test
    public void newlineEndsTheTypingRunAndIsUndoneOnItsOwn() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("a"),
                    pressKey(KeyEvent.KEYCODE_ENTER), typeTextIntoFocusedView("b"));

            assertEquals("a\nb", surfaceText(scenario));

            undo(scenario);
            assertEquals("the character after Enter is its own step", "a\n",
                    surfaceText(scenario));

            undo(scenario);
            assertEquals("Enter is its own step and removes only the newline", "a",
                    surfaceText(scenario));

            undo(scenario);
            assertEquals("", surfaceText(scenario));
            assertFalse(viewEnabled(scenario, R.id.editor_undo));

            redoAll(scenario);
            assertEquals("a\nb", surfaceText(scenario));
        }
    }

    @Test
    public void eachTabUndoesOnlyItsOwnEdits() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("first"));
            addTab(scenario, 2);
            editorField().perform(click(), typeTextIntoFocusedView("second"));
            assertEquals("second", surfaceText(scenario));

            undoAll(scenario);

            assertEquals("", surfaceText(scenario));
            assertFalse(tabName(scenario, 1).contains("•"));
            assertTrue("the first tab's history is untouched",
                    tabName(scenario, 0).contains("•"));

            selectTab(scenario, 0);
            assertEquals("first", surfaceText(scenario));
            assertTrue("switching tabs exposes that tab's own undo step",
                    viewEnabled(scenario, R.id.editor_undo));

            undoAll(scenario);
            assertEquals("", surfaceText(scenario));
            assertFalse(tabName(scenario, 0).contains("•"));

            selectTab(scenario, 1);
            assertEquals("", surfaceText(scenario));
            assertFalse("undoing the second tab consumed its only step",
                    viewEnabled(scenario, R.id.editor_undo));
            assertTrue("the second tab kept its own redo step",
                    viewEnabled(scenario, R.id.editor_redo));

            redoAll(scenario);
            assertEquals("second", surfaceText(scenario));
            assertTrue(tabName(scenario, 1).contains("•"));
        }
    }

    @Test
    public void undoAndRedoRefreshSyntaxHighlighting() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("const a = 1;"));
            setLanguage(scenario, EditorLanguage.JAVASCRIPT);
            awaitSyntaxSpans(scenario);

            undoAll(scenario);
            assertEquals("", surfaceText(scenario));
            assertEquals("removing the text removes its colour spans",
                    0, syntaxSpanCount(scenario));

            redoAll(scenario);
            assertEquals("const a = 1;", surfaceText(scenario));
            awaitSyntaxSpans(scenario);
        }
    }

    // ------------------------------------------------------------- editor setup

    private ViewInteraction editorField() {
        return onView(Matchers.allOf(
                isAssignableFrom(EditText.class),
                isDescendantOfA(withId(R.id.editor_surface))));
    }

    private void addTab(ActivityScenario<MainActivity> scenario) {
        addTab(scenario, 1);
    }

    private void addTab(ActivityScenario<MainActivity> scenario, int expectedCount) {
        closeSoftKeyboard();
        onView(withId(R.id.editor_tab_add)).perform(click());
        awaitTabCount(scenario, expectedCount);
    }

    private void undo(ActivityScenario<MainActivity> scenario) {
        closeSoftKeyboard();
        onView(withId(R.id.editor_undo)).perform(click());
    }

    private void redo(ActivityScenario<MainActivity> scenario) {
        closeSoftKeyboard();
        onView(withId(R.id.editor_redo)).perform(click());
    }

    /**
     * Clicks Undo until it disables, returning how many steps that took. IME commits can
     * arrive as several chunks depending on timing, so tests must not assume one click
     * clears everything a single typeText call inserted.
     */
    private int undoAll(ActivityScenario<MainActivity> scenario) {
        int steps = 0;
        while (steps < 50 && viewEnabled(scenario, R.id.editor_undo)) {
            undo(scenario);
            steps++;
        }
        return steps;
    }

    private int redoAll(ActivityScenario<MainActivity> scenario) {
        int steps = 0;
        while (steps < 50 && viewEnabled(scenario, R.id.editor_redo)) {
            redo(scenario);
            steps++;
        }
        return steps;
    }

    private void selectTab(ActivityScenario<MainActivity> scenario, int index) {
        closeSoftKeyboard();
        scenario.onActivity(activity -> {
            View container = activity.findViewById(R.id.editor_tab_container);
            if (container instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) container;
                if (index < group.getChildCount()) {
                    group.getChildAt(index).performClick();
                }
            }
        });
    }

    // -------------------------------------------------------------- assertions

    private String surfaceText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                value.set(((EditorSurfaceView) surface).getContent());
            }
        });
        return value.get();
    }

    private int selectionStart(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                value.set(((EditorSurfaceView) surface).getSelectionStart());
            }
        });
        return value.get();
    }

    private int selectionEnd(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                value.set(((EditorSurfaceView) surface).getSelectionEnd());
            }
        });
        return value.get();
    }

    private boolean viewEnabled(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean enabled = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            enabled.set(view != null && view.isEnabled());
        });
        return enabled.get();
    }

    private int syntaxSpanCount(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(0);
        scenario.onActivity(activity -> {
            EditText field = findEditText(activity.findViewById(R.id.editor_surface));
            if (field == null) {
                return;
            }
            Editable text = field.getText();
            value.set(text == null ? 0
                    : text.getSpans(0, text.length(), ForegroundColorSpan.class).length);
        });
        return value.get();
    }

    private void awaitSyntaxSpans(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (syntaxSpanCount(scenario) > 0) {
                return;
            }
            SystemClock.sleep(50);
        }
        assertTrue("syntax highlighting never produced coloured spans",
                syntaxSpanCount(scenario) > 0);
    }

    private void setLanguage(ActivityScenario<MainActivity> scenario, EditorLanguage language) {
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                ((EditorSurfaceView) surface).setLanguage(language);
            }
        });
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

    private int tabCount(ActivityScenario<MainActivity> scenario) {
        AtomicInteger count = new AtomicInteger(-1);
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

    // -------------------------------------------------------------- navigation

    private void enterIdeWorkspace(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
    }

    private void openEditorPanel(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.ide_nav_editor)).perform(click());
        awaitViewVisible(scenario, R.id.editor_tab_add);
    }

    private boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario, String label) {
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

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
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
        AtomicBoolean visible = new AtomicBoolean(false);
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
        AtomicInteger current = new AtomicInteger(-1);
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
        AppSettings.persisted(context()).editorFontSize(AppSettings.EDITOR_FONT_SIZE_DEFAULT);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }
}
