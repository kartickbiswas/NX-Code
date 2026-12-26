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

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.hamcrest.Matchers;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Connected coverage for unsaved-draft recovery: writes a real draft snapshot into the
 * app's internal storage, destroys the activity (clearing the shell-scoped ViewModel), and
 * launches a fresh activity to prove the draft comes back. Uses untitled tabs only, so no
 * Storage Access Framework tree is needed and no user file is touched. Corrupted snapshots
 * and file-backed drafts are covered by the JVM suite.
 */
@RunWith(AndroidJUnit4.class)
public class EditorDraftRecoveryAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;
    /** Matches FileEditorDraftStore.DIRECTORY_NAME; literal because it is package-private. */
    private static final String DRAFT_DIRECTORY = "editor-drafts";

    @After
    public void clearDraftsAfterTest() {
        // Drafts outlive activities by design; never leak this class's work into the
        // next connected test class that enters the IDE shell.
        WorkspaceSeed.ensureSeeded(context());
    }

    @Test
    public void untitledDraftIsRestoredAfterRestart() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);

            editorField().perform(click(), typeTextIntoFocusedView("recovered draft"));
            assertTrue("typing must mark the tab dirty", tabName(scenario, 0).contains("•"));
            awaitDraftSnapshot();
        }

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            awaitTabCount(scenario, 1);
            awaitSurfaceText(scenario, "recovered draft");
            assertTrue("a restored buffer is still unsaved",
                    tabName(scenario, 0).contains("•"));
            assertEquals("the caret reopens where the user left it",
                    "recovered draft".length(), selectionStart(scenario));
        }
    }

    @Test
    public void multipleUntitledDraftsRestoreIndependently() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("first draft"));
            addTab(scenario, 2);
            editorField().perform(click(), typeTextIntoFocusedView("second draft"));
            assertEquals(2, tabCount(scenario));

            // Give the 500 ms debounce and the atomic write time to store both buffers.
            SystemClock.sleep(1_200L);
            awaitDraftSnapshot();
        }

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            awaitTabCount(scenario, 2);
            List<String> restored = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                selectTab(scenario, i);
                restored.add(awaitSurfaceText(scenario, null));
                assertTrue("restored tab " + i + " must stay dirty",
                        tabName(scenario, i).contains("•"));
            }
            assertTrue("the first buffer must come back: " + restored,
                    restored.contains("first draft"));
            assertTrue("the second buffer must come back: " + restored,
                    restored.contains("second draft"));
            assertFalse("restored buffers must not be merged", restored.get(0)
                    .equals(restored.get(1)));
        }
    }

    @Test
    public void discardedDraftDoesNotReturnAfterRestart() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            addTab(scenario);
            editorField().perform(click(), typeTextIntoFocusedView("discard me"));
            awaitDraftSnapshot();

            closeSoftKeyboard();
            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                if (container instanceof ViewGroup && ((ViewGroup) container).getChildCount() > 0) {
                    ((ViewGroup) container).getChildAt(0)
                            .findViewById(R.id.tab_close).performClick();
                }
            });
            onView(withText(R.string.editor_unsaved_discard)).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withText(R.string.editor_unsaved_discard)).inRoot(isDialog())
                    .perform(click());

            awaitTabCount(scenario, 0);
            // Discarding is only real once the snapshot that described the tab is gone.
            awaitNoDraftSnapshot();
        }

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);

            SystemClock.sleep(1_000L);
            assertEquals("a discarded draft must never be recovered", 0, tabCount(scenario));
        }
    }

    // --------------------------------------------------------------- draft files

    private File draftDirectory() {
        return new File(context().getFilesDir(), DRAFT_DIRECTORY);
    }

    private boolean hasDraftSnapshot() {
        File[] files = draftDirectory().listFiles();
        if (files == null) {
            return false;
        }
        for (File file : files) {
            if (file.getName().endsWith(".drafts") && file.length() > 0L) {
                return true;
            }
        }
        return false;
    }

    private void awaitDraftSnapshot() {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (hasDraftSnapshot()) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("the draft snapshot was never written", hasDraftSnapshot());
    }

    private void awaitNoDraftSnapshot() {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!hasDraftSnapshot()) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertFalse("the discarded draft snapshot still exists", hasDraftSnapshot());
    }

    // ------------------------------------------------------------------ editor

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

    /**
     * Polls the selected surface until it shows {@code expected}, or (with null) until it
     * shows any text. Recovery is posted from a background load, so the tab strip can be
     * populated one frame before the surface binds the restored document.
     */
    private String awaitSurfaceText(ActivityScenario<MainActivity> scenario, String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        String current = surfaceText(scenario);
        while (SystemClock.elapsedRealtime() < deadline) {
            current = surfaceText(scenario);
            if (expected == null ? !current.isEmpty() : current.equals(expected)) {
                return current;
            }
            SystemClock.sleep(100);
        }
        if (expected == null) {
            assertFalse("a restored tab must show its text", current.isEmpty());
        } else {
            assertEquals(expected, current);
        }
        return current;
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
        if (completed) {
            // Seeds the demo workspaces and clears drafts left by earlier tests.
            WorkspaceSeed.ensureSeeded(context());
        }
    }
}
