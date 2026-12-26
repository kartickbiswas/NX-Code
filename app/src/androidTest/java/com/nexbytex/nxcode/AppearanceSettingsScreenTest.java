package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.color.MaterialColors;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.ui.common.AppearanceTheme;
import com.nexbytex.nxcode.ui.common.MotionPolicy;
import com.nexbytex.nxcode.ui.settings.SettingsSwitchRowView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class AppearanceSettingsScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private String originalTheme;
    private String originalAccent;
    private boolean originalDynamicColor;
    private boolean originalReduceMotion;

    @Before
    public void snapshotPreferences() {
        Context context = ApplicationProvider.getApplicationContext();
        originalTheme = ThemePrefs.getThemeMode(context);
        AppSettings settings = AppSettings.persisted(context);
        originalAccent = settings.accentColor();
        originalDynamicColor = settings.dynamicColor();
        originalReduceMotion = settings.reduceMotion();
        LaunchPrefs.setSetupCompleted(context, true);
    }

    @After
    public void restorePreferences() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemePrefs.setThemeMode(context, originalTheme);
        ThemePrefs.apply(context);
        AppSettings settings = AppSettings.persisted(context);
        settings.accentColor(originalAccent);
        settings.dynamicColor(originalDynamicColor);
        settings.reduceMotion(originalReduceMotion);
    }

    @Test
    public void appearanceControlsLoadPersistedValues() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemePrefs.setThemeMode(context, ThemePrefs.MODE_DARK);
        ThemePrefs.apply(context);
        AppSettings.persisted(context).accentColor(AppSettings.ACCENT_TEAL);
        AppSettings.persisted(context).dynamicColor(false);
        AppSettings.persisted(context).reduceMotion(true);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAppearance(scenario);

            assertTrue(((RadioButton) findViewById(scenario,
                    R.id.appearance_theme_dark)).isChecked());
            assertTrue(((RadioButton) findViewById(scenario,
                    R.id.appearance_accent_teal)).isChecked());
            assertTrue(((SettingsSwitchRowView) findViewById(scenario,
                    R.id.appearance_reduce_motion)).isChecked());
            assertFalse(((SettingsSwitchRowView) findViewById(scenario,
                    R.id.appearance_dynamic_colors)).isChecked());
            assertEquals(View.GONE, findViewById(scenario,
                    R.id.appearance_accent_dynamic_note).getVisibility());
        }
    }

    @Test
    public void accentSelectionPersistsAndTintsTheme() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).accentColor(AppSettings.ACCENT_BLUE);
        AppSettings.persisted(context).dynamicColor(false);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAppearance(scenario);

            RadioButton teal = (RadioButton) findViewById(scenario,
                    R.id.appearance_accent_teal);
            assertNotNull(teal);
            runOnMain(scenario, teal::performClick);

            awaitAccent(scenario, AppSettings.ACCENT_TEAL);
            assertEquals(AppSettings.ACCENT_TEAL,
                    AppSettings.persisted(ApplicationProvider.getApplicationContext())
                            .accentColor());
            assertTrue(isAccentApplied(scenario, R.color.nx_accent_teal));

            scenario.onActivity(activity -> {
                RadioGroup group = activity.findViewById(R.id.appearance_accent_group);
                RadioButton checked = group.findViewById(group.getCheckedRadioButtonId());
                assertEquals(R.id.appearance_accent_teal, checked == null ? -1 : checked.getId());
            });
        }
    }

    @Test
    public void dynamicColorControlMatchesPlatformSupport() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).dynamicColor(false);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAppearance(scenario);

            SettingsSwitchRowView dynamic = (SettingsSwitchRowView) findViewById(scenario,
                    R.id.appearance_dynamic_colors);
            assertNotNull(dynamic);
            boolean supported = AppearanceTheme.isDynamicColorAvailable();
            assertEquals(supported, dynamic.isEnabled());
            assertFalse(dynamic.isChecked());

            AtomicBoolean accentEnabled = new AtomicBoolean(false);
            scenario.onActivity(activity -> {
                RadioGroup group = activity.findViewById(R.id.appearance_accent_group);
                accentEnabled.set(group.getChildAt(0).isEnabled());
            });
            assertTrue("accent remains selectable while dynamic colors are off",
                    accentEnabled.get());
        }
    }

    @Test
    public void reduceMotionTogglePersists() {
        Context context = ApplicationProvider.getApplicationContext();
        AppSettings.persisted(context).reduceMotion(false);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAppearance(scenario);

            SettingsSwitchRowView row = (SettingsSwitchRowView) findViewById(scenario,
                    R.id.appearance_reduce_motion);
            assertNotNull(row);
            runOnMain(scenario, row::performClick);

            assertTrue(row.isChecked());
            assertTrue(AppSettings.persisted(ApplicationProvider.getApplicationContext())
                    .reduceMotion());
            assertTrue(MotionPolicy.isReduced(ApplicationProvider.getApplicationContext()));
        }
    }

    @Test
    public void reduceMotionSkipsDecorativeEnterAnimation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View view = new View(activity);
                view.setAlpha(0f);

                MotionPolicy.playEnter(view, R.anim.nx_text_in, true);
                assertEquals(1f, view.getAlpha(), 0f);
                assertNull(view.getAnimation());

                MotionPolicy.playEnter(view, R.anim.nx_text_in, false);
                assertNotNull("motion enabled must start the enter animation",
                        view.getAnimation());
                view.clearAnimation();
            });
        }
    }

    private void openAppearance(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        clickView(scenario, R.id.nav_settings);
        awaitDestination(scenario, R.id.globalSettingsFragment);
        clickView(scenario, R.id.settings_row_appearance);
        awaitDestination(scenario, R.id.appearanceSettingsFragment);
    }

    private void awaitAccent(ActivityScenario<MainActivity> scenario, String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (expected.equals(AppSettings.persisted(
                    ApplicationProvider.getApplicationContext()).accentColor())
                    && isAccentApplied(scenario, R.color.nx_accent_teal)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, AppSettings.persisted(
                ApplicationProvider.getApplicationContext()).accentColor());
        assertTrue("accent overlay not applied", isAccentApplied(scenario, R.color.nx_accent_teal));
    }

    private boolean isAccentApplied(ActivityScenario<MainActivity> scenario, int expectedColorRes) {
        AtomicBoolean applied = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            int actual = MaterialColors.getColor(activity,
                    androidx.appcompat.R.attr.colorPrimary, 0);
            applied.set(actual == activity.getColor(expectedColorRes));
        });
        return applied.get();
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

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        final View[] found = new View[1];
        scenario.onActivity(activity -> found[0] = activity.findViewById(viewId));
        return found[0];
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
