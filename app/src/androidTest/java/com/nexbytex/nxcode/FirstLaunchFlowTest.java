package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.storage.StoragePrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class FirstLaunchFlowTest {

    private static final long TIMEOUT_MS = 5000L;

    @Test
    public void firstLaunchOpensStorageSetup() {
        setSetupCompleted(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.storageSetupFragment);
            assertFalse(LaunchPrefs.isSetupCompleted(context()));
        }
    }

    @Test
    public void storageSetupHasNothingBehindItOnFirstLaunch() {
        setSetupCompleted(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.storageSetupFragment);
            assertBackExits(scenario);
        }
    }

    @Test
    public void continueWithoutSelectedFolderStaysOnStorageSetup() {
        setSetupCompleted(false);
        StoragePrefs.clearStorageTree(context());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.storageSetupFragment);
            click(scenario, R.id.storage_continue);
            SystemClock.sleep(700);
            assertEquals(R.id.storageSetupFragment, destinationOf(scenario));
            assertFalse(LaunchPrefs.isSetupCompleted(context()));
        }
    }

    @Test
    public void secondLaunchOpensHomeDirectly() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            awaitDestination(scenario, R.id.homeFragment);
        }
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
    }

    private void click(ActivityScenario<MainActivity> scenario, int viewId) {
        scenario.onActivity(activity -> {
            View view = activity.findViewById(viewId);
            view.performClick();
        });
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

    private void assertBackExits(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (scenario.getState() == Lifecycle.State.DESTROYED) {
                return;
            }
            SystemClock.sleep(100);
        }
        fail("Back did not exit the activity; a previous first-launch destination is still on the stack.");
    }
}
