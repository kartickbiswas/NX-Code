package com.nexbytex.nxcode.ui.home;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.clearText;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeText;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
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
import com.nexbytex.nxcode.ui.common.WorkspaceStatusInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Home row presentation for every lifecycle status: the label in the meta line, the
 * one-line recovery hint, and the hint color. Each probe record is temporary and is
 * removed from the registry after the test.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceRowStatusTest {

    private static final long TIMEOUT_MS = 10_000L;

    private static final WorkspaceStatus[] STATUSES = {
            WorkspaceStatus.READY,
            WorkspaceStatus.MISSING,
            WorkspaceStatus.OFFLINE,
            WorkspaceStatus.RECOVERABLE,
            WorkspaceStatus.UNVERIFIED,
            WorkspaceStatus.INVALID,
            WorkspaceStatus.STORAGE_UNAVAILABLE,
            WorkspaceStatus.NEEDS_ATTENTION
    };

    private Context context;
    private WorkspaceRepository repository;
    private final List<String> probeIds = new ArrayList<>();
    private int nextNumber = 9_000;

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
    public void everyStatusShowsItsLabelAndRecoveryHint() {
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            for (WorkspaceStatus status : STATUSES) {
                WorkspaceRecord record = insertProbe(status);
                filterTo(scenario, record.getName());
                View row = awaitRow(scenario, record.getName());
                assertNotNull("row missing for " + status, row);

                TextView meta = row.findViewById(R.id.row_meta);
                String label = context.getString(WorkspaceStatusInfo.labelRes(status));
                assertTrue("meta must name the status " + status,
                        meta.getText().toString().contains(label));

                TextView hint = row.findViewById(R.id.row_status_hint);
                int expectedHint = WorkspaceStatusInfo.hintRes(status);
                if (expectedHint == 0) {
                    assertEquals("READY rows need no hint", View.GONE, hint.getVisibility());
                } else {
                    assertEquals("hint must be visible for " + status,
                            View.VISIBLE, hint.getVisibility());
                    assertEquals(context.getString(expectedHint), hint.getText().toString());
                    assertEquals("hint color for " + status,
                            ContextCompat.getColor(context,
                                    WorkspaceStatusInfo.colorRes(status)),
                            hint.getCurrentTextColor());
                }
            }
        }
    }

    @NonNull
    private WorkspaceRecord insertProbe(@NonNull WorkspaceStatus status) {
        String id = "ws-step10-status-" + UUID.randomUUID();
        String name = "Status Probe " + status.name() + " " + UUID.randomUUID();
        WorkspaceRecord record = new WorkspaceRecord(nextNumber++, id, name, null,
                WorkspaceRecord.TYPE_WEBSITE, 1_700_000_000_000L,
                1_700_000_000_000L, 0L, status);
        repository.insert(record);
        probeIds.add(id);
        return record;
    }

    private void filterTo(@NonNull ActivityScenario<MainActivity> scenario,
                          @NonNull String name) {
        onView(withId(R.id.home_search_input))
                .perform(click(), clearText(), typeText(name));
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
}
