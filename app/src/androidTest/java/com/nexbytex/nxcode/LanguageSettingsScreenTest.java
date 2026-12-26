package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.appbar.MaterialToolbar;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.settings.SettingsRowView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Device coverage for the English-only Language screen: no selector is exposed,
 * the supported language is stated explicitly, and neither visiting the screen
 * nor recreating/restarting the activity changes the app or device locale.
 */
@RunWith(AndroidJUnit4.class)
public class LanguageSettingsScreenTest {

    private static final long TIMEOUT_MS = 10000L;

    @Before
    public void setUp() {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), true);
    }

    @Test
    public void onlyEnglishIsExposedWithoutASelector() {
        Context context = ApplicationProvider.getApplicationContext();
        String deviceLocaleBefore = Locale.getDefault().toLanguageTag();

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openLanguageSettings(scenario);

            assertNoSelectorIds(context);
            assertEquals("no language radio group may exist",
                    0, context.getResources().getIdentifier(
                            "language_group", "id", context.getPackageName()));

            SettingsRowView current =
                    (SettingsRowView) findViewById(scenario, R.id.language_current);
            assertNotNull(current);
            assertFalse("the English row must not pretend to be selectable",
                    current.isClickable() || current.hasOnClickListeners());
            assertEquals("English", text(current, R.id.settings_row_title));
            assertEquals(context.getString(R.string.language_only_available),
                    text(current, R.id.settings_row_subtitle));

            TextView note = (TextView) findViewById(scenario, R.id.language_note);
            assertNotNull(note);
            String noteText = note.getText().toString();
            assertTrue(noteText.contains("only language included"));
            assertTrue(noteText.contains("never changes your device settings"));

            MaterialToolbar toolbar =
                    (MaterialToolbar) findViewById(scenario, R.id.screen_toolbar);
            assertNotNull(toolbar);
            assertEquals(context.getString(R.string.screen_language_settings),
                    toolbar.getTitle().toString());

            scenario.onActivity(activity -> {
                View row = activity.findViewById(R.id.language_current);
                assertFalse("tapping the static row must not start a locale change",
                        row.performClick());
            });
            assertTrue("no per-app locale may be set",
                    appLocaleTags(scenario).isEmpty());
            assertEquals("the device language must not be changed",
                    deviceLocaleBefore, Locale.getDefault().toLanguageTag());
        }
    }

    @Test
    public void localeStateSurvivesRecreationNavigationAndRestart() {
        Context context = ApplicationProvider.getApplicationContext();
        String deviceLocaleBefore = Locale.getDefault().toLanguageTag();
        assertNoLanguagePreference(context);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openLanguageSettings(scenario);
            String initial = appLocaleTags(scenario);
            assertTrue(initial.isEmpty());
            assertEnglishScreen(scenario, context);

            scenario.recreate();
            awaitDestination(scenario, R.id.languageSettingsFragment);
            assertEquals("recreation must not apply a locale",
                    initial, appLocaleTags(scenario));
            assertEnglishScreen(scenario, context);

            navigateUp(scenario);
            awaitDestination(scenario, R.id.globalSettingsFragment);
            assertEquals("leaving the screen must not apply a locale",
                    initial, appLocaleTags(scenario));
        }

        try (ActivityScenario<MainActivity> restarted =
                     ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(restarted, R.id.homeFragment);
            assertEquals("restart must not apply a locale",
                    "", appLocaleTags(restarted));
            openLanguageSettings(restarted);
            assertEnglishScreen(restarted, context);
            assertEquals("restart must not apply a locale",
                    "", appLocaleTags(restarted));
        }

        assertNoLanguagePreference(context);
        assertEquals("the device language must not be changed",
                deviceLocaleBefore, Locale.getDefault().toLanguageTag());
    }

    private void assertEnglishScreen(ActivityScenario<MainActivity> scenario, Context context) {
        SettingsRowView current =
                (SettingsRowView) findViewById(scenario, R.id.language_current);
        assertNotNull(current);
        assertEquals("English", text(current, R.id.settings_row_title));
        assertEquals(context.getString(R.string.language_only_available),
                text(current, R.id.settings_row_subtitle));
        assertNoSelectorIds(context);
    }

    private void assertNoSelectorIds(Context context) {
        for (String name : new String[]{"language_group", "language_system", "language_english"}) {
            assertEquals("no selector id may exist: " + name, 0,
                    context.getResources().getIdentifier(name, "id", context.getPackageName()));
        }
    }

    private void assertNoLanguagePreference(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE);
        assertFalse("no language choice may be persisted",
                prefs.contains("language") || prefs.contains("app_language")
                        || prefs.contains("app_locale") || prefs.contains("locale"));
    }

    private String appLocaleTags(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> tags = new AtomicReference<>("");
        scenario.onActivity(activity ->
                tags.set(AppCompatDelegate.getApplicationLocales().toLanguageTags()));
        return tags.get();
    }

    private String text(View root, int viewId) {
        TextView view = root.findViewById(viewId);
        assertNotNull("text view " + viewId, view);
        return view.getText().toString();
    }

    private void openLanguageSettings(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.nav_settings).performClick());
        awaitDestination(scenario, R.id.globalSettingsFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.settings_row_language).performClick());
        awaitDestination(scenario, R.id.languageSettingsFragment);
    }

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> found = new AtomicReference<>();
        scenario.onActivity(activity -> found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private void navigateUp(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                ((NavHostFragment) fragment).getNavController().navigateUp();
            }
        });
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        int current = -1;
        while (SystemClock.elapsedRealtime() < deadline) {
            current = destinationOf(scenario);
            if (current == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, current);
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicReference<Integer> id = new AtomicReference<>(-1);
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
