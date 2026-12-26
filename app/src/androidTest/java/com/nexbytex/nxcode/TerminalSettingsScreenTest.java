package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.Espresso;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.terminal.PtySession;
import com.nexbytex.nxcode.terminal.TerminalService;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;
import com.nexbytex.nxcode.ui.terminal.TerminalView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

/**
 * Device coverage for the Terminal settings screen: persisted values load into
 * the controls and the supported preferences actually reach the running
 * terminal (font metrics, cursor defaults, scrollback for new sessions).
 */
@RunWith(AndroidJUnit4.class)
public class TerminalSettingsScreenTest {

    private static final long TIMEOUT_MS = 15000L;
    private static final String WORKSPACE_LABEL = "My Website";

    private int originalFontSize;
    private int originalCursorStyle;
    private boolean originalBlink;
    private int originalScrollback;

    @Before
    public void snapshotPreferences() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(context);
        originalFontSize = settings.terminalFontSize();
        originalCursorStyle = settings.terminalCursorStyle();
        originalBlink = settings.terminalCursorBlink();
        originalScrollback = settings.terminalScrollbackRows();
        LaunchPrefs.setSetupCompleted(context, true);
        WorkspaceSeed.ensureSeeded(context);
        terminalService().closeAllPtySessions();
    }

    @After
    public void restorePreferences() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(context);
        settings.terminalFontSize(originalFontSize);
        settings.terminalCursorStyle(originalCursorStyle);
        settings.terminalCursorBlink(originalBlink);
        settings.terminalScrollbackRows(originalScrollback);
        terminalService().closeAllPtySessions();
    }

    @Test
    public void settingsScreenShowsPersistedValues() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings settings = AppSettings.persisted(context);
        settings.terminalFontSize(17);
        settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BAR);
        settings.terminalCursorBlink(true);
        settings.terminalScrollbackRows(1000);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openGlobalTerminalSettings(scenario);

            TextView value = (TextView) findViewById(scenario,
                    R.id.terminal_settings_font_value);
            assertEquals("17 sp", value.getText().toString());
            assertTrue(((RadioButton) findViewById(scenario,
                    R.id.terminal_settings_cursor_bar)).isChecked());
            assertTrue(((SettingsSwitchRowView) findViewById(scenario,
                    R.id.terminal_settings_blink)).isChecked());
            assertTrue(((RadioButton) findViewById(scenario,
                    R.id.terminal_settings_scrollback_1000)).isChecked());
        }
    }

    @Test
    public void fontSizePersistsAndResizesTheLiveGrid() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).terminalFontSize(
                AppSettings.TERMINAL_FONT_SIZE_DEFAULT);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            int columnsBefore = boundSession(scenario).getColumns();

            openTerminalSettingsFromTerminal(scenario);
            int target = AppSettings.TERMINAL_FONT_SIZE_DEFAULT + 2;
            for (int i = 0; i < 2; i++) {
                onView(withId(R.id.terminal_settings_font_plus)).perform(click());
            }
            assertEquals(target,
                    AppSettings.persisted(context).terminalFontSize());

            returnToTerminal(scenario);
            awaitFontSize(scenario, target);
            awaitTrue(() -> boundSession(scenario) != null, "terminal session rebound");
            assertTrue("larger font must reduce the column count",
                    boundSession(scenario).getColumns() < columnsBefore);
        }
    }

    @Test
    public void cursorStyleAndBlinkApplyToTheBoundSession() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).terminalCursorStyle(
                AppSettings.TERMINAL_CURSOR_STYLE_BLOCK);
        AppSettings.persisted(context).terminalCursorBlink(false);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);

            openTerminalSettingsFromTerminal(scenario);
            onView(withId(R.id.terminal_settings_cursor_bar)).perform(click());
            onView(withId(R.id.terminal_settings_blink)).perform(click());
            assertTrue(AppSettings.persisted(context).terminalCursorBlink());

            returnToTerminal(scenario);
            awaitTrue(() -> {
                PtySession session = boundSession(scenario);
                return session != null
                        && session.getCursorStyle()
                        == com.termux.terminal.TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR;
            }, "cursor style applied");
            awaitTrue(() -> {
                TerminalView view = terminalView(scenario);
                return view != null && view.isCursorBlinkEnabled();
            }, "cursor blink enabled");
            // The view drives the emulator's blink phase; it must actually alternate.
            awaitTrue(() -> {
                PtySession session = boundSession(scenario);
                return session != null && !session.getEmulator().shouldCursorBeVisible();
            }, "blink phase hides the cursor");
        }
    }

    @Test
    public void scrollbackChangeOnlyAffectsNewSessions() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).terminalScrollbackRows(10000);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession first = awaitRunningSession(scenario);
            assertEquals(10000, first.getTranscriptRows());

            openTerminalSettingsFromTerminal(scenario);
            onView(withId(R.id.terminal_settings_scrollback_500)).perform(click());
            assertEquals(500, AppSettings.persisted(context).terminalScrollbackRows());
            returnToTerminal(scenario);

            awaitTrue(() -> {
                PtySession session = boundSession(scenario);
                return session != null && session.getId().equals(first.getId());
            }, "original session rebound");
            assertEquals("existing history capacity must not change",
                    10000, boundSession(scenario).getTranscriptRows());

            onView(withId(R.id.terminal_new_action)).perform(click());
            awaitSessionCount(scenario, 2);
            awaitTrue(() -> {
                PtySession session = boundSession(scenario);
                return session != null && !session.getId().equals(first.getId())
                        && session.getTranscriptRows() == 500;
            }, "new session uses the new scrollback capacity");
        }
    }

    @Test
    public void unsupportedShellChoiceIsNotInteractive() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openGlobalTerminalSettings(scenario);

            View shell = findViewById(scenario, R.id.terminal_settings_shell);
            assertFalse("shell row must not pretend to offer a choice",
                    shell.isClickable() && shell.hasOnClickListeners());
            TextView subtitle = shell.findViewById(R.id.settings_row_subtitle);
            assertNotNull(subtitle);
            assertTrue(subtitle.getText().toString().contains("platform shell"));
        }
    }

    // -------------------------------------------------------------- navigation

    private void enterTerminal(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, WORKSPACE_LABEL));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
        onView(withId(R.id.ide_nav_terminal)).perform(click());
        awaitViewVisible(scenario, R.id.terminal_view);
    }

    private void openGlobalTerminalSettings(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        onView(withId(R.id.nav_settings)).perform(click());
        awaitDestination(scenario, R.id.globalSettingsFragment);
        onView(withId(R.id.settings_row_terminal)).perform(click());
        awaitDestination(scenario, R.id.terminalSettingsFragment);
    }

    private void openTerminalSettingsFromTerminal(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.terminal_menu_action)).perform(click());
        onView(withText(R.string.terminal_menu_settings)).perform(click());
        awaitDestination(scenario, R.id.terminalSettingsFragment);
    }

    private void returnToTerminal(ActivityScenario<MainActivity> scenario) {
        Espresso.pressBack();
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.terminal_view);
    }

    // --------------------------------------------------------------- observing

    private TerminalView terminalView(ActivityScenario<MainActivity> scenario) {
        AtomicReference<TerminalView> value = new AtomicReference<>();
        scenario.onActivity(activity ->
                value.set(activity.findViewById(R.id.terminal_view)));
        return value.get();
    }

    private PtySession boundSession(ActivityScenario<MainActivity> scenario) {
        TerminalView view = terminalView(scenario);
        return view == null ? null : view.getBoundSession();
    }

    private void awaitFontSize(ActivityScenario<MainActivity> scenario, int expected) {
        awaitTrue(() -> {
            TerminalView view = terminalView(scenario);
            return view != null && view.getFontSizeSp() == expected;
        }, "terminal font size " + expected);
    }

    private PtySession awaitRunningSession(ActivityScenario<MainActivity> scenario) {
        AtomicReference<PtySession> found = new AtomicReference<>();
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            if (session != null && session.getState() == PtySession.State.RUNNING) {
                found.set(session);
                return true;
            }
            return false;
        }, "running terminal session");
        return found.get();
    }

    private void awaitSessionCount(ActivityScenario<MainActivity> scenario, int expected) {
        awaitTrue(() -> {
            TextView view = (TextView) findViewById(scenario, R.id.terminal_session_count);
            return view != null && String.valueOf(expected).equals(view.getText().toString());
        }, "session count " + expected);
    }

    private void awaitTrue(Condition condition, String what) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition.ok()) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("timed out waiting for " + what, condition.ok());
    }

    private interface Condition {
        boolean ok();
    }

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        awaitTrue(() -> {
            View view = findViewById(scenario, viewId);
            return view != null && view.getVisibility() == View.VISIBLE;
        }, "view visible " + viewId);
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
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), label)) {
                    return true;
                }
            }
        }
        return false;
    }

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        final View[] found = new View[1];
        scenario.onActivity(activity -> found[0] = activity.findViewById(viewId));
        return found[0];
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
        AtomicInteger id = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    id.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return id.get();
    }

    private TerminalService terminalService() {
        return ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getTerminalService();
    }
}
