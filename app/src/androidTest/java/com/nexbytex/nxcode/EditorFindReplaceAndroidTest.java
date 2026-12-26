package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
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
import android.text.Editable;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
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
 * Connected coverage for the editor's find/replace bar: querying, match highlighting,
 * next/previous navigation with wrap, case sensitivity, single and bulk replacement,
 * and how those edits interact with the dirty marker and the unsaved-tab flow.
 * Untitled tabs only, so no Storage Access Framework tree is required and no user
 * file can be touched.
 */
@RunWith(AndroidJUnit4.class)
public class EditorFindReplaceAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    @Test
    public void findNextAndPreviousWalkMatchesHighlightAndWrap() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("one two one three one"));

            openFindBar(scenario);
            typeQuery("one");

            assertEquals("1/3", findCountText(scenario));
            assertEquals("all matches are highlighted", 3, findSpanCount(scenario));
            assertEquals("typing a query must not change the buffer",
                    "one two one three one", surfaceText(scenario));

            clickNext();
            assertEquals(0, selectionStart(scenario));
            assertEquals(3, selectionEnd(scenario));
            assertEquals("1/3", findCountText(scenario));

            clickNext();
            assertEquals(8, selectionStart(scenario));
            assertEquals(11, selectionEnd(scenario));

            clickNext();
            assertEquals(18, selectionStart(scenario));
            assertEquals(21, selectionEnd(scenario));
            assertEquals("3/3", findCountText(scenario));

            clickNext();
            assertEquals("next wraps to the first match", 0, selectionStart(scenario));
            assertEquals(3, selectionEnd(scenario));
            assertEquals("1/3", findCountText(scenario));

            clickPrevious();
            assertEquals("previous from the first wraps to the last", 18,
                    selectionStart(scenario));
            assertEquals(21, selectionEnd(scenario));
            assertEquals("3/3", findCountText(scenario));

            clickPrevious();
            assertEquals(8, selectionStart(scenario));
            assertEquals(11, selectionEnd(scenario));

            assertEquals("navigation never rewrites the buffer",
                    "one two one three one", surfaceText(scenario));
            assertTrue("the typed tab is still dirty", tabName(scenario, 0).contains("•"));
        }
    }

    @Test
    public void caseToggleChangesMatchesWithoutTouchingTheBuffer() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("Alpha alpha ALPHA"));

            openFindBar(scenario);
            typeQuery("alpha");
            assertEquals("case-insensitive by default", "1/3", findCountText(scenario));

            onView(withId(R.id.editor_find_case)).perform(click());
            assertEquals("case-sensitive finds only the exact casing", "1/1",
                    findCountText(scenario));

            clickNext();
            assertEquals(6, selectionStart(scenario));
            assertEquals(11, selectionEnd(scenario));

            onView(withId(R.id.editor_find_case)).perform(click());
            assertEquals("the same selection is match 2 of 3 again", "2/3",
                    findCountText(scenario));
            assertEquals("Alpha alpha ALPHA", surfaceText(scenario));
        }
    }

    @Test
    public void replaceReplacesOnlyTheCurrentMatchAndKeepsFindOpen() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("cat dog cat"));

            openFindBar(scenario);
            typeQuery("cat");
            typeReplacement("fox");
            assertEquals("1/2", findCountText(scenario));

            onView(withId(R.id.editor_replace)).perform(click());

            assertEquals("fox dog cat", surfaceText(scenario));
            assertEquals("1/1", findCountText(scenario));
            assertEquals("the query survives a replacement", "cat", findQueryText(scenario));
            assertTrue("find stays open for repeated replacements", findBarVisible(scenario));
            assertTrue("a replacement marks the tab dirty", tabName(scenario, 0).contains("•"));

            onView(withId(R.id.editor_replace)).perform(click());

            assertEquals("fox dog fox", surfaceText(scenario));
            assertEquals("No matches", findCountText(scenario));
            assertEquals("no highlight survives after the last match",
                    0, findSpanCount(scenario));
        }
    }

    @Test
    public void replaceAllChangesEveryMatchInOnePass() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("cat dog cat cat"));

            openFindBar(scenario);
            typeQuery("cat");
            typeReplacement("puppy");
            assertEquals("1/3", findCountText(scenario));

            onView(withId(R.id.editor_replace_all)).perform(click());

            assertEquals("puppy dog puppy puppy", surfaceText(scenario));
            assertEquals("No matches", findCountText(scenario));
            assertEquals(0, findSpanCount(scenario));
            assertTrue(tabName(scenario, 0).contains("•"));

            closeFindBar(scenario);
            assertEquals("closing find must not alter replaced text",
                    "puppy dog puppy puppy", surfaceText(scenario));
        }
    }

    @Test
    public void replacingTheCurrentMatchCanBeUndoneAndRedone() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("cat dog cat"));

            openFindBar(scenario);
            typeQuery("cat");
            typeReplacement("fox");
            onView(withId(R.id.editor_replace)).perform(click());
            assertEquals("fox dog cat", surfaceText(scenario));

            closeSoftKeyboard();
            onView(withId(R.id.editor_undo)).perform(click());

            assertEquals("undo restores the replaced text", "cat dog cat",
                    surfaceText(scenario));
            assertEquals("undo restores the match highlighting", "1/2",
                    findCountText(scenario));
            assertEquals("the query itself is untouched", "cat", findQueryText(scenario));
            assertTrue(findBarVisible(scenario));

            onView(withId(R.id.editor_redo)).perform(click());

            assertEquals("redo reapplies the replacement", "fox dog cat",
                    surfaceText(scenario));
            assertEquals("1/1", findCountText(scenario));
        }
    }

    @Test
    public void replaceAllIsASingleUndoStep() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("cat dog cat cat"));

            openFindBar(scenario);
            typeQuery("cat");
            typeReplacement("puppy");
            onView(withId(R.id.editor_replace_all)).perform(click());
            assertEquals("puppy dog puppy puppy", surfaceText(scenario));

            closeSoftKeyboard();
            onView(withId(R.id.editor_undo)).perform(click());

            assertEquals("one undo must revert every replacement", "cat dog cat cat",
                    surfaceText(scenario));
            assertEquals("1/3", findCountText(scenario));

            onView(withId(R.id.editor_redo)).perform(click());

            assertEquals("puppy dog puppy puppy", surfaceText(scenario));
            assertEquals("No matches", findCountText(scenario));
        }
    }

    @Test
    public void emptyQueryAndMissingMatchesAreSafeAndDoNotDirtyTheTab() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);

            openFindBar(scenario);
            assertEquals("a blank query reports nothing", "", findCountText(scenario));
            assertFalse("next is disabled without a query", viewEnabled(scenario,
                    R.id.editor_find_next));
            assertFalse("previous is disabled without a query", viewEnabled(scenario,
                    R.id.editor_find_previous));
            assertFalse("replace is disabled without a query", viewEnabled(scenario,
                    R.id.editor_replace));
            assertFalse("replace all is disabled without a query", viewEnabled(scenario,
                    R.id.editor_replace_all));

            typeQuery("zzz");
            assertEquals("No matches", findCountText(scenario));
            assertFalse(viewEnabled(scenario, R.id.editor_find_next));
            assertFalse("a query with no matches must not dirty the tab",
                    tabName(scenario, 0).contains("•"));
            assertEquals("", surfaceText(scenario));
        }
    }

    @Test
    public void selectionSeedsTheQueryAndSurvivesClosingFind() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("hello world hello"));
            selectRange(scenario, 6, 11);

            openFindBar(scenario);

            assertEquals("a one-line selection prefills the query", "world",
                    findQueryText(scenario));
            assertEquals("1/1", findCountText(scenario));

            closeFindBar(scenario);
            assertEquals("hello world hello", surfaceText(scenario));
            assertEquals("closing find keeps the selection", 6, selectionStart(scenario));
            assertEquals(11, selectionEnd(scenario));
        }
    }

    @Test
    public void openingAndClosingFindKeepsACollapsedCaret() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("abcdef"));
            setCaret(scenario, 2);

            openFindBar(scenario);
            typeQuery("cd");
            assertEquals("typing a query must not move the editor caret", 2,
                    selectionStart(scenario));

            closeFindBar(scenario);
            assertEquals(2, selectionStart(scenario));
            assertEquals("abcdef", surfaceText(scenario));
        }
    }

    @Test
    public void findHighlightsCoexistWithSyntaxColoring() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(),
                    typeTextIntoFocusedView("const a = 1; const b = 2;"));
            setLanguage(scenario, EditorLanguage.JAVASCRIPT);
            awaitSyntaxSpans(scenario);

            openFindBar(scenario);
            typeQuery("const");
            assertEquals("1/2", findCountText(scenario));
            assertEquals(2, findSpanCount(scenario));
            assertTrue("syntax colouring survives opening find",
                    syntaxSpanCount(scenario) > 0);

            clickNext();
            assertTrue(syntaxSpanCount(scenario) > 0);

            closeFindBar(scenario);
            assertEquals("closing find clears only its own overlays",
                    0, findSpanCount(scenario));
            assertTrue("syntax colouring survives closing find",
                    syntaxSpanCount(scenario) > 0);
            assertEquals("const a = 1; const b = 2;", surfaceText(scenario));
        }
    }

    @Test
    public void closingTheLastTabWithFindOpenDiscardsCleanly() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("cat"));
            openFindBar(scenario);
            typeQuery("cat");
            typeReplacement("dog");
            onView(withId(R.id.editor_replace_all)).perform(click());
            assertEquals("dog", surfaceText(scenario));

            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                View close = ((ViewGroup) container).getChildAt(0)
                        .findViewById(R.id.tab_close);
                close.performClick();
            });

            awaitDialogText(R.string.editor_unsaved_title);
            onView(withText(R.string.editor_unsaved_discard)).inRoot(isDialog()).perform(click());

            awaitTabCount(scenario, 0);
            assertFalse("the find bar closes with the last tab", findBarVisible(scenario));
            awaitViewVisible(scenario, R.id.editor_empty_state);
        }
    }

    // ------------------------------------------------------------- editor setup

    private ViewInteraction editorField() {
        return onView(Matchers.allOf(
                isAssignableFrom(EditText.class),
                isDescendantOfA(withId(R.id.editor_surface))));
    }

    private void addTab(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.editor_tab_add)).perform(click());
        awaitTabCount(scenario, 1);
    }

    private void openFindBar(ActivityScenario<MainActivity> scenario) {
        // The find entry point lives in the status bar, which the IME can cover.
        closeSoftKeyboard();
        onView(withId(R.id.editor_find)).perform(click());
        awaitViewVisible(scenario, R.id.editor_find_bar);
        onView(withId(R.id.editor_find_query)).check(matches(isDisplayed()));
    }

    private void typeQuery(String query) {
        onView(withId(R.id.editor_find_query))
                .perform(click(), typeTextIntoFocusedView(query));
    }

    private void typeReplacement(String replacement) {
        onView(withId(R.id.editor_replace_query))
                .perform(click(), typeTextIntoFocusedView(replacement));
    }

    private void clickNext() {
        onView(withId(R.id.editor_find_next)).perform(click());
    }

    private void clickPrevious() {
        onView(withId(R.id.editor_find_previous)).perform(click());
    }

    private void closeFindBar(ActivityScenario<MainActivity> scenario) {
        closeSoftKeyboard();
        onView(withId(R.id.editor_find_close)).perform(click());
        awaitViewGone(scenario, R.id.editor_find_bar);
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

    private void selectRange(ActivityScenario<MainActivity> scenario, int start, int end) {
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                ((EditorSurfaceView) surface).selectRange(start, end);
            }
        });
    }

    private void setCaret(ActivityScenario<MainActivity> scenario, int offset) {
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            if (surface instanceof EditorSurfaceView) {
                ((EditorSurfaceView) surface).setCaret(offset);
            }
        });
    }

    private int findSpanCount(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(0);
        scenario.onActivity(activity -> {
            EditText field = findEditText(activity.findViewById(R.id.editor_surface));
            if (field == null) {
                return;
            }
            Editable text = field.getText();
            value.set(text == null ? 0
                    : text.getSpans(0, text.length(), BackgroundColorSpan.class).length);
        });
        return value.get();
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

    private String findCountText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            TextView count = activity.findViewById(R.id.editor_find_count);
            if (count != null && count.getText() != null) {
                value.set(count.getText().toString());
            }
        });
        return value.get();
    }

    private String findQueryText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            EditText query = activity.findViewById(R.id.editor_find_query);
            if (query != null && query.getText() != null) {
                value.set(query.getText().toString());
            }
        });
        return value.get();
    }

    private boolean findBarVisible(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean visible = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View bar = activity.findViewById(R.id.editor_find_bar);
            visible.set(bar != null && bar.getVisibility() == View.VISIBLE);
        });
        return visible.get();
    }

    private boolean viewEnabled(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean enabled = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            enabled.set(view != null && view.isEnabled());
        });
        return enabled.get();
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

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (viewVisible(scenario, viewId)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("view not visible: " + viewId, viewVisible(scenario, viewId));
    }

    private void awaitViewGone(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!viewVisible(scenario, viewId)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertFalse("view still visible: " + viewId, viewVisible(scenario, viewId));
    }

    private boolean viewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean visible = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            visible.set(view != null && view.getVisibility() == View.VISIBLE);
        });
        return visible.get();
    }

    private void awaitDialogText(int textRes) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AssertionError last = null;
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                onView(withText(textRes)).inRoot(isDialog())
                        .check(matches(isDisplayed()));
                return;
            } catch (AssertionError | RuntimeException failure) {
                last = failure instanceof AssertionError
                        ? (AssertionError) failure : new AssertionError(failure);
                SystemClock.sleep(100);
            }
        }
        throw last == null ? new AssertionError("dialog not shown: " + textRes) : last;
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
