package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.plugin.PluginManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Project Store navigation, search, category filtering and honest action states. */
@RunWith(AndroidJUnit4.class)
public class ExploreScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String[] CATALOG_PLUGIN_IDS = {
            "community.markdown", "community.git", "community.rest"
    };

    @Before
    public void removeCatalogTestPlugins() {
        PluginManager manager = pluginManager();
        for (String id : CATALOG_PLUGIN_IDS) {
            if (manager.find(id) != null) {
                manager.uninstall(id);
            }
        }
    }

    @Test
    public void storeShowsInstalledPluginsAndDiscoveryCards() {
        openStore(scenario -> {
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_plugins));
            assertEquals(context().getString(R.string.explore_title),
                    toolbarTitle(scenario));

            String installedHeader = awaitListText(scenario,
                    R.id.explore_section_title, "INSTALLED PLUGINS");
            assertNotNull("installed header", installedHeader);
            assertNotNull("installed rows come from the registry",
                    awaitListText(scenario, R.id.explore_installed_name, ""));
            assertNotNull("discovery cards", awaitListText(scenario,
                    R.id.explore_card_title, ""));
            assertNotNull("discover header", awaitListText(scenario,
                    R.id.explore_section_title, "DISCOVER"));
        });
    }

    @Test
    public void searchShowsNoResultsAndClearRestoresTheCatalog() {
        openStore(scenario -> {
            assertNotNull(awaitListText(scenario, R.id.explore_card_title, ""));

            setSearch(scenario, "zzzz-no-results");
            assertNotNull("no-results message", awaitListText(scenario,
                    R.id.explore_message_text, "No results for"));
            assertTrue("cards hidden behind no-results",
                    awaitAbsent(scenario, R.id.explore_card_title));

            View clear = awaitListChild(scenario, R.id.explore_message_action);
            assertNotNull(clear);
            runOnMain(scenario, clear::performClick);

            assertNotNull("cards return after clearing",
                    awaitListText(scenario, R.id.explore_card_title, ""));
            assertEquals("", searchText(scenario));
        });
    }

    @Test
    public void appsCategoryFiltersCardsAndHidesInstalledSection() {
        openStore(scenario -> {
            clickView(scenario, R.id.explore_category_apps);

            assertNotNull(awaitListText(scenario, R.id.explore_card_type, "App template"));
            assertTrue(isViewSelected(scenario, R.id.explore_category_apps));
            assertTrue("installed section is plugin-only",
                    awaitAbsent(scenario, R.id.explore_installed_name));
            scenario.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.explore_list);
                assertNotNull(list);
                for (int i = 0; i < list.getChildCount(); i++) {
                    View badge = list.getChildAt(i).findViewById(R.id.explore_card_type);
                    if (badge instanceof TextView) {
                        assertEquals("App template", badge instanceof TextView
                                ? ((TextView) badge).getText().toString() : "");
                    }
                }
            });
        });
    }

    @Test
    public void unavailablePluginExplainsThatRemoteInstallIsNotAvailable() {
        openStore(scenario -> {
            setSearch(scenario, "markdown");
            scrollListToEnd(scenario);
            View action = awaitListChild(scenario, R.id.explore_card_action);
            assertNotNull(action);
            assertEquals(context().getString(R.string.explore_install_action),
                    ((TextView) action).getText().toString());

            runOnMain(scenario, action::performClick);

            onView(withText(R.string.explore_plugin_remote_message))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withText(R.string.explore_install_action))
                    .inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel))
                    .inRoot(isDialog())
                    .perform(click());
        });
    }

    @Test
    public void installedPluginRowOpensPluginDetails() {
        openStore(scenario -> {
            assertNotNull(awaitListChild(scenario, R.id.explore_installed_name));
            View row = listRowContaining(scenario, R.id.explore_installed_name);
            assertNotNull(row);
            runOnMain(scenario, row::performClick);

            awaitDestination(scenario, R.id.pluginDetailsFragment);
            assertFalse("details is not a top-level destination",
                    isBottomNavVisible(scenario));
        });
    }

    @Test
    public void manageActionOpensPluginSettingsAndBackReturnsToStore() {
        openStore(scenario -> {
            setSearch(scenario, "rest");
            scrollListToEnd(scenario);
            View manage = awaitListChild(scenario, R.id.explore_banner_manage);
            assertNotNull(manage);
            runOnMain(scenario, manage::performClick);

            awaitDestination(scenario, R.id.pluginsSettingsFragment);
            assertFalse(isBottomNavVisible(scenario));

            pressBack(scenario);
            awaitDestination(scenario, R.id.pluginsFragment);
            assertTrue(isBottomNavVisible(scenario));
            assertTrue(isSelected(scenario, R.id.nav_plugins));
        });
    }

    @Test
    public void templateCardOpensCreateProjectWithItsTypePreset() {
        openStore(scenario -> {
            clickView(scenario, R.id.explore_category_apps);
            View card = awaitListChild(scenario, R.id.explore_card_title);
            assertNotNull(card);
            View row = listRowContaining(scenario, R.id.explore_card_action);
            assertNotNull(row);
            TextView title = row.findViewById(R.id.explore_card_title);
            assertEquals("Android App", title.getText().toString());
            View action = row.findViewById(R.id.explore_card_action);
            assertEquals(context().getString(R.string.explore_card_action_new_project),
                    ((TextView) action).getText().toString());

            runOnMain(scenario, action::performClick);

            awaitDestination(scenario, R.id.createProjectFragment);
            assertEquals("Android App", awaitTypeValue(scenario, "Android App"));
        });
    }

    // ------------------------------------------------------------------ helpers

    private interface ScenarioAction {
        void run(ActivityScenario<MainActivity> scenario);
    }

    private void openStore(ScenarioAction action) {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
            clickView(scenario, R.id.nav_plugins);
            awaitDestination(scenario, R.id.pluginsFragment);
            awaitView(scenario, R.id.explore_list);
            action.run(scenario);
        }
    }

    private PluginManager pluginManager() {
        return ((NxCodeApplication) ApplicationProvider.getApplicationContext())
                .getPluginManager();
    }

    private void setSearch(ActivityScenario<MainActivity> scenario, String query) {
        scenario.onActivity(activity -> {
            EditText input = activity.findViewById(R.id.explore_search_input);
            assertNotNull(input);
            input.setText(query);
        });
    }

    private String searchText(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> text = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            EditText input = activity.findViewById(R.id.explore_search_input);
            text.set(input == null || input.getText() == null
                    ? "" : input.getText().toString());
        });
        return text.get();
    }

    private String awaitTypeValue(ActivityScenario<MainActivity> scenario, String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        AtomicReference<String> value = new AtomicReference<>("");
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity(activity -> {
                TextView input = activity.findViewById(R.id.create_type_input);
                value.set(input == null || input.getText() == null
                        ? "" : input.getText().toString());
            });
            if (expected.contentEquals(value.get())) {
                return value.get();
            }
            SystemClock.sleep(100);
        }
        return value.get();
    }

    private void scrollListToEnd(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.explore_list);
            assertNotNull(list);
            RecyclerView.Adapter<?> adapter = list.getAdapter();
            assertNotNull(adapter);
            list.scrollToPosition(Math.max(0, adapter.getItemCount() - 1));
        });
        SystemClock.sleep(300);
    }

    private View awaitView(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            View view = plainView(scenario, viewId);
            if (view != null) {
                return view;
            }
            SystemClock.sleep(100);
        }
        return plainView(scenario, viewId);
    }

    private View plainView(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private View listChild(ActivityScenario<MainActivity> scenario, int childId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.explore_list);
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i).findViewById(childId);
                if (child != null && child.getVisibility() == View.VISIBLE) {
                    value.set(child);
                    return;
                }
            }
        });
        return value.get();
    }

    private View awaitListChild(ActivityScenario<MainActivity> scenario, int childId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            View child = listChild(scenario, childId);
            if (child != null) {
                return child;
            }
            SystemClock.sleep(100);
        }
        return listChild(scenario, childId);
    }

    private View listRowContaining(ActivityScenario<MainActivity> scenario, int childId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            RecyclerView list = activity.findViewById(R.id.explore_list);
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                View item = list.getChildAt(i);
                if (item.findViewById(childId) != null) {
                    value.set(item);
                    return;
                }
            }
        });
        return value.get();
    }

    private String awaitListText(ActivityScenario<MainActivity> scenario, int childId,
                                 String contains) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicReference<String> value = new AtomicReference<>();
            scenario.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.explore_list);
                if (list == null) {
                    return;
                }
                for (int i = 0; i < list.getChildCount(); i++) {
                    View child = list.getChildAt(i).findViewById(childId);
                    if (child instanceof TextView) {
                        String text = ((TextView) child).getText().toString();
                        if (text.contains(contains)) {
                            value.set(text);
                            return;
                        }
                    }
                }
            });
            if (value.get() != null) {
                return value.get();
            }
            SystemClock.sleep(100);
        }
        return null;
    }

    private boolean awaitAbsent(ActivityScenario<MainActivity> scenario, int childId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (listChild(scenario, childId) == null) {
                return true;
            }
            SystemClock.sleep(100);
        }
        return listChild(scenario, childId) == null;
    }

    private boolean isViewSelected(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean selected = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            selected.set(view != null && view.isSelected());
        });
        return selected.get();
    }

    private void runOnMain(ActivityScenario<MainActivity> scenario, Runnable action) {
        scenario.onActivity(activity -> action.run());
    }

    private void clickView(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            assertNotNull("view " + viewId, view);
            view.performClick();
        });
    }

    private void pressBack(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
    }

    private String toolbarTitle(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> value = new AtomicReference<>("");
        scenario.onActivity(activity -> {
            androidx.appcompat.widget.Toolbar toolbar =
                    activity.findViewById(R.id.screen_toolbar);
            CharSequence title = toolbar == null ? null : toolbar.getTitle();
            value.set(title == null ? "" : title.toString());
        });
        return value.get();
    }

    private boolean isBottomNavVisible(ActivityScenario<MainActivity> scenario) {
        AtomicBoolean visible = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View shell = activity.findViewById(R.id.bottom_nav_shell);
            visible.set(shell != null && shell.getVisibility() == View.VISIBLE);
        });
        return visible.get();
    }

    private boolean isSelected(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicBoolean selected = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            View item = activity.findViewById(viewId);
            selected.set(item != null && item.isSelected());
        });
        return selected.get();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), completed);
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

    private android.content.Context context() {
        return ApplicationProvider.getApplicationContext();
    }
}
