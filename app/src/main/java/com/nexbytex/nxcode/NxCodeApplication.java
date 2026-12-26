package com.nexbytex.nxcode;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiDiagnostics;
import com.nexbytex.nxcode.ai.AiExecutor;
import com.nexbytex.nxcode.ai.AiProviderRegistry;
import com.nexbytex.nxcode.ai.credentials.AiCredentialStore;
import com.nexbytex.nxcode.ai.credentials.KeystoreAiCredentialStore;
import com.nexbytex.nxcode.ai.http.HttpsUrlConnectionTransport;
import com.nexbytex.nxcode.ai.http.HttpTransport;
import com.nexbytex.nxcode.ai.local.LiteRtLmRuntime;
import com.nexbytex.nxcode.ai.local.LocalAiDeviceProfile;
import com.nexbytex.nxcode.ai.local.LocalAiModelManager;
import com.nexbytex.nxcode.ai.local.LocalModelPreferences;
import com.nexbytex.nxcode.ai.remote.AndroidAiNetworkStatus;
import com.nexbytex.nxcode.ai.remote.GeminiProvider;
import com.nexbytex.nxcode.ai.remote.OpenAiProvider;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.RoomWorkspaceRepository;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.data.WorkspaceRepository;
import com.nexbytex.nxcode.data.db.WorkspaceDatabase;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.plugin.BuiltinPluginCatalog;
import com.nexbytex.nxcode.data.plugin.DeclaredExtensionRuntime;
import com.nexbytex.nxcode.data.plugin.ExtensionContribution;
import com.nexbytex.nxcode.data.plugin.ExtensionPoint;
import com.nexbytex.nxcode.data.plugin.ExtensionRegistry;
import com.nexbytex.nxcode.data.plugin.PluginContributionSource;
import com.nexbytex.nxcode.data.plugin.PluginManager;
import com.nexbytex.nxcode.data.plugin.PluginRegistry;
import com.nexbytex.nxcode.data.plugin.PluginStorage;
import com.nexbytex.nxcode.data.storage.SafWorkspaceStorage;
import com.nexbytex.nxcode.data.storage.StoragePrefs;
import com.nexbytex.nxcode.data.storage.StorageRootSource;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;
import com.nexbytex.nxcode.data.workspace.PluginIdentityResolver;
import com.nexbytex.nxcode.data.workspace.SystemTimeSource;
import com.nexbytex.nxcode.data.workspace.UuidWorkspaceIdGenerator;
import com.nexbytex.nxcode.data.workspace.WorkspaceManager;
import com.nexbytex.nxcode.notifications.AiNotifications;
import com.nexbytex.nxcode.terminal.DefaultTerminalPermissionPolicy;
import com.nexbytex.nxcode.terminal.LocalShellExecutor;
import com.nexbytex.nxcode.terminal.TerminalService;
import com.nexbytex.nxcode.terminal.TerminalTextProvider;
import com.nexbytex.nxcode.terminal.TerminalWorkspaceSync;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class NxCodeApplication extends Application {

    private static final AtomicInteger WORKER_COUNTER = new AtomicInteger(1);

    private WorkspaceRepository workspaceRepository;
    private WorkspaceManager workspaceManager;
    private WorkspaceStorage workspaceStorage;
    private TerminalService terminalService;
    private PluginManager pluginManager;
    private AiProviderRegistry aiProviderRegistry;
    private AiExecutor aiExecutor;
    private LocalAiModelManager localAiModelManager;
    private AiCredentialStore aiCredentialStore;
    private AiNotifications aiNotifications;
    /** Activities between onStart and onStop; main-thread only. */
    private int startedActivities;

    @Override
    public void onCreate() {
        super.onCreate();
        // A finishing AI request must only notify when its panel is not on screen,
        // which needs a reliable foreground signal for the whole process.
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                startedActivities++;
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                startedActivities = Math.max(0, startedActivities - 1);
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, Bundle state) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity,
                                                    @NonNull Bundle state) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });
        // Sanitized AI failure lines (provider, stage, HTTP status, category,
        // exception class). The sink is intentionally incapable of receiving
        // prompts, response bodies or credentials.
        AiDiagnostics.setSink(line -> Log.i("NX-AI", line));
        ThemePrefs.apply(this);
        // Plugin identity is resolved during workspace creation, so the plugin registry
        // must be ready before the workspace manager.
        pluginManager = createPluginManager();
        workspaceManager = createWorkspaceManager();
        terminalService = createTerminalService();
        // No model weights ship with NX Code: the local provider is registered only
        // after the user explicitly imports a .litertlm file. Remote providers are
        // always registered; they report themselves unavailable until an API key is
        // stored and a network is present.
        aiProviderRegistry = new AiProviderRegistry();
        aiCredentialStore = new KeystoreAiCredentialStore(this);
        HttpTransport aiHttpTransport = new HttpsUrlConnectionTransport();
        AndroidAiNetworkStatus aiNetworkStatus = new AndroidAiNetworkStatus(this);
        aiProviderRegistry.register(
                new OpenAiProvider(aiCredentialStore, aiHttpTransport, aiNetworkStatus));
        aiProviderRegistry.register(
                new GeminiProvider(aiCredentialStore, aiHttpTransport, aiNetworkStatus));
        Executor aiCallbacks = runnable ->
                new Handler(Looper.getMainLooper()).post(runnable);
        aiExecutor = new AiExecutor(aiProviderRegistry, null, aiCallbacks);
        localAiModelManager = new LocalAiModelManager(
                new File(getFilesDir(), "models"),
                LocalModelPreferences.persistent(this),
                aiProviderRegistry,
                LocalAiDeviceProfile.forContext(this),
                LiteRtLmRuntime::new,
                // One numeric/enum line per local request: no prompt text,
                // generated text, file names or model bytes by construction.
                metrics -> Log.i("NX-AI-PERF", metrics.toString()));
        aiNotifications = new AiNotifications(this, AppSettings.persisted(this));
    }

    @NonNull
    private WorkspaceManager createWorkspaceManager() {
        WorkspaceDatabase database = WorkspaceDatabase.getInstance(this);
        workspaceRepository = new RoomWorkspaceRepository(database);
        workspaceStorage = new SafWorkspaceStorage(this);
        StorageRootSource rootSource = () -> StoragePrefs.getStorageTree(this);
        Executor workExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable,
                    "workspace-registry-" + WORKER_COUNTER.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        Executor mainExecutor = runnable ->
                new Handler(Looper.getMainLooper()).post(runnable);
        WorkspaceManager manager = new WorkspaceManager(
                workspaceRepository, workspaceStorage, rootSource, workExecutor, mainExecutor,
                new SystemTimeSource(), new UuidWorkspaceIdGenerator(),
                createPluginIdentityResolver());
        // Startup reconciliation: registry statuses are refreshed off the main thread.
        if (AppSettings.persisted(this).validateWorkspacesOnStartup()) {
            manager.reconcile();
        }
        return manager;
    }

    @NonNull
    private TerminalService createTerminalService() {
        TerminalTextProvider texts = new TerminalTextProvider(
                getString(R.string.terminal_banner_title),
                getString(R.string.terminal_banner_cwd),
                getString(R.string.terminal_line_exit),
                getString(R.string.terminal_line_interrupted),
                getString(R.string.terminal_start_failed),
                getString(R.string.terminal_already_running),
                getString(R.string.terminal_blocked),
                getString(R.string.terminal_shell_start_failed));
        DefaultTerminalPermissionPolicy policy = new DefaultTerminalPermissionPolicy(
                getString(R.string.terminal_blocked_agent_default));
        File terminalRoot = new File(getFilesDir(), "terminal");
        TerminalWorkspaceSync workspaceSync = new TerminalWorkspaceSync(
                workspaceStorage,
                terminalRoot,
                workspaceId -> {
                    WorkspaceRecord record = workspaceRepository.getById(workspaceId);
                    return record == null ? null : record.getRootUri();
                });
        return new TerminalService(
                terminalRoot,
                new LocalShellExecutor(),
                policy,
                texts,
                // All terminal emulation (append/resize) must run on the main
                // thread so the renderer never sees a half-resized buffer.
                runnable -> new android.os.Handler(android.os.Looper.getMainLooper())
                        .post(runnable),
                workspaceSync);
    }

    @NonNull
    private PluginManager createPluginManager() {
        PluginStorage.MetadataStore metadataStore = new PluginStorage.MetadataStore() {
            @Nullable
            @Override
            public String loadMetadata() {
                return prefs().getString("records", null);
            }

            @Override
            public void saveMetadata(@NonNull String data) {
                // Synchronous commit: an uninstall must never resurrect after a process
                // kill that races an in-flight apply().
                prefs().edit().putString("records", data).commit();
            }

            private SharedPreferences prefs() {
                return getSharedPreferences("nx_plugin_prefs", MODE_PRIVATE);
            }
        };
        PluginStorage storage = new PluginStorage(metadataStore,
                new File(getFilesDir(), "plugins"));
        PluginRegistry registry = new PluginRegistry(storage);
        ExtensionRegistry extensions = new ExtensionRegistry(pluginId -> {
            PluginRecord record = pluginId == null ? null : registry.find(pluginId);
            return record != null && record.isEnabled();
        });
        BuiltinPluginCatalog.Text text = new BuiltinPluginCatalog.Text() {
            @NonNull
            @Override
            public String name(@NonNull String pluginId) {
                switch (pluginId) {
                    case BuiltinPluginCatalog.ID_BLANK:
                        return getString(R.string.plugin_blank);
                    case BuiltinPluginCatalog.ID_WEBSITE:
                        return getString(R.string.plugin_website_type);
                    case BuiltinPluginCatalog.ID_ANDROID:
                        return getString(R.string.plugin_android);
                    case BuiltinPluginCatalog.ID_NODEJS:
                        return getString(R.string.plugin_node);
                    case BuiltinPluginCatalog.ID_PYTHON:
                        return getString(R.string.plugin_python);
                    case BuiltinPluginCatalog.ID_THEMES:
                        return getString(R.string.plugin_nx_themes);
                    default:
                        return pluginId;
                }
            }

            @NonNull
            @Override
            public String description(@NonNull String pluginId) {
                switch (pluginId) {
                    case BuiltinPluginCatalog.ID_BLANK:
                        return getString(R.string.plugin_blank_sub);
                    case BuiltinPluginCatalog.ID_WEBSITE:
                        return getString(R.string.plugin_website_type_sub);
                    case BuiltinPluginCatalog.ID_ANDROID:
                        return getString(R.string.plugin_android_sub);
                    case BuiltinPluginCatalog.ID_NODEJS:
                        return getString(R.string.plugin_node_sub);
                    case BuiltinPluginCatalog.ID_PYTHON:
                        return getString(R.string.plugin_python_sub);
                    case BuiltinPluginCatalog.ID_THEMES:
                        return getString(R.string.plugin_nx_themes_sub);
                    default:
                        return "";
                }
            }
        };
        SystemTimeSource timeSource = new SystemTimeSource();
        List<PluginRecord> templates = BuiltinPluginCatalog.records(text, timeSource.now());
        Map<String, List<ExtensionContribution>> declared =
                BuiltinPluginCatalog.contributions();
        DeclaredExtensionRuntime runtime = new DeclaredExtensionRuntime(extensions,
                new PluginContributionSource(declared, storage));
        PluginManager manager = new PluginManager(registry, storage, extensions, runtime,
                templates, timeSource);
        // Startup restore: re-registers extensions for every enabled plugin.
        manager.init();
        return manager;
    }

    /**
     * Workspace project types are provided by enabled projectType contributions; built-in
     * types fall back to their core plugin ids inside {@link WorkspaceManager}.
     */
    @NonNull
    private PluginIdentityResolver createPluginIdentityResolver() {
        return type -> {
            for (ExtensionContribution contribution :
                    pluginManager.getExtensionRegistry().getEnabled(ExtensionPoint.PROJECT_TYPE)) {
                if (type.equals(contribution.getData().get("type"))) {
                    PluginRecord provider = pluginManager.find(contribution.getPluginId());
                    if (provider != null) {
                        return new PluginIdentityResolver.PluginIdentity(
                                provider.getId(), provider.getVersion());
                    }
                }
            }
            return null;
        };
    }

    @Override
    public void onTerminate() {
        if (localAiModelManager != null) {
            localAiModelManager.shutdown();
        }
        if (aiExecutor != null) {
            aiExecutor.shutdown();
        }
        terminalService.shutdown();
        super.onTerminate();
    }

    /**
     * {@link #onTerminate()} never runs on production devices, so without this hook the
     * terminal cleanup path would be unreachable and shell processes would never be
     * reaped explicitly. At {@code TRIM_MEMORY_COMPLETE} the system is about to reclaim
     * the process: shut the shells down there, while normal backgrounding keeps running
     * sessions alive.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            terminalService.shutdown();
        }
    }

    @NonNull
    public WorkspaceRepository getWorkspaceRepository() {
        return workspaceRepository;
    }

    @NonNull
    public WorkspaceManager getWorkspaceManager() {
        return workspaceManager;
    }

    @NonNull
    public WorkspaceStorage getWorkspaceStorage() {
        return workspaceStorage;
    }

    @NonNull
    public TerminalService getTerminalService() {
        return terminalService;
    }

    @NonNull
    public PluginManager getPluginManager() {
        return pluginManager;
    }

    /** Registered providers; empty until the user imports a local model. */
    @NonNull
    public AiProviderRegistry getAiProviderRegistry() {
        return aiProviderRegistry;
    }

    /** App-wide execution path for chat requests. */
    @NonNull
    public AiExecutor getAiExecutor() {
        return aiExecutor;
    }

    /** Explicit-import owner for the on-device model and its provider. */
    @NonNull
    public LocalAiModelManager getLocalAiModelManager() {
        return localAiModelManager;
    }

    @NonNull
    public AiCredentialStore getAiCredentialStore() {
        return aiCredentialStore;
    }

    /** The app's only notification producer, backed by real AI turn events. */
    @NonNull
    public AiNotifications getAiNotifications() {
        return aiNotifications;
    }

    public boolean isInForeground() {
        return startedActivities > 0;
    }
}
