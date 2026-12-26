package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Selection;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Connected coverage for the tab-size preference changing how existing tab characters are
 * drawn. The buffer must keep its literal '\t' — only the paragraph stops behind it change —
 * and the change must survive the real settings path (AppSettings → fragment onResume).
 */
@RunWith(AndroidJUnit4.class)
public class EditorTabWidthAndroidTest {

    private static final long TIMEOUT_MS = 10_000L;

    private int originalTabSize;

    @Before
    public void capturePreferences() {
        originalTabSize = AppSettings.persisted(context()).editorTabSize();
    }

    @After
    public void restorePreferences() {
        AppSettings.persisted(context()).editorTabSize(originalTabSize);
    }

    @Test
    public void tabSizeSettingChangesDisplayedWidthWithoutRewritingText() {
        setSetupCompleted(true);
        setTabSize(AppSettings.EDITOR_TAB_SIZE_MIN);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());

            setContent(scenario, "\tX");
            waitForIdle();
            float narrow = lineWidth(scenario);
            assertTrue("layout must exist for the single line", narrow > 0f);
            assertEquals("loading must not rewrite the tab", "\tX", surfaceText(scenario));

            // The real settings path: persist the new width, then resume the editor so the
            // fragment re-applies preferences exactly as it does after Settings closes.
            setTabSize(AppSettings.EDITOR_TAB_SIZE_MAX);
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitForIdle();

            float wide = lineWidth(scenario);
            assertTrue("an 8-wide tab must be wider than a 2-wide tab (" + wide + " vs "
                    + narrow + ")", wide > narrow);
            assertEquals("changing the width must not rewrite the buffer", "\tX",
                    surfaceText(scenario));
        }
    }

    @Test
    public void changingTabSizeKeepsCaretSelectionAndTabCharacters() {
        setSetupCompleted(true);
        setTabSize(AppSettings.EDITOR_TAB_SIZE_DEFAULT);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());

            String content = "if (x) {\n\ty();\n}\n";
            setContent(scenario, content);
            waitForIdle();
            scenario.onActivity(activity -> {
                EditText field = editTextField(activity);
                field.setSelection(9, 12);
            });

            setTabSize(8);
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            waitForIdle();

            assertEquals(content, surfaceText(scenario));
            assertEquals("the selection must survive a tab-width change", 9,
                    selectionStart(scenario));
            assertEquals(12, selectionEnd(scenario));
        }
    }

    @Test
    public void largeTabbedDocumentLoadsAndTypingKeepsTabsIntact() {
        setSetupCompleted(true);
        setTabSize(AppSettings.EDITOR_TAB_SIZE_DEFAULT);

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            builder.append("\t\tvalue").append(i).append('\n');
        }
        String content = builder.toString();

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());

            setContent(scenario, content);
            waitForIdle();
            assertEquals("a large tabbed document must load unchanged", content,
                    surfaceText(scenario));

            // Type inside the indentation of one line: the tab targets after the caret
            // move, and the editor must re-stop that line without disturbing the file.
            scenario.onActivity(activity -> {
                EditText field = editTextField(activity);
                field.getText().insert(1, "x");
            });
            waitForIdle();

            String edited = surfaceText(scenario);
            assertEquals(content.length() + 1, edited.length());
            assertTrue("the tabs must stay literal after an edit", edited.startsWith("\tx\tvalue0"));
        }
    }

    // ---------------------------------------------------------------- helpers

    private void setContent(ActivityScenario<MainActivity> scenario, String content) {
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            ((EditorSurfaceView) surface).setContent(content);
        });
    }

    private String surfaceText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            View surface = activity.findViewById(R.id.editor_surface);
            value.set(((EditorSurfaceView) surface).getContent());
        });
        return value.get();
    }

    private float lineWidth(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Float> width = new AtomicReference<>(-1f);
        scenario.onActivity(activity -> {
            EditText field = editTextField(activity);
            Layout layout = field == null ? null : field.getLayout();
            if (layout != null && layout.getLineCount() > 0) {
                width.set(layout.getLineWidth(0));
            }
        });
        return width.get();
    }

    private int selectionStart(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            EditText field = editTextField(activity);
            if (field != null && field.getText() != null) {
                value.set(Selection.getSelectionStart(field.getText()));
            }
        });
        return value.get();
    }

    private int selectionEnd(ActivityScenario<MainActivity> scenario) {
        AtomicInteger value = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            EditText field = editTextField(activity);
            if (field != null && field.getText() != null) {
                value.set(Selection.getSelectionEnd(field.getText()));
            }
        });
        return value.get();
    }

    private EditText editTextField(MainActivity activity) {
        return findEditText(activity.findViewById(R.id.editor_surface));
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

    private void openEditorPanel(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.ide_nav_editor)).perform(click());
        awaitViewVisible(scenario, R.id.editor_tab_add);
    }

    private void enterIdeWorkspace(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue("workspace row must be clickable", clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
    }

    private boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario, String label) {
        AtomicReference<Boolean> clicked = new AtomicReference<>(false);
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
                    if (child.findViewById(R.id.row_name) != null && containsText(child, label)) {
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
            AtomicReference<Boolean> visible = new AtomicReference<>(false);
            scenario.onActivity(activity -> {
                View view = activity.findViewById(viewId);
                visible.set(view != null && view.getVisibility() == View.VISIBLE);
            });
            if (visible.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("view not visible: " + viewId);
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger current = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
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
            if (current.get() == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current.get());
    }

    private void waitForIdle() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private void setTabSize(int tabSize) {
        AppSettings.persisted(context()).editorTabSize(tabSize);
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }
}
