package com.nexbytex.nxcode.ui.home;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.MainActivity;
import com.nexbytex.nxcode.NxCodeApplication;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.WorkspaceSeed;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.ui.common.WorkspaceActions;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Recovery UI for non-READY workspaces: status-specific actions, cancelling a recovery does
 * not change anything, registry removal is separate from file deletion, and retry preserves
 * identity and settings. Probe records are temporary and removed after each test.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceRecoveryUiTest {

    private static final long TIMEOUT_MS = 10_000L;
    private static final long NOW = 1_700_000_000_000L;

    private Context context;
    private WorkspaceRepository repository;
    private final List<String> probeIds = new ArrayList<>();
    private int nextNumber;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        repository = ((NxCodeApplication) context).getWorkspaceRepository();
        LaunchPrefs.setSetupCompleted(context, true);
        WorkspaceSeed.ensureSeeded(context);
        nextNumber = repository.getMaxNumber() + 100;
    }

    @After
    public void tearDown() {
        for (String id : probeIds) {
            repository.delete(id);
        }
        probeIds.clear();
    }

    @Test
    public void missingRecoveryDialogOffersLocateAndRetryAndCancelChangesNothing() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.MISSING,
                "content://nx.test/step10-missing");
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            openRow(scenario, record);

            onView(withText(dialogTitle(R.string.status_missing, record.getName())))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.recovery_missing_message))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_locate_folder)).check(matches(isDisplayed()));
            onView(withText(R.string.recovery_retry_action)).check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).perform(click());

            assertEquals(R.id.homeFragment, destinationOf(scenario));
            assertEquals("cancelling recovery must not modify the record",
                    record, repository.getById(record.getId()));
            assertNotNull("a missing workspace stays listed",
                    awaitRow(scenario, record.getName()));
        }
    }

    @Test
    public void retryRecoveryRevalidatesWithoutChangingIdentityOrSettings() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.UNVERIFIED,
                "content://nx.test/step10-unverified");
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            openRow(scenario, record);

            onView(withText(dialogTitle(R.string.status_unverified, record.getName())))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.recovery_retry_action)).perform(click());

            WorkspaceRecord revalidated = awaitStatus(record.getId(),
                    WorkspaceStatus.RECOVERABLE);
            assertNotNull(revalidated);
            assertEquals(record.getId(), revalidated.getId());
            assertEquals(record.getNumber(), revalidated.getNumber());
            assertEquals(record.getName(), revalidated.getName());
            assertEquals(record.getDescription(), revalidated.getDescription());
            assertEquals(record.getType(), revalidated.getType());
            assertEquals(record.getRootUri(), revalidated.getRootUri());
            assertEquals(record.getConfiguration(), revalidated.getConfiguration());
            assertEquals(record.getSettings(), revalidated.getSettings());
            assertEquals(record.getPluginId(), revalidated.getPluginId());
            assertEquals(record.getCreatedAt(), revalidated.getCreatedAt());
        }
    }

    @Test
    public void invalidRecoveryRepairIsConfirmedAndCancelKeepsMetadata() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.INVALID,
                "content://nx.test/step10-invalid");
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            openRow(scenario, record);

            onView(withText(dialogTitle(R.string.status_invalid, record.getName())))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.menu_repair_metadata)).perform(click());
            onView(withText(R.string.recovery_repair_title))
                    .check(matches(isDisplayed()));
            onView(withText(context.getString(R.string.recovery_repair_message,
                    record.getName()))).check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).perform(click());

            assertEquals("cancelling repair must not touch the record",
                    record, repository.getById(record.getId()));
        }
    }

    @Test
    public void readyRegistryOnlyWorkspaceOffersRemovalButNoFileDeletion() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.READY, null);
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, record);

            onView(withText(R.string.menu_remove_record)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_delete)).check(doesNotExist());
            onView(withText(R.string.menu_remove_record)).perform(click());
            onView(withText(context.getString(R.string.confirm_remove_title,
                    record.getName()))).check(matches(isDisplayed()));
            onView(withText(R.string.confirm_remove_message))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.confirm_remove_action))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).perform(click());
            assertEquals(record, repository.getById(record.getId()));

            openMenu(scenario, record);
            onView(withText(R.string.menu_remove_record)).perform(click());
            onView(withText(R.string.confirm_remove_action)).perform(click());
            assertNull("confirming removal drops only the registry record",
                    awaitRemoved(record.getId()));
        }
    }

    @Test
    public void readyWorkspaceSeparatesFileDeletionAndCancelKeepsRecord() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.READY,
                "content://nx.test/step10-ready-root");
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, record);

            onView(withText(R.string.menu_remove_record)).check(matches(isDisplayed()));
            onView(withText(R.string.menu_delete)).perform(click());
            onView(withText(context.getString(R.string.confirm_delete_title,
                    record.getName()))).check(matches(isDisplayed()));
            onView(withText(containsString(context.getString(R.string.confirm_delete_message))))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.confirm_cancel)).perform(click());

            assertEquals("cancelling file deletion must keep the record",
                    record, repository.getById(record.getId()));
        }
    }

    @Test
    public void cancellingTheFolderPickerReportsNoChangeAndKeepsRecord() {
        WorkspaceRecord record = insertProbe(WorkspaceStatus.RECOVERABLE,
                "content://nx.test/step10-recoverable");
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            awaitRows(scenario);
            Fragment host = fragmentOf(scenario);
            assertNotNull(host);
            scenario.onActivity(activity ->
                    WorkspaceActions.onFolderPicked(host, record, null));

            assertEquals(record, repository.getById(record.getId()));
            assertEquals(R.id.homeFragment, destinationOf(scenario));
            assertNotNull(awaitRow(scenario, record.getName()));
        }
    }

    // ------------------------------------------------------------------- helpers

    @NonNull
    private WorkspaceRecord insertProbe(@NonNull WorkspaceStatus status, String rootUri) {
        String id = "ws-step10-recovery-" + UUID.randomUUID();
        String name = "Recovery Probe " + UUID.randomUUID();
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("entry", "index.html");
        configuration.put("plugin.unknown", "kept");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");
        WorkspaceRecord record = new WorkspaceRecord(nextNumber++, id, name,
                "Kept description", WorkspaceRecord.TYPE_WEBSITE, rootUri,
                NOW, NOW, System.currentTimeMillis() + 60_000L, NOW, configuration, settings,
                "builtin.website", "1.0.0", status);
        repository.insert(record);
        probeIds.add(id);
        return record;
    }

    @NonNull
    private String dialogTitle(int statusRes, @NonNull String name) {
        return context.getString(R.string.recovery_dialog_title,
                context.getString(statusRes), name);
    }

    private void openRow(@NonNull ActivityScenario<MainActivity> scenario,
                         @NonNull WorkspaceRecord record) {
        awaitRows(scenario);
        View row = awaitRow(scenario, record.getName());
        assertNotNull("row missing for " + record.getName(), row);
        // Espresso injects the tap only after the window has focus, so a row click that
        // opens a dialog is not racing the activity's window transition.
        onView(allOf(withId(R.id.row_name), withText(record.getName()))).perform(click());
    }

    private void openMenu(@NonNull ActivityScenario<MainActivity> scenario,
                          @NonNull WorkspaceRecord record) {
        awaitRows(scenario);
        View row = awaitRow(scenario, record.getName());
        assertNotNull("row missing for " + record.getName(), row);
        // The overflow menu is opened through the production button so the exact same
        // visibility rules as a user tap are exercised.
        onView(withContentDescription(context.getString(
                R.string.row_actions_cd, record.getName()))).perform(click());
    }

    private View awaitRow(@NonNull ActivityScenario<MainActivity> scenario,
                          @NonNull String name) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicReference<View> found = new AtomicReference<>();
            scenario.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.home_list);
                if (list == null) {
                    return;
                }
                for (int i = 0; i < list.getChildCount(); i++) {
                    View child = list.getChildAt(i);
                    TextView title = child.findViewById(R.id.row_name);
                    if (title != null && name.contentEquals(title.getText())) {
                        found.set(child);
                        return;
                    }
                }
            });
            if (found.get() != null) {
                return found.get();
            }
            SystemClock.sleep(100);
        }
        return null;
    }

    private WorkspaceRecord awaitStatus(@NonNull String id,
                                        @NonNull WorkspaceStatus status) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            WorkspaceRecord record = repository.getById(id);
            if (record != null && record.getStatus() == status) {
                return record;
            }
            SystemClock.sleep(100);
        }
        return repository.getById(id);
    }

    private WorkspaceRecord awaitRemoved(@NonNull String id) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            WorkspaceRecord record = repository.getById(id);
            if (record == null) {
                return null;
            }
            SystemClock.sleep(100);
        }
        return repository.getById(id);
    }

    private void awaitRows(@NonNull ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicReference<View> list = new AtomicReference<>();
            scenario.onActivity(activity -> list.set(activity.findViewById(R.id.home_list)));
            if (list.get() != null) {
                return;
            }
            SystemClock.sleep(100);
        }
        fail("home list never appeared");
    }

    private Fragment fragmentOf(@NonNull ActivityScenario<MainActivity> scenario) {
        AtomicReference<Fragment> fragment = new AtomicReference<>();
        scenario.onActivity(activity -> fragment.set(
                activity.getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment)));
        return fragment.get();
    }

    private int destinationOf(@NonNull ActivityScenario<MainActivity> scenario) {
        java.util.concurrent.atomic.AtomicInteger id =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof androidx.navigation.fragment.NavHostFragment) {
                androidx.navigation.NavController controller =
                        ((androidx.navigation.fragment.NavHostFragment) fragment)
                                .getNavController();
                if (controller.getCurrentDestination() != null) {
                    id.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return id.get();
    }
}
