package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.anything;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.Espresso;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.terminal.KeySequences;
import com.nexbytex.nxcode.terminal.PtySession;
import com.nexbytex.nxcode.terminal.TerminalService;
import com.nexbytex.nxcode.ui.terminal.TerminalView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * On-device tests for the interactive PTY terminal: real shell, real input,
 * real output through the emulator grid. The application-scoped
 * {@link TerminalService} is cleared before every test so session counts are
 * deterministic.
 */
@RunWith(AndroidJUnit4.class)
public class TerminalInteractiveTest {

    private static final long TIMEOUT_MS = 15000L;
    private static final String WORKSPACE_LABEL = "My Website";

    @Before
    public void clearSessions() {
        terminalService().closeAllPtySessions();
    }

    // ------------------------------------------------------------------ tests

    @Test
    public void terminalStartsRunningShell() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession session = awaitRunningSession(scenario);
            assertNotNull(session);
            assertEquals(PtySession.State.RUNNING, session.getState());
            assertTrue(session.getColumns() > 0);
            assertTrue(session.getRows() > 0);
        }
    }

    @Test
    public void echoCommandPrintsOutput() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            sendCommand(scenario, "echo nxterm_echo_ok");
            awaitScreenContains(scenario, "nxterm_echo_ok");
        }
    }

    @Test
    public void pwdRunsInsideWorkspaceDirectory() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            sendCommand(scenario, "pwd");
            // Workspace id is used as the POSIX-safe directory name.
            awaitScreenContains(scenario, "ws-001");
        }
    }

    @Test
    public void clearKeepsShellAlive() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            sendCommand(scenario, "echo before_clear");
            awaitScreenContains(scenario, "before_clear");

            onView(withId(R.id.terminal_menu_action)).perform(click());
            onView(withText(R.string.terminal_menu_clear)).perform(click());

            sendCommand(scenario, "echo after_clear");
            awaitScreenContains(scenario, "after_clear");
        }
    }

    @Test
    public void ctrlCInterruptsRunningCommand() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            sendCommand(scenario, "sleep 30");
            awaitScreenContains(scenario, "sleep 30");

            // Ctrl+C: latch Ctrl, then send 'c' as the composed printable.
            onTerminal(scenario, view -> {
                view.setCtrlLatched(true);
                view.sendLiteral("c");
            });
            sendCommand(scenario, "echo after_ctrl_c");
            // If the interrupt failed the shell stays blocked in sleep 30.
            awaitScreenContains(scenario, "after_ctrl_c");
        }
    }

    @Test
    public void sessionSurvivesToolSwitch() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            awaitRunningSession(scenario);
            sendCommand(scenario, "echo switch_marker");
            awaitScreenContains(scenario, "switch_marker");

            onView(withId(R.id.ide_nav_files)).perform(click());
            awaitViewVisible(scenario, R.id.files_empty_title);
            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitViewVisible(scenario, R.id.terminal_view);

            awaitScreenContains(scenario, "switch_marker");
        }
    }

    @Test
    public void sessionSurvivesRecreation() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession before = awaitRunningSession(scenario);
            sendCommand(scenario, "echo rotation_marker");
            awaitScreenContains(scenario, "rotation_marker");

            scenario.recreate();
            awaitViewVisible(scenario, R.id.ide_nav_items);
            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitViewVisible(scenario, R.id.terminal_view);

            awaitScreenContains(scenario, "rotation_marker");
            PtySession after = boundSession(scenario);
            assertNotNull(after);
            assertEquals(before.getId(), after.getId());
        }
    }

    @Test
    public void multipleSessionsAreIsolated() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession first = awaitRunningSession(scenario);
            sendCommand(scenario, "echo alpha_one");
            awaitScreenContains(scenario, "alpha_one");
            assertEquals("1", sessionCountText(scenario));

            onView(withId(R.id.terminal_new_action)).perform(click());
            awaitSessionCount(scenario, 2);
            PtySession second = awaitDifferentRunningSession(scenario, first.getId());
            assertNotEquals(first.getId(), second.getId());

            sendCommand(scenario, "echo beta_two");
            awaitScreenContains(scenario, "beta_two");

            // Switch back to the first session via the picker (first row:
            // insertion order, and @Before guarantees only these two exist).
            onView(withId(R.id.terminal_sessions_action)).perform(click());
            Espresso.onData(org.hamcrest.Matchers.anything()).atPosition(0).perform(click());
            awaitBoundSessionId(scenario, first.getId());

            awaitScreenContains(scenario, "alpha_one");
            // The second session's output must not leak into the first.
            assertFalse(screenText(scenario).contains("beta_two"));
        }
    }

    @Test
    public void keyboardShrinksAndRestoresGrid() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession session = awaitRunningSession(scenario);
            int rowsBefore = session.getRows();

            onView(withId(R.id.terminal_view)).perform(click());
            awaitRowsBelow(scenario, rowsBefore);

            hideKeyboard(scenario);
            awaitRowsAtLeast(scenario, rowsBefore);
        }
    }

    @Test
    public void exitShowsStatusAndNewSessionRecovers() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterTerminal(scenario);
            PtySession session = awaitRunningSession(scenario);

            sendCommand(scenario, "exit");
            awaitSessionState(scenario, PtySession.State.EXITED);
            awaitViewVisible(scenario, R.id.terminal_status);
            assertTrue(statusText(scenario).contains("Exited"));

            onView(withId(R.id.terminal_new_action)).perform(click());
            awaitSessionCount(scenario, 2);
            PtySession replacement = awaitDifferentRunningSession(scenario, session.getId());
            assertEquals(PtySession.State.RUNNING, replacement.getState());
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

    // ----------------------------------------------------------- interactions

    private void sendCommand(ActivityScenario<MainActivity> scenario, String command) {
        onTerminal(scenario, view -> {
            view.sendLiteral(command);
            view.sendKey(KeySequences.Key.ENTER);
        });
    }

    private interface TerminalAction {
        void run(TerminalView view);
    }

    private void onTerminal(ActivityScenario<MainActivity> scenario, TerminalAction action) {
        scenario.onActivity(activity -> {
            TerminalView view = activity.findViewById(R.id.terminal_view);
            assertNotNull(view);
            action.run(view);
        });
    }

    private PtySession boundSession(ActivityScenario<MainActivity> scenario) {
        AtomicReference<PtySession> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TerminalView view = activity.findViewById(R.id.terminal_view);
            value.set(view == null ? null : view.getBoundSession());
        });
        return value.get();
    }

    private String screenText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            TerminalView view = activity.findViewById(R.id.terminal_view);
            PtySession session = view == null ? null : view.getBoundSession();
            if (session != null) {
                value.set(session.getEmulator().getScreen().getTranscriptText());
            }
        });
        return value.get();
    }

    // ---------------------------------------------------------------- awaiting

    private PtySession awaitRunningSession(ActivityScenario<MainActivity> scenario) {
        return awaitSession(scenario, null, PtySession.State.RUNNING);
    }

    private PtySession awaitDifferentRunningSession(ActivityScenario<MainActivity> scenario,
                                                    String excludeId) {
        return awaitSession(scenario, excludeId, PtySession.State.RUNNING);
    }

    private PtySession awaitSession(ActivityScenario<MainActivity> scenario,
                                    String excludeId, PtySession.State state) {
        AtomicReference<PtySession> found = new AtomicReference<>();
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            if (session == null) {
                return false;
            }
            boolean matches = session.getState() == state
                    && (excludeId == null || !excludeId.equals(session.getId()));
            if (matches) {
                found.set(session);
            }
            return matches;
        }, "session state " + state);
        return found.get();
    }

    private void awaitSessionState(ActivityScenario<MainActivity> scenario,
                                   PtySession.State state) {
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            return session != null && session.getState() == state;
        }, "bound session state " + state);
    }

    private void awaitBoundSessionId(ActivityScenario<MainActivity> scenario, String id) {
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            return session != null && id.equals(session.getId());
        }, "bound session id " + id);
    }

    private void awaitScreenContains(ActivityScenario<MainActivity> scenario, String needle) {
        awaitTrue(() -> screenText(scenario).contains(needle), "screen text: " + needle);
    }

    private void awaitSessionCount(ActivityScenario<MainActivity> scenario, int expected) {
        awaitTrue(() -> String.valueOf(expected).equals(sessionCountText(scenario)),
                "session count " + expected);
    }

    private void awaitRowsBelow(ActivityScenario<MainActivity> scenario, int limit) {
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            return session != null && session.getRows() < limit;
        }, "rows below " + limit);
    }

    private void awaitRowsAtLeast(ActivityScenario<MainActivity> scenario, int minimum) {
        awaitTrue(() -> {
            PtySession session = boundSession(scenario);
            return session != null && session.getRows() >= minimum;
        }, "rows >= " + minimum);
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

    // ------------------------------------------------------------------ views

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
        java.util.concurrent.atomic.AtomicInteger current =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        scenario.onActivity(activity -> {
            androidx.fragment.app.Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof androidx.navigation.fragment.NavHostFragment) {
                androidx.navigation.NavController controller =
                        ((androidx.navigation.fragment.NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }

    private String sessionCountText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(R.id.terminal_session_count);
            value.set(view == null || view.getText() == null
                    ? "" : view.getText().toString());
        });
        return value.get();
    }

    private String statusText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(R.id.terminal_status);
            value.set(view == null || view.getText() == null
                    ? "" : view.getText().toString());
        });
        return value.get();
    }

    private void hideKeyboard(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            TerminalView view = activity.findViewById(R.id.terminal_view);
            InputMethodManager imm = (InputMethodManager)
                    activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null && view != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        });
    }

    // --------------------------------------------------------------- workspace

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

    private TerminalService terminalService() {
        return ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getTerminalService();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(ApplicationProvider.getApplicationContext());
        }
    }
}
