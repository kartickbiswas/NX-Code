package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.editor.EditorDraft;
import com.nexbytex.nxcode.ui.editor.EditorSession;
import com.nexbytex.nxcode.ui.editor.EditorSurfaceView;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModel;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModelFactory;
import com.nexbytex.nxcode.ui.editor.FileEditorDraftStore;
import com.nexbytex.nxcode.ui.editor.FileEditorSessionStore;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Verifies the bottom-nav destinations are top-level tabs: visiting any of them keeps the
 * workspace registry, the editor tab session, and unsaved drafts intact.
 */
@RunWith(AndroidJUnit4.class)
public class TopLevelNavigationTest {

    private static final long TIMEOUT_MS = 5000L;
    private static final String WORKSPACE_ID = "ws-001";
    private static final String WORKSPACE_NAME = "My Website";
    private static final String DRAFT_TEXT = "Step 12 draft survives bottom navigation";

    @Test
    public void topLevelNavigationKeepsWorkspaceRegistryDraftAndSession() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            List<String> registryBefore = workspaceIds();
            assertTrue(registryBefore.contains(WORKSPACE_ID));

            enterIdeWorkspace(scenario);
            createDraftInEditor(scenario);

            // Leave through the IDE back stack so the shell pauses and flushes its stores.
            pressBack();
            awaitViewVisible(scenario, R.id.files_empty_title);
            pressBack();
            awaitDestination(scenario, R.id.homeFragment);

            awaitDraftSaved();
            awaitSessionSaved();

            visitEveryTopLevelDestination(scenario);
            awaitDestination(scenario, R.id.homeFragment);

            assertEquals("workspace registry unchanged", registryBefore, workspaceIds());
            assertTrue("draft not erased by navigation", hasSavedDraft());
            assertEquals("session not erased by navigation", 1, savedSessionTabCount());

            // Reopening the workspace must restore the tab and its unsaved buffer.
            assertTrue(clickWorkspaceRow(scenario, WORKSPACE_NAME));
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            awaitViewVisible(scenario, R.id.ide_nav_items);
            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);
            awaitTabCount(scenario, 1);
            assertTrue("restored tab: " + tabName(scenario, 0),
                    tabName(scenario, 0).startsWith("untitled-1"));
            awaitEditorContent(scenario, DRAFT_TEXT);
            assertEquals("workspace registry still unchanged", registryBefore, workspaceIds());
        }
    }

    private void createDraftInEditor(ActivityScenario<MainActivity> scenario) {
        onView(withId(R.id.ide_nav_editor)).perform(click());
        awaitViewVisible(scenario, R.id.editor_tab_add);
        scenario.onActivity(activity -> {
            Fragment shell = shellOf(activity.getSupportFragmentManager());
            assertNotNull(shell);
            EditorTabsViewModel tabs = new ViewModelProvider(shell,
                    new EditorTabsViewModelFactory(activity, WORKSPACE_ID))
                    .get(EditorTabsViewModel.class);
            tabs.addUntitledTab(activity.getString(R.string.editor_untitled_prefix));
            String id = tabs.getSelectedTabId().getValue();
            assertNotNull(id);
            tabs.updateContent(id, DRAFT_TEXT);
        });
        awaitModelContent(scenario, DRAFT_TEXT);
    }

    private void visitEveryTopLevelDestination(ActivityScenario<MainActivity> scenario) {
        int[][] steps = {
                {R.id.nav_projects, R.id.projectsFragment},
                {R.id.nav_plugins, R.id.pluginsFragment},
                {R.id.nav_settings, R.id.globalSettingsFragment},
                {R.id.nav_home, R.id.homeFragment}
        };
        for (int[] step : steps) {
            clickView(scenario, step[0]);
            awaitDestination(scenario, step[1]);
        }
    }

    private void awaitDraftSaved() {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (hasSavedDraft()) {
                return;
            }
            SystemClock.sleep(100);
        }
        fail("draft with unsaved editor text was not persisted");
    }

    private boolean hasSavedDraft() {
        List<EditorDraft> drafts = new FileEditorDraftStore(context(), WORKSPACE_ID)
                .load().getDrafts();
        for (EditorDraft draft : drafts) {
            if (!draft.isFileBacked() && DRAFT_TEXT.equals(draft.getContent())) {
                return true;
            }
        }
        return false;
    }

    private void awaitSessionSaved() {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (savedSessionTabCount() == 1) {
                return;
            }
            SystemClock.sleep(100);
        }
        fail("open editor tab was not persisted");
    }

    private int savedSessionTabCount() {
        EditorSession session = new FileEditorSessionStore(context(), WORKSPACE_ID)
                .load().getSession();
        return session == null ? 0 : session.getTabs().size();
    }

    private List<String> workspaceIds() {
        WorkspaceRepository repository =
                ((NxCodeApplication) context().getApplicationContext())
                        .getWorkspaceRepository();
        List<String> ids = new ArrayList<>();
        for (WorkspaceRecord record : repository.getAll()) {
            ids.add(record.getId());
        }
        Collections.sort(ids);
        return ids;
    }

    private void awaitModelContent(ActivityScenario<MainActivity> scenario, String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicReference<String> current = new AtomicReference<>(null);
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                Fragment shell = shellOf(activity.getSupportFragmentManager());
                if (shell == null) {
                    current.set(null);
                    return;
                }
                EditorTabsViewModel tabs = new ViewModelProvider(shell,
                        new EditorTabsViewModelFactory(activity, WORKSPACE_ID))
                        .get(EditorTabsViewModel.class);
                com.nexbytex.nxcode.ui.editor.EditorDocument document =
                        tabs.getSelectedDocument().getValue();
                current.set(document == null ? null : document.getContent());
            });
            if (expected.equals(current.get())) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current.get());
    }

    private void awaitEditorContent(ActivityScenario<MainActivity> scenario, String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicReference<String> current = new AtomicReference<>(null);
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                View surface = activity.findViewById(R.id.editor_surface);
                current.set(surface instanceof EditorSurfaceView
                        ? ((EditorSurfaceView) surface).getContent() : null);
            });
            if (expected.equals(current.get())) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current.get());
    }

    private void enterIdeWorkspace(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, WORKSPACE_NAME));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
    }

    private boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario, String label) {
        AtomicBoolean clicked = new AtomicBoolean(false);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline && !clicked.get()) {
            scenario.onActivity(activity -> {
                View list = activity.findViewById(R.id.home_list);
                if (!(list instanceof RecyclerView)) {
                    return;
                }
                RecyclerView recycler = (RecyclerView) list;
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

    private static Fragment shellOf(FragmentManager activityFm) {
        Fragment navHost = activityFm.findFragmentById(R.id.nav_host_fragment);
        if (!(navHost instanceof NavHostFragment)) {
            return null;
        }
        FragmentManager navChildren = navHost.getChildFragmentManager();
        Fragment shell = navChildren.getPrimaryNavigationFragment();
        if (shell == null) {
            for (Fragment fragment : navChildren.getFragments()) {
                if (fragment instanceof com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment) {
                    shell = fragment;
                    break;
                }
            }
        }
        return shell;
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

    private void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            assertNotNull("view " + viewId, view);
            view.performClick();
        });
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

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
        }
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicInteger current = new AtomicInteger(-1);
        while (SystemClock.elapsedRealtime() < deadline) {
            current.set(destinationOf(scenario));
            if (current.get() == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current.get());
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
}
