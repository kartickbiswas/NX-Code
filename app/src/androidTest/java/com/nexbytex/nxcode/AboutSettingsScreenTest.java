package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.pm.PackageInfoCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.appbar.MaterialToolbar;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.settings.SettingsRowView;

import org.hamcrest.BaseMatcher;
import org.hamcrest.Description;
import org.hamcrest.Matcher;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Device coverage for the About screen: metadata must match the installed
 * package, unavailable destinations must say so, and the licenses row must
 * open the notices document that ships in this build.
 */
@RunWith(AndroidJUnit4.class)
public class AboutSettingsScreenTest {

    private static final long TIMEOUT_MS = 10000L;

    private static final int[][] UNAVAILABLE_ROWS = {
            {R.id.about_check_updates, R.string.about_check_updates,
                    R.string.about_check_updates_unavailable},
            {R.id.about_documentation, R.string.settings_documentation,
                    R.string.about_documentation_unavailable},
            {R.id.about_privacy, R.string.about_privacy,
                    R.string.about_privacy_unavailable},
            {R.id.about_terms, R.string.about_terms,
                    R.string.about_terms_unavailable},
            {R.id.about_follow_us, R.string.about_follow_us,
                    R.string.about_follow_us_unavailable},
    };

    @Before
    public void setUp() {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), true);
    }

    @Test
    public void metadataMatchesInstalledPackage() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        PackageManager manager = context.getPackageManager();
        PackageInfo info = manager.getPackageInfo(context.getPackageName(), 0);
        String expectedName = info.applicationInfo.loadLabel(manager).toString();
        String expectedVersion = info.versionName == null
                ? context.getString(R.string.about_value_unknown) : info.versionName;
        String expectedBuild = String.valueOf(PackageInfoCompat.getLongVersionCode(info));

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            MaterialToolbar toolbar =
                    (MaterialToolbar) findViewById(scenario, R.id.screen_toolbar);
            assertNotNull(toolbar);
            assertEquals(context.getString(R.string.screen_about),
                    toolbar.getTitle().toString());

            TextView name = (TextView) findViewById(scenario, R.id.about_name);
            assertNotNull(name);
            assertEquals(expectedName, name.getText().toString());

            assertEquals(expectedVersion,
                    rowSubtitle(scenario, R.id.about_version));
            assertEquals(expectedBuild,
                    rowSubtitle(scenario, R.id.about_build));
        }
    }

    @Test
    public void unavailableDestinationsAreLabelledAndInert() {
        Context context = ApplicationProvider.getApplicationContext();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            for (int[] mapping : UNAVAILABLE_ROWS) {
                SettingsRowView row = (SettingsRowView) findViewById(scenario, mapping[0]);
                assertNotNull("row " + mapping[0], row);
                assertEquals(View.VISIBLE, row.getVisibility());
                assertEquals(context.getString(mapping[1]),
                        text(row, R.id.settings_row_title));
                assertEquals("row " + context.getString(mapping[0]) + " must state its state",
                        context.getString(mapping[2]),
                        text(row, R.id.settings_row_subtitle));

                ImageView chevron = row.findViewById(R.id.settings_row_chevron);
                assertNotNull(chevron);
                assertEquals("no chevron may promise an action on row " + mapping[0],
                        View.GONE, chevron.getVisibility());
                assertFalse("unavailable row must not be clickable", row.isClickable());
                assertFalse("unavailable row must not have a click listener",
                        row.hasOnClickListeners());
                AtomicReference<Boolean> performed = new AtomicReference<>();
                scenario.onActivity(activity -> performed.set(row.performClick()));
                assertFalse("tapping an unavailable row must do nothing", performed.get());
            }

            assertEquals(View.GONE,
                    chevronVisibility(scenario, R.id.about_version));
            assertEquals(View.GONE,
                    chevronVisibility(scenario, R.id.about_build));
        }
    }

    @Test
    public void brandSectionStatesWhatIsAndIsNotRecorded() {
        Context context = ApplicationProvider.getApplicationContext();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            ImageView logo = (ImageView) findViewById(scenario, R.id.about_logo);
            assertNotNull("the approved brand artwork must be shown", logo);
            assertEquals(View.VISIBLE, logo.getVisibility());

            assertEquals(context.getString(R.string.about_us_body),
                    ((TextView) findViewById(scenario, R.id.about_us_body)).getText().toString());
            assertTrue("the publisher must be the real application id",
                    ((TextView) findViewById(scenario, R.id.about_us_publisher))
                            .getText().toString().contains("com.nexbytex.nxcode"));
            assertTrue("unrecorded company information must be admitted, not invented",
                    ((TextView) findViewById(scenario, R.id.about_us_unrecorded))
                            .getText().toString().contains("No legal entity"));
        }
    }

    @Test
    public void whatsNewRowOpensReleaseNotesForThisBuildAndReturns() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        PackageManager manager = context.getPackageManager();
        PackageInfo info = manager.getPackageInfo(context.getPackageName(), 0);
        String expectedTitle = context.getString(R.string.whats_new_release_title,
                info.versionName, String.valueOf(PackageInfoCompat.getLongVersionCode(info)));

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            assertEquals(View.VISIBLE,
                    chevronVisibility(scenario, R.id.about_whats_new));
            scenario.onActivity(activity ->
                    activity.findViewById(R.id.about_whats_new).performClick());
            awaitDestination(scenario, R.id.whatsNewFragment);

            MaterialToolbar toolbar =
                    (MaterialToolbar) findViewById(scenario, R.id.screen_toolbar);
            assertNotNull(toolbar);
            assertEquals(context.getString(R.string.screen_whats_new),
                    toolbar.getTitle().toString());

            TextView title = (TextView) findViewById(scenario, R.id.whats_new_release_title);
            assertEquals(expectedTitle, title.getText().toString());

            TextView scope = (TextView) findViewById(scenario, R.id.whats_new_scope_note);
            assertEquals(context.getString(R.string.whats_new_scope_note),
                    scope.getText().toString());

            LinearLayout list = (LinearLayout) findViewById(scenario, R.id.whats_new_list);
            assertTrue("the release notes must list the shipped features",
                    list.getChildCount() >= 5);
            assertTrue("each note must render as text",
                    ((TextView) list.getChildAt(0)).getText().length() > 20);

            navigateUp(scenario);
            awaitDestination(scenario, R.id.aboutSettingsFragment);
            assertNotNull(findViewById(scenario, R.id.about_whats_new));
        }
    }

    @Test
    public void reportProblemShowsLocalSummaryAndSaysSubmissionIsUnconfigured() {
        Context context = ApplicationProvider.getApplicationContext();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            scenario.onActivity(activity ->
                    activity.findViewById(R.id.about_report_problem).performClick());

            AtomicReference<String> body = new AtomicReference<>("");
            onView(allOf(withId(R.id.diagnostic_report_body), isDisplayed()))
                    .check(matches(captureText(body)));
            String report = body.get();
            assertTrue("the summary must carry the build facts",
                    report.contains(context.getString(R.string.diag_field_version)));
            assertTrue(report.contains(context.getString(R.string.diag_field_build)));
            assertTrue(report.contains(context.getString(R.string.diag_field_device)));
            assertTrue("the summary must state that nothing was submitted",
                    report.contains(context.getString(R.string.about_report_problem_note)));
            assertFalse("the report must not claim the problem was sent",
                    report.contains("submitted"));

            onView(withId(android.R.id.button1)).check(matches(withText(
                    context.getString(R.string.about_copy))));
            onView(withId(android.R.id.button2)).check(matches(withText(
                    context.getString(R.string.about_close))));

            onView(withId(android.R.id.button1)).perform(click());

            ClipboardManager clipboard = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            assertNotNull(clipboard);
            ClipData clip = clipboard.getPrimaryClip();
            assertNotNull("copying must place the summary on the clipboard", clip);
            assertTrue(clip.getItemCount() > 0);
            assertEquals(report, clip.getItemAt(0).coerceToText(context).toString());
        }
    }

    @Test
    public void licensesRowOpensShippedNoticesAndReturns() {
        Context context = ApplicationProvider.getApplicationContext();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAbout(scenario);

            SettingsRowView licenses = (SettingsRowView) findViewById(
                    scenario, R.id.about_licenses);
            assertNotNull(licenses);
            assertEquals(context.getString(R.string.about_licenses_sub),
                    text(licenses, R.id.settings_row_subtitle));
            assertEquals(View.VISIBLE,
                    chevronVisibility(scenario, R.id.about_licenses));

            scenario.onActivity(activity ->
                    activity.findViewById(R.id.about_licenses).performClick());
            awaitDestination(scenario, R.id.licensesFragment);

            MaterialToolbar toolbar =
                    (MaterialToolbar) findViewById(scenario, R.id.screen_toolbar);
            assertNotNull(toolbar);
            assertEquals(context.getString(R.string.screen_licenses),
                    toolbar.getTitle().toString());

            TextView scope = (TextView) findViewById(scenario, R.id.licenses_scope_note);
            assertNotNull(scope);
            assertEquals(context.getString(R.string.licenses_scope_note),
                    scope.getText().toString());

            awaitTextContains(scenario, R.id.licenses_body, "# Third-Party Notices");
            awaitTextContains(scenario, R.id.licenses_body, "Termux terminal-emulator");
            awaitTextContains(scenario, R.id.licenses_body, "LiteRT-LM Android");
            TextView body = (TextView) findViewById(scenario, R.id.licenses_body);
            assertTrue(body.getText().toString().length() > 200);
            assertFalse("the failure state must not mask real notices",
                    body.getText().toString().contains(
                            context.getString(R.string.licenses_load_failed)));

            navigateUp(scenario);
            awaitDestination(scenario, R.id.aboutSettingsFragment);
            assertNotNull(findViewById(scenario, R.id.about_licenses));
        }
    }

    private void openAbout(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.nav_settings).performClick());
        awaitDestination(scenario, R.id.globalSettingsFragment);
        scenario.onActivity(activity ->
                activity.findViewById(R.id.settings_row_about).performClick());
        awaitDestination(scenario, R.id.aboutSettingsFragment);
    }

    private String rowSubtitle(ActivityScenario<MainActivity> scenario, int rowId) {
        SettingsRowView row = (SettingsRowView) findViewById(scenario, rowId);
        assertNotNull("row " + rowId, row);
        return text(row, R.id.settings_row_subtitle);
    }

    private int chevronVisibility(ActivityScenario<MainActivity> scenario, int rowId) {
        AtomicReference<Integer> visibility = new AtomicReference<>();
        scenario.onActivity(activity -> {
            View row = activity.findViewById(rowId);
            assertNotNull("row " + rowId, row);
            ImageView chevron = row.findViewById(R.id.settings_row_chevron);
            assertNotNull(chevron);
            visibility.set(chevron.getVisibility());
        });
        return visibility.get();
    }

    /**
     * The report dialog lives in its own window, so its text is read through the
     * matcher Espresso already resolved rather than through the activity.
     */
    private static Matcher<View> captureText(AtomicReference<String> sink) {
        return new BaseMatcher<View>() {
            @Override
            public boolean matches(Object item) {
                if (!(item instanceof TextView)) {
                    return false;
                }
                sink.set(((TextView) item).getText().toString());
                return true;
            }

            @Override
            public void describeTo(Description description) {
                description.appendText("captures the text of a TextView");
            }
        };
    }

    private String text(View root, int viewId) {
        TextView view = root.findViewById(viewId);
        assertNotNull("text view " + viewId, view);
        return view.getText() == null ? "" : view.getText().toString();
    }

    private View findViewById(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> found = new AtomicReference<>();
        scenario.onActivity(activity -> found.set(activity.findViewById(viewId)));
        return found.get();
    }

    private void awaitTextContains(ActivityScenario<MainActivity> scenario, int viewId,
                                   String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        String current = "";
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicReference<String> value = new AtomicReference<>("");
            scenario.onActivity(activity -> {
                TextView view = activity.findViewById(viewId);
                value.set(view == null || view.getText() == null
                        ? "" : view.getText().toString());
            });
            current = value.get();
            if (current.contains(expected)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("expected \"" + expected + "\" in \"" + current + "\"",
                current.contains(expected));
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

    private void navigateUp(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                ((NavHostFragment) fragment).getNavController().navigateUp();
            }
        });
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
