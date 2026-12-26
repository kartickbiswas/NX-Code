package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.ViewInteraction;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Device coverage for the editor's selection appearance and text capture. The
 * selection must use the explicit translucent-blue editor colour in both
 * themes, and the exact selected range must remain readable while the editor is
 * hidden behind the AI panel.
 */
@RunWith(AndroidJUnit4.class)
public class EditorSelectionAndroidTest {

    private static final long TIMEOUT_MS = 5_000L;

    @Test
    public void selectionHighlightUsesTranslucentBlue() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);

            EditText field = editorField(scenario);
            assertNotNull(field);
            int configured = ContextCompat.getColor(context(),
                    R.color.editor_selection_highlight);
            int actual = field.getHighlightColor();

            assertEquals("selection must use the NX Code translucent-blue resource",
                    configured, actual);
            int alpha = Color.alpha(actual);
            assertTrue("highlight must be translucent, not opaque: 0x"
                    + Integer.toHexString(actual), alpha > 0 && alpha < 255);
            assertTrue("highlight must remain blue-dominant: 0x"
                            + Integer.toHexString(actual),
                    Color.blue(actual) > Color.red(actual)
                            && Color.blue(actual) > Color.green(actual));
        }
    }

    @Test
    public void nightSelectionColorIsAlsoTranslucentBlue() {
        int night = ContextCompat.getColor(nightContext(), R.color.editor_selection_highlight);
        int alpha = Color.alpha(night);
        assertTrue("dark theme highlight must be translucent: 0x"
                + Integer.toHexString(night), alpha > 0 && alpha < 255);
        assertTrue("dark theme highlight must stay blue: 0x"
                        + Integer.toHexString(night),
                Color.blue(night) > Color.red(night)
                        && Color.blue(night) > Color.green(night));
    }

    @Test
    public void selectedRangeIsExactAndSurvivesSwitchingToAiTab() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            openEditorPanel(scenario);
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 1);
            editorField().perform(click(),
                    typeTextIntoFocusedView("const value = 42;\nreturn value;"));

            assertEquals("const value = 42;\nreturn value;", surfaceText(scenario));
            scenario.onActivity(activity -> {
                EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
                surface.selectRange(6, 11);
            });

            assertEquals("exactly the selected range is captured",
                    "value", selectedText(scenario));
            assertEquals(6, selectionStart(scenario));
            assertEquals(11, selectionEnd(scenario));

            // The AI panel is a sibling fragment; the editor stays added but hidden.
            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitViewVisible(scenario, R.id.ai_input);

            assertEquals("hiding the editor must not collapse or move the selection",
                    "value", selectedText(scenario));
        }
    }

    // --- helpers ---

    private ViewInteraction editorField() {
        return onView(org.hamcrest.Matchers.allOf(
                isAssignableFrom(EditText.class),
                isDescendantOfA(withId(R.id.editor_surface))));
    }

    private EditText editorField(ActivityScenario<MainActivity> scenario) {
        AtomicReference<EditText> value = new AtomicReference<>(null);
        scenario.onActivity(activity -> value.set(
                findEditText(activity.findViewById(R.id.editor_surface))));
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

    private int selectionStart(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> value = new AtomicReference<>(-1);
        scenario.onActivity(activity -> {
            EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
            value.set(surface.getSelectionStart());
        });
        return value.get();
    }

    private int selectionEnd(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> value = new AtomicReference<>(-1);
        scenario.onActivity(activity -> {
            EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
            value.set(surface.getSelectionEnd());
        });
        return value.get();
    }

    private String selectedText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
            value.set(surface.getSelectedText());
        });
        return value.get();
    }

    private String surfaceText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            EditorSurfaceView surface = activity.findViewById(R.id.editor_surface);
            value.set(surface.getContent());
        });
        return value.get();
    }

    private Context nightContext() {
        Configuration config = new Configuration(
                context().getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        return context().createConfigurationContext(config);
    }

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
        AtomicReference<Integer> current = new AtomicReference<>(-1);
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

    private static Context context() {
        return ApplicationProvider.getApplicationContext();
    }
}
