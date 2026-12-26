package com.nexbytex.nxcode.ui.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.workspace.WorkspaceResumeDecider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

/**
 * Last-workspace pointer behaviour on a real device: the pointer survives process restarts
 * through SharedPreferences, is cleared when its workspace no longer exists, and a cold
 * launch with nothing remembered stays on Home. The test restores the device's previous
 * pointer afterwards and never writes to the workspace registry.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceResumeAndroidTest {

    private static final long TIMEOUT_MS = 10_000L;
    private static final long POLL_MS = 50L;

    private Application app;
    @Nullable
    private String originalPointer;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        originalPointer = LaunchPrefs.getLastWorkspaceId(app);
        LaunchPrefs.clearLastWorkspaceId(app);
    }

    @After
    public void tearDown() {
        if (originalPointer == null) {
            LaunchPrefs.clearLastWorkspaceId(app);
        } else {
            LaunchPrefs.setLastWorkspaceId(app, originalPointer);
        }
    }

    @Test
    public void pointerRoundTripsAndClearsOnlyWhenItStillMatches() {
        LaunchPrefs.setLastWorkspaceId(app, "ws-remembered");
        assertEquals("ws-remembered", LaunchPrefs.getLastWorkspaceId(app));

        LaunchPrefs.clearLastWorkspaceIdIf(app, "ws-something-else");
        assertEquals("a different workspace must not clear the pointer",
                "ws-remembered", LaunchPrefs.getLastWorkspaceId(app));

        LaunchPrefs.clearLastWorkspaceIdIf(app, "ws-remembered");
        assertNull(LaunchPrefs.getLastWorkspaceId(app));

        LaunchPrefs.setLastWorkspaceId(app, "");
        assertNull("an empty id is never remembered", LaunchPrefs.getLastWorkspaceId(app));
    }

    @Test
    public void firstLaunchWithoutAPointerStaysOnHome() {
        WorkspaceResumeViewModel viewModel = new WorkspaceResumeViewModel(app);
        runOnMain(() -> viewModel.checkOnce(null));

        WorkspaceResumeViewModel.Decision decision =
                viewModel.getDecision().getValue();
        assertEquals(WorkspaceResumeDecider.Action.NONE, decision.getAction());
        assertNull(decision.getWorkspaceId());
    }

    @Test
    public void deletedWorkspaceClearsThePointerInsteadOfResuming() {
        String missingId = "ws-deleted-" + UUID.randomUUID();
        LaunchPrefs.setLastWorkspaceId(app, missingId);
        WorkspaceResumeViewModel viewModel = new WorkspaceResumeViewModel(app);

        runOnMain(() -> viewModel.checkOnce(missingId));

        WorkspaceResumeViewModel.Decision decision = awaitDecision(viewModel);
        assertEquals(WorkspaceResumeDecider.Action.CLEAR_POINTER, decision.getAction());
        assertNull(decision.getWorkspaceId());
        assertNull("a stale pointer must not survive the launch",
                LaunchPrefs.getLastWorkspaceId(app));
    }

    @Nullable
    private static WorkspaceResumeViewModel.Decision awaitDecision(
            WorkspaceResumeViewModel viewModel) {
        WorkspaceResumeViewModel.Decision decision = null;
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            decision = viewModel.getDecision().getValue();
            if (decision != null) {
                return decision;
            }
            SystemClock.sleep(POLL_MS);
        }
        assertTrue("the resume check never produced a decision", decision != null);
        return decision;
    }

    private static void runOnMain(Runnable work) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(work);
    }
}
