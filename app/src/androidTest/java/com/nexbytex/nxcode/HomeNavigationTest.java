package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.LaunchPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class HomeNavigationTest {

    @Test
    public void mainActivityLaunchesHomeForReturningUser() {
        LaunchPrefs.setSetupCompleted(
                ApplicationProvider.getApplicationContext(), true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<Fragment> navHost = new AtomicReference<>();
            AtomicInteger destinationId = new AtomicInteger(-1);
            scenario.onActivity(activity -> {
                Fragment fragment = activity.getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
                navHost.set(fragment);
                if (fragment instanceof NavHostFragment) {
                    NavController controller = ((NavHostFragment) fragment).getNavController();
                    if (controller.getCurrentDestination() != null) {
                        destinationId.set(controller.getCurrentDestination().getId());
                    }
                }
            });
            assertNotNull(navHost.get());
            assertTrue(navHost.get() instanceof NavHostFragment);
            assertEquals(R.id.homeFragment, destinationId.get());
        }
    }
}
