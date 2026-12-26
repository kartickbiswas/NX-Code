package com.nexbytex.nxcode;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.NavGraph;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.data.LaunchRouter;
import com.nexbytex.nxcode.data.workspace.WorkspaceResumeDecider;
import com.nexbytex.nxcode.notifications.AiNotifications;
import com.nexbytex.nxcode.ui.common.AppearanceTheme;
import com.nexbytex.nxcode.ui.home.WorkspaceResumeViewModel;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;
import com.nexbytex.nxcode.ui.splash.BrandedSplash;

public class MainActivity extends AppCompatActivity {

    private static final int[] TOP_LEVEL_DESTINATIONS = {
            R.id.homeFragment,
            R.id.projectsFragment,
            R.id.pluginsFragment,
            R.id.globalSettingsFragment
    };

    private View bottomNav;
    private NavController navController;
    private boolean resumeHandled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        AppearanceTheme.apply(this);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        BrandedSplash.attachIfColdStart(this, savedInstanceState);

        View navHost = findViewById(R.id.nav_host_fragment);
        bottomNav = findViewById(R.id.bottom_nav_shell);

        ViewCompat.setOnApplyWindowInsetsListener(navHost, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            return insets;
        });
        int navPaddingLeft = bottomNav.getPaddingLeft();
        int navPaddingTop = bottomNav.getPaddingTop();
        int navPaddingRight = bottomNav.getPaddingRight();
        int navPaddingBottom = bottomNav.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(bottomNav, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(navPaddingLeft + systemBars.left, navPaddingTop,
                    navPaddingRight + systemBars.right, navPaddingBottom + systemBars.bottom);
            return insets;
        });

        NavHostFragment navHostFragment = (NavHostFragment)
                getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        navController = navHostFragment.getNavController();

        int startDestination = resolveStartDestination();
        if (savedInstanceState == null) {
            applyStartDestination(startDestination);
        }

        setupBottomNav();
        NavDestination current = navController.getCurrentDestination();
        applyDestination(current == null ? startDestination : current.getId());

        navController.addOnDestinationChangedListener(
                (controller, destination, args) -> applyDestination(destination.getId()));

        if (savedInstanceState == null && openAiFromIntent(getIntent())) {
            resumeHandled = true;
        } else if (savedInstanceState == null && startDestination == R.id.homeFragment) {
            maybeResumeWorkspace();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (openAiFromIntent(intent)) {
            resumeHandled = true;
        }
    }

    /**
     * Opens the AI panel of the last workspace when the app was launched from an AI
     * notification. Returns false for every other launch so normal startup is untouched.
     */
    private boolean openAiFromIntent(@Nullable Intent intent) {
        if (intent == null || !AiNotifications.ACTION_OPEN_AI.equals(intent.getAction())) {
            return false;
        }
        // The action is left on the intent: onCreate only routes on a fresh launch and
        // onNewIntent only fires for genuinely new intents, so it cannot replay.
        AiNotifications.cancel(this);

        String lastWorkspaceId = LaunchPrefs.getLastWorkspaceId(this);
        if (!LaunchPrefs.isSetupCompleted(this) || lastWorkspaceId.isEmpty()) {
            return false;
        }

        NavDestination current = navController.getCurrentDestination();
        IdeWorkspaceFragment openIde = openIdeWorkspace();
        if (current != null && current.getId() == R.id.ideWorkspaceFragment && openIde != null) {
            // Already inside a workspace: only the panel has to switch.
            openIde.openTool(IdeWorkspaceFragment.TAG_AI);
            return true;
        }

        Bundle args = new Bundle();
        args.putString(NavArgs.WORKSPACE_ID, lastWorkspaceId);
        args.putString(NavArgs.INITIAL_TOOL, IdeWorkspaceFragment.TAG_AI);
        navController.navigate(R.id.ideWorkspaceFragment, args);
        return true;
    }

    @Nullable
    private IdeWorkspaceFragment openIdeWorkspace() {
        NavHostFragment navHost = (NavHostFragment)
                getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        if (navHost == null) {
            return null;
        }
        Fragment primary = navHost.getChildFragmentManager().getPrimaryNavigationFragment();
        return primary instanceof IdeWorkspaceFragment ? (IdeWorkspaceFragment) primary : null;
    }

    /**
     * Reopens the last workspace on a cold launch when it is still registered and its
     * folder is accessible. Any other state stays on Home; the workspace list already
     * shows why it cannot be opened.
     */
    private void maybeResumeWorkspace() {
        String lastWorkspaceId = LaunchPrefs.getLastWorkspaceId(this);
        boolean rememberLast = AppSettings.persisted(this).rememberLastWorkspace();
        if (!WorkspaceResumeDecider.shouldCheck(rememberLast, lastWorkspaceId)) {
            return;
        }
        WorkspaceResumeViewModel viewModel =
                new ViewModelProvider(this).get(WorkspaceResumeViewModel.class);
        viewModel.getDecision().observe(this, decision -> {
            if (decision == null || resumeHandled
                    || decision.getAction() != WorkspaceResumeDecider.Action.RESUME) {
                return;
            }
            NavDestination current = navController.getCurrentDestination();
            if (current == null || current.getId() != R.id.homeFragment) {
                // The user already moved on; never yank them into a project.
                return;
            }
            resumeHandled = true;
            Bundle args = new Bundle();
            args.putString(NavArgs.WORKSPACE_ID, decision.getWorkspaceId());
            navController.navigate(R.id.ideWorkspaceFragment, args);
        });
        viewModel.checkOnce(lastWorkspaceId);
    }

    private int resolveStartDestination() {
        boolean completed = LaunchPrefs.isSetupCompleted(this);
        LaunchRouter.Destination destination = LaunchRouter.route(completed);
        return destination == LaunchRouter.Destination.HOME
                ? R.id.homeFragment
                : R.id.storageSetupFragment;
    }

    private void applyStartDestination(int startDestination) {
        NavGraph graph = navController.getGraph();
        if (graph == null) {
            return;
        }
        graph.setStartDestination(startDestination);
        NavDestination current = navController.getCurrentDestination();
        if (current != null && current.getId() != startDestination) {
            navController.navigate(startDestination, null, new NavOptions.Builder()
                    .setPopUpTo(graph.getId(), true)
                    .build());
        }
    }

    private void setupBottomNav() {
        findViewById(R.id.nav_home).setOnClickListener(v -> navigateTopLevel(R.id.homeFragment));
        findViewById(R.id.nav_projects)
                .setOnClickListener(v -> navigateTopLevel(R.id.projectsFragment));
        findViewById(R.id.nav_plugins)
                .setOnClickListener(v -> navigateTopLevel(R.id.pluginsFragment));
        findViewById(R.id.nav_settings)
                .setOnClickListener(v -> navigateTopLevel(R.id.globalSettingsFragment));
    }

    private void navigateTopLevel(int destinationId) {
        NavOptions options = new NavOptions.Builder()
                .setPopUpTo(R.id.homeFragment, false)
                .setLaunchSingleTop(true)
                .build();
        navController.navigate(destinationId, null, options);
    }

    private void applyDestination(int destinationId) {
        boolean topLevel = isTopLevel(destinationId);
        bottomNav.setVisibility(topLevel ? View.VISIBLE : View.GONE);
        setSelected(findViewById(R.id.nav_home), destinationId == R.id.homeFragment);
        setSelected(findViewById(R.id.nav_projects),
                destinationId == R.id.projectsFragment);
        setSelected(findViewById(R.id.nav_plugins), destinationId == R.id.pluginsFragment);
        setSelected(findViewById(R.id.nav_settings),
                destinationId == R.id.globalSettingsFragment);
    }

    private static boolean isTopLevel(int destinationId) {
        for (int id : TOP_LEVEL_DESTINATIONS) {
            if (id == destinationId) {
                return true;
            }
        }
        return false;
    }

    private static void setSelected(@NonNull View item, boolean selected) {
        item.setSelected(selected);
        if (item instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) item;
            for (int i = 0; i < group.getChildCount(); i++) {
                setSelected(group.getChildAt(i), selected);
            }
        }
    }
}
