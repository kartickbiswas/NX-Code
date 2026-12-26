package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.ai.context.AiContextAttachment;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.ai.AiUiState;
import com.nexbytex.nxcode.ui.ai.AiViewModel;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Device proof that the assistant's "Selected code" action still exists and is
 * wired to the live editor: only the selected range is attached, the chip is
 * removable, and an empty selection never falls back to the whole file.
 */
@RunWith(AndroidJUnit4.class)
public class AiSelectionAttachmentAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;
    private static final String TAG_AI = "ai";

    @Test
    public void selectedCodeAttachesExactTextAndCanBeRemoved() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            onView(org.hamcrest.Matchers.allOf(
                    isAssignableFrom(EditText.class),
                    isDescendantOfA(withId(R.id.editor_surface))))
                    .perform(click(),
                            typeTextIntoFocusedView("const value = 42;\nreturn value;"));
            closeSoftKeyboard();

            scenario.onActivity(activity -> {
                EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
                surface.selectRange(6, 11);
            });

            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitViewVisible(scenario, R.id.ai_input);

            onView(withId(R.id.ai_attach)).perform(click());
            onView(withText(R.string.ai_context_selection)).perform(click());

            awaitAttachmentCount(scenario, 1);
            AiContextAttachment attachment = aiViewModelState(scenario)
                    .getAttachments().get(0);
            assertEquals(AiContextAttachment.Kind.SELECTION, attachment.getKind());
            assertTrue("the chip names the file it came from: " + attachment.getLabel(),
                    attachment.getLabel().contains("untitled-1"));
            assertEquals("only the selected range is attached, verbatim",
                    "value", attachment.getSource().readContent().getContent());

            onView(withContentDescription(R.string.ai_context_remove)).perform(click());
            awaitAttachmentCount(scenario, 0);
        }
    }

    @Test
    public void emptySelectionDoesNotAttachTheWholeFile() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            onView(org.hamcrest.Matchers.allOf(
                    isAssignableFrom(EditText.class),
                    isDescendantOfA(withId(R.id.editor_surface))))
                    .perform(click(),
                            typeTextIntoFocusedView("const value = 42;"));
            closeSoftKeyboard();

            // Typing leaves a collapsed caret, not a selection. The AI panel is
            // opened only now; its fragment does not exist while the editor shows.
            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitViewVisible(scenario, R.id.ai_input);
            onView(withId(R.id.ai_attach)).perform(click());
            onView(withText(R.string.ai_context_selection)).perform(click());

            // Give the action time to show its toast, then assert nothing was added.
            SystemClock.sleep(500L);
            assertEquals("an empty selection must not attach the file",
                    0, attachmentCount(scenario));
        }
    }

    // --- helpers ---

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

    private int attachmentCount(ActivityScenario<MainActivity> scenario) {
        return aiViewModelState(scenario).getAttachments().size();
    }

    private void awaitAttachmentCount(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        int actual = -1;
        while (SystemClock.elapsedRealtime() < deadline) {
            actual = attachmentCount(scenario);
            if (actual == expected) {
                return;
            }
            SystemClock.sleep(50L);
        }
        assertEquals(expected, actual);
    }

    private AiUiState aiViewModelState(ActivityScenario<MainActivity> scenario) {
        AtomicReference<AiUiState> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            androidx.fragment.app.Fragment navHost = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            assertTrue(navHost instanceof androidx.navigation.fragment.NavHostFragment);
            androidx.fragment.app.Fragment shell = null;
            for (androidx.fragment.app.Fragment fragment
                    : navHost.getChildFragmentManager().getFragments()) {
                if (fragment instanceof com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment) {
                    shell = fragment;
                    break;
                }
            }
            assertNotNull("IDE shell must exist", shell);
            androidx.fragment.app.Fragment ai =
                    shell.getChildFragmentManager().findFragmentByTag(TAG_AI);
            assertNotNull("AI tool must exist", ai);
            AiViewModel viewModel = new ViewModelProvider(ai).get(AiViewModel.class);
            AiUiState state = viewModel.getState().getValue();
            value.set(state == null ? AiUiState.empty() : state);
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
        fail("view not visible: " + viewId);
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

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    private android.content.Context context() {
        return ApplicationProvider.getApplicationContext();
    }
}
