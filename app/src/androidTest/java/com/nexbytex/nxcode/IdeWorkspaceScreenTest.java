package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModel;
import com.nexbytex.nxcode.ui.editor.EditorTabsViewModelFactory;
import com.nexbytex.nxcode.ui.ide.IdeSessionViewModel;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class IdeWorkspaceScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String TAG_FILES = "files";
    private static final String TAG_EDITOR = "editor";
    private static final String TAG_TERMINAL = "terminal";
    private static final String TAG_AI = "ai";

    @Test
    public void ideShellShowsFourNavItemsAndFilesByDefault() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            assertFalse(bottomNavVisible(scenario));
            assertTrue(viewOf(scenario, R.id.ide_nav_items).getVisibility() == View.VISIBLE);
            assertEquals("My Website", toolbarTitle(scenario));
            assertEquals(R.id.ideWorkspaceFragment, destinationOf(scenario));

            assertEquals(4, childCount(scenario, R.id.ide_nav_items));
            assertEquals("Files", navLabel(scenario, R.id.ide_nav_files));
            assertEquals("Editor", navLabel(scenario, R.id.ide_nav_editor));
            assertEquals("Terminal", navLabel(scenario, R.id.ide_nav_terminal));
            assertEquals("AI", navLabel(scenario, R.id.ide_nav_ai));

            assertEquals(context().getString(R.string.cd_open_files),
                    viewOf(scenario, R.id.ide_nav_files).getContentDescription());
            assertEquals(context().getString(R.string.cd_open_editor),
                    viewOf(scenario, R.id.ide_nav_editor).getContentDescription());
            assertEquals(context().getString(R.string.cd_open_terminal),
                    viewOf(scenario, R.id.ide_nav_terminal).getContentDescription());
            assertEquals(context().getString(R.string.cd_open_ai),
                    viewOf(scenario, R.id.ide_nav_ai).getContentDescription());

            assertTrue(viewOf(scenario, R.id.ide_nav_files).isSelected());
            assertFalse(viewOf(scenario, R.id.ide_nav_editor).isSelected());
            assertFalse(viewOf(scenario, R.id.ide_nav_terminal).isSelected());
            assertFalse(viewOf(scenario, R.id.ide_nav_ai).isSelected());

            awaitViewVisible(scenario, R.id.files_empty_title);
            assertEquals(context().getString(R.string.files_empty_title),
                    textOf(scenario, R.id.files_empty_title));
            assertEquals(context().getString(R.string.files_empty_state),
                    textOf(scenario, R.id.files_empty_state));
        }
    }

    @Test
    public void switchingToolsKeepsShellToolbarAndNavFixed() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            View toolbar = viewOf(scenario, R.id.screen_toolbar);
            View ideNav = viewOf(scenario, R.id.ide_nav_items);

            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);
            assertEquals(R.id.ideWorkspaceFragment, destinationOf(scenario));
            assertSame(toolbar, viewOf(scenario, R.id.screen_toolbar));
            assertSame(ideNav, viewOf(scenario, R.id.ide_nav_items));
            assertEquals("My Website", toolbarTitle(scenario));

            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitViewVisible(scenario, R.id.terminal_view);
            assertEquals(R.id.ideWorkspaceFragment, destinationOf(scenario));

            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitViewVisible(scenario, R.id.ai_input);
            assertEquals(R.id.ideWorkspaceFragment, destinationOf(scenario));

            onView(withId(R.id.ide_nav_files)).perform(click());
            awaitViewVisible(scenario, R.id.files_empty_title);
            assertEquals(R.id.ideWorkspaceFragment, destinationOf(scenario));

            assertNotNull(findChild(scenario, TAG_FILES));
            assertNotNull(findChild(scenario, TAG_EDITOR));
            assertNotNull(findChild(scenario, TAG_TERMINAL));
            assertNotNull(findChild(scenario, TAG_AI));
        }
    }

    @Test
    public void backFromChildReturnsToFilesThenExitsIde() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitViewVisible(scenario, R.id.terminal_view);

            pressBack();
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            awaitViewVisible(scenario, R.id.files_empty_title);
            assertTrue(viewOf(scenario, R.id.ide_nav_files).isSelected());

            pressBack();
            awaitDestination(scenario, R.id.homeFragment);
            assertTrue(bottomNavVisible(scenario));
        }
    }

    @Test
    public void editorTabsCreateSwitchCloseAndSurviveToolSwitch() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);

            onView(withId(R.id.editor_tab_add)).perform(click());
            onView(withId(R.id.editor_tab_add)).perform(click());
            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 3);

            assertEquals("untitled-1", tabName(scenario, 0));
            assertEquals("untitled-2", tabName(scenario, 1));
            assertEquals("untitled-3", tabName(scenario, 2));
            assertTrue(tabAt(scenario, 2).isSelected());

            onView(withId(R.id.editor_tab_add)).perform(click());
            awaitTabCount(scenario, 4);
            assertTrue(tabAt(scenario, 3).isSelected());

            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                View close = ((ViewGroup) container).getChildAt(0)
                        .findViewById(R.id.tab_close);
                close.performClick();
            });
            awaitTabCount(scenario, 3);
            assertEquals("untitled-2", tabName(scenario, 0));
            assertTrue(tabAt(scenario, 3 - 1).isSelected());

            scenario.onActivity(activity -> {
                View container = activity.findViewById(R.id.editor_tab_container);
                ((ViewGroup) container).getChildAt(0).performClick();
            });
            assertTrue(tabAt(scenario, 0).isSelected());

            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitViewVisible(scenario, R.id.terminal_view);
            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);

            assertEquals(3, tabCount(scenario));
            assertTrue(tabAt(scenario, 0).isSelected());
            assertEquals("untitled-2", tabName(scenario, 0));
        }
    }

    @Test
    public void saveAsShowsSelectedFolderAndCancelKeepsUntitledTab() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);
            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);

            scenario.onActivity(activity -> {
                Fragment shell = shellOf(activity.getSupportFragmentManager());
                assertNotNull(shell);
                IdeSessionViewModel session = new ViewModelProvider(shell)
                        .get(IdeSessionViewModel.class);
                session.setFolderContext(new IdeSessionViewModel.FolderContext(
                        "ws-001", "content://nx.test/tree/root/document/src", "src/lib"));
                EditorTabsViewModel tabs = new ViewModelProvider(shell,
                        new EditorTabsViewModelFactory(activity, "ws-001"))
                        .get(EditorTabsViewModel.class);
                tabs.addUntitledTab(activity.getString(R.string.editor_untitled_prefix));
                String id = tabs.getSelectedTabId().getValue();
                assertNotNull(id);
                tabs.updateContent(id, "hello");
                // Open the dialog in the same main-thread turn as selecting the folder,
                // so this test never depends on async storage.
                tabs.saveSelected();
            });

            awaitSaveAsDialog();
            onView(withText(R.string.editor_save_as_title)).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withId(R.id.create_item_destination)).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withText(context().getString(
                    R.string.editor_save_as_destination, "src/lib")))
                    .inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).inRoot(isDialog()).perform(click());
            onView(withText(R.string.editor_save_as_title)).check(doesNotExist());

            scenario.onActivity(activity -> {
                Fragment shell = shellOf(activity.getSupportFragmentManager());
                assertNotNull(shell);
                EditorTabsViewModel tabs = new ViewModelProvider(shell,
                        new EditorTabsViewModelFactory(activity, "ws-001"))
                        .get(EditorTabsViewModel.class);
                assertEquals(1, tabs.getTabs().getValue().size());
                String id = tabs.getSelectedTabId().getValue();
                assertNotNull(id);
                assertEquals("hello", tabs.getSelectedDocument().getValue().getContent());
                assertTrue(tabs.hasUnsavedChanges(id));
            });
        }
    }

    @Test
    public void projectSettingsMenuActionPassesWorkspaceId() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            scenario.onActivity(activity -> {
                Toolbar toolbar = activity.findViewById(R.id.screen_toolbar);
                toolbar.getMenu().performIdentifierAction(R.id.menu_project_settings, 0);
            });
            awaitDestination(scenario, R.id.projectSettingsFragment);
            assertEquals("ws-001", workspaceIdOf(scenario));
        }
    }

    @Test
    public void returningFromProjectSettingsKeepsSingleFilesFragment() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            enterIdeWorkspace(scenario);

            scenario.onActivity(activity -> {
                Toolbar toolbar = activity.findViewById(R.id.screen_toolbar);
                toolbar.getMenu().performIdentifierAction(R.id.menu_project_settings, 0);
            });
            awaitDestination(scenario, R.id.projectSettingsFragment);

            pressBack();
            awaitDestination(scenario, R.id.ideWorkspaceFragment);
            awaitViewVisible(scenario, R.id.files_empty_title);

            assertEquals(1, countChildren(scenario, TAG_FILES));
        }
    }

    private void enterIdeWorkspace(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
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

    private String navLabel(ActivityScenario<MainActivity> scenario, int itemId) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            View item = activity.findViewById(itemId);
            String label = findFirstLabel(item);
            value.set(label == null ? "" : label);
        });
        return value.get();
    }

    private static String findFirstLabel(View root) {
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.length() > 0) {
                return text.toString();
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                String found = findFirstLabel(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private int childCount(ActivityScenario<MainActivity> scenario, int containerId) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            View container = activity.findViewById(containerId);
            count.set(container instanceof ViewGroup
                    ? ((ViewGroup) container).getChildCount() : -1);
        });
        return count.get();
    }

    private int tabCount(ActivityScenario<MainActivity> scenario) {
        return childCount(scenario, R.id.editor_tab_container);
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

    private View tabAt(ActivityScenario<MainActivity> scenario, int index) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            View container = activity.findViewById(R.id.editor_tab_container);
            if (container instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) container;
                if (index < group.getChildCount()) {
                    value.set(group.getChildAt(index));
                }
            }
        });
        return value.get();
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

    private Fragment findChild(ActivityScenario<MainActivity> scenario, String tag) {
        AtomicReference<Fragment> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            Fragment shell = shellOf(activity.getSupportFragmentManager());
            if (shell != null) {
                value.set(shell.getChildFragmentManager().findFragmentByTag(tag));
            }
        });
        return value.get();
    }

    private int countChildren(ActivityScenario<MainActivity> scenario, String tag) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment shell = shellOf(activity.getSupportFragmentManager());
            if (shell == null) {
                return;
            }
            int found = 0;
            for (Fragment fragment : shell.getChildFragmentManager().getFragments()) {
                if (tag.equals(fragment.getTag())) {
                    found++;
                }
            }
            count.set(found);
        });
        return count.get();
    }

    private static Fragment shellOf(androidx.fragment.app.FragmentManager activityFm) {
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

    private String textOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(viewId);
            value.set(view == null || view.getText() == null
                    ? "" : view.getText().toString());
        });
        return value.get();
    }

    private String toolbarTitle(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            Toolbar toolbar = activity.findViewById(R.id.screen_toolbar);
            CharSequence title = toolbar == null ? null : toolbar.getTitle();
            value.set(title == null ? "" : title.toString());
        });
        return value.get();
    }

    private String workspaceIdOf(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentBackStackEntry() != null
                        && controller.getCurrentBackStackEntry().getArguments() != null) {
                    value.set(controller.getCurrentBackStackEntry().getArguments()
                            .getString(NavArgs.WORKSPACE_ID));
                }
            }
        });
        return value.get();
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private boolean bottomNavVisible(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Boolean> visible = new AtomicReference<>(false);
        scenario.onActivity(activity -> {
            View shell = activity.findViewById(R.id.bottom_nav_shell);
            visible.set(shell != null && shell.getVisibility() == View.VISIBLE);
        });
        return visible.get();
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

    private void awaitSaveAsDialog() {
        // A dialog owns a separate window. Espresso can race against the window-focus
        // handover and latch onto the activity root, so wait for the dialog root first.
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        RuntimeException last = null;
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                onView(withText(R.string.editor_save_as_title)).inRoot(isDialog())
                        .check(matches(org.hamcrest.Matchers.anything()));
                return;
            } catch (RuntimeException e) {
                last = e;
                SystemClock.sleep(100);
            }
        }
        if (last != null) {
            throw last;
        }
        throw new AssertionError("Save As dialog not shown");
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
                NavController controller = ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }
}
