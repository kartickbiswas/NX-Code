package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.storage.FakeWorkspaceStorage;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Full plugin lifecycle: startup restore, install, enable/disable, uninstall,
 * permissions, integrity, persistence and failure isolation.
 */
public class PluginManagerTest {

    private static final BuiltinPluginCatalog.Text TEXT = new BuiltinPluginCatalog.Text() {
        @Override
        public String name(String pluginId) {
            return "Name " + pluginId;
        }

        @Override
        public String description(String pluginId) {
            return "Desc " + pluginId;
        }
    };

    private static final String COMMUNITY_MANIFEST = "{"
            + "\"id\":\"com.example.tool\","
            + "\"name\":\"Example Tool\","
            + "\"description\":\"Tools\","
            + "\"version\":\"2.1.0\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"permissions\":[\"workspace.read\"]"
            + "}";

    private static final String PROJECT_TYPE_ID = "com.example.projecttype";

    private static final String PROJECT_TYPE_MANIFEST = "{"
            + "\"id\":\"" + PROJECT_TYPE_ID + "\","
            + "\"name\":\"Formatter Type\","
            + "\"version\":\"1.0.0\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"extensions\":[{\"point\":\"projectType\",\"id\":\"formatterType\","
            + "\"data\":{\"type\":\"formatter\",\"label\":\"Formatter Project\"}}]"
            + "}";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AtomicReference<String> metadata = new AtomicReference<>();
    private final AtomicBoolean failMetadataSave = new AtomicBoolean(false);
    private final AtomicLong now = new AtomicLong(1000L);
    private final Map<String, List<ExtensionContribution>> declared = new HashMap<>();
    private final Set<String> failingSources = new HashSet<>();

    private PluginStorage storage;
    private PluginRegistry registry;
    private ExtensionRegistry extensions;
    private PluginManager manager;

    @Before
    public void setUp() {
        metadata.set(null);
        failMetadataSave.set(false);
        now.set(1000L);
        declared.clear();
        failingSources.clear();
        // Production wiring: declared built-in contributions come from the catalog.
        declared.putAll(BuiltinPluginCatalog.contributions());
        storage = new PluginStorage(new PluginStorage.MetadataStore() {
            @Override
            public String loadMetadata() {
                return metadata.get();
            }

            @Override
            public void saveMetadata(String data) {
                if (failMetadataSave.get()) {
                    throw new IllegalStateException("metadata store offline");
                }
                metadata.set(data);
            }
        }, temporaryFolder.getRoot());
        registry = new PluginRegistry(storage);
        extensions = new ExtensionRegistry(pluginId -> {
            PluginRecord record = pluginId == null ? null : registry.find(pluginId);
            return record != null && record.isEnabled();
        });
        manager = newManager();
    }

    /** Creates (and initializes) a manager over the shared storage — also simulates a
     * process restart (fresh in-memory extension registry) when called again. */
    private PluginManager newManager() {
        extensions = new ExtensionRegistry(pluginId -> {
            PluginRecord record = pluginId == null ? null : registry.find(pluginId);
            return record != null && record.isEnabled();
        });
        List<PluginRecord> templates = BuiltinPluginCatalog.records(TEXT, 1000L);
        DeclaredExtensionRuntime runtime = new DeclaredExtensionRuntime(extensions,
                pluginId -> {
                    if (failingSources.contains(pluginId)) {
                        throw new IllegalStateException("catalog exploded");
                    }
                    List<ExtensionContribution> contributions = declared.get(pluginId);
                    return contributions == null ? Collections.emptyList() : contributions;
                });
        PluginManager pluginManager = new PluginManager(registry, storage, extensions,
                runtime, templates, now::get);
        pluginManager.init();
        return pluginManager;
    }

    /** Production wiring: the runtime reads validated packages through PluginStorage. */
    private PluginManager newProductionManager() {
        extensions = new ExtensionRegistry(pluginId -> {
            PluginRecord record = pluginId == null ? null : registry.find(pluginId);
            return record != null && record.isEnabled();
        });
        List<PluginRecord> templates = BuiltinPluginCatalog.records(TEXT, 1000L);
        DeclaredExtensionRuntime runtime = new DeclaredExtensionRuntime(extensions,
                new PluginContributionSource(declared, storage));
        PluginManager pluginManager = new PluginManager(registry, storage, extensions,
                runtime, templates, now::get);
        pluginManager.init();
        return pluginManager;
    }

    private static String manifestWithId(String id) {
        return "{\"id\":\"" + id + "\",\"name\":\"T\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"type\":\"community\","
                + "\"permissions\":[\"workspace.read\"]}";
    }

    private PluginResult<String> installCommunity(String id) {
        return manager.install(manifestWithId(id));
    }

    private PluginManifest validManifest(String id) {
        PluginResult<PluginManifest> parsed =
                new ManifestValidator().parseAndValidate(manifestWithId(id));
        assertTrue(parsed.getDetail(), parsed.isSuccess());
        return parsed.getData();
    }

    private ExtensionContribution contribution(String pluginId, String extensionId) {
        return new ExtensionContribution(pluginId, ExtensionPoint.COMMAND, extensionId,
                Collections.singletonMap("k", extensionId));
    }

    private static String communityManifest(String id, String version, String name,
                                            String permissionsJson) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"description\":\"Desc\","
                + "\"version\":\"" + version + "\",\"apiVersion\":1,\"type\":\"community\","
                + "\"permissions\":[" + permissionsJson + "]}";
    }

    private static String projectTypeManifest(String version, String extensionId, String label) {
        return "{\"id\":\"" + PROJECT_TYPE_ID + "\",\"name\":\"Formatter Type\","
                + "\"description\":\"Types\",\"version\":\"" + version + "\","
                + "\"apiVersion\":1,\"type\":\"community\","
                + "\"permissions\":[\"workspace.read\"],"
                + "\"extensions\":[{\"point\":\"projectType\",\"id\":\"" + extensionId + "\","
                + "\"data\":{\"type\":\"formatter\",\"label\":\"" + label + "\"}}]}";
    }

    // ------------------------------------------------------------- startup restore

    @Test
    public void initSeedsSixBuiltinsAsEnabledEssential() {
        assertEquals(6, manager.getAll().size());
        for (PluginRecord record : manager.getAll()) {
            assertEquals(PluginType.BUILT_IN, record.getType());
            assertTrue(record.isEnabled());
            assertTrue(record.isEssential());
            assertNull(record.getError());
        }
        // Project-type built-ins declared their extension at startup.
        assertEquals(1, extensions.count(BuiltinPluginCatalog.ID_WEBSITE));
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void initIsIdempotentAcrossRestarts() {
        manager = newManager();
        assertEquals(6, manager.getAll().size());
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void initReRegistersExtensionsAfterRestart() {
        // Extensions live in memory; a restart re-creates them through init().
        PluginManager restarted = newManager();
        assertNotNull(restarted.find(BuiltinPluginCatalog.ID_ANDROID));
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void initRecordsActivationFailureAndContinuesStartup() {
        failingSources.add(BuiltinPluginCatalog.ID_WEBSITE);
        manager = newManager();
        PluginRecord website = manager.find(BuiltinPluginCatalog.ID_WEBSITE);
        assertNotNull(website);
        assertNotNull(website.getError());
        // Other built-ins activated fine.
        assertNull(manager.find(BuiltinPluginCatalog.ID_BLANK).getError());
        assertEquals(4, extensions.totalCount());
    }

    @Test
    public void initSeedsBuiltinsAddedByAppUpdates() {
        // Persisted registry without one of the catalog ids: init re-seeds it.
        List<PluginRecord> persisted = new ArrayList<>();
        for (PluginRecord record : manager.getAll()) {
            if (!record.getId().equals(BuiltinPluginCatalog.ID_PYTHON)) {
                persisted.add(record);
            }
        }
        storage.saveRecords(persisted);
        manager = newManager();
        assertNotNull(manager.find(BuiltinPluginCatalog.ID_PYTHON));
        assertEquals(6, manager.getAll().size());
    }

    @Test
    public void initDisablesCommunityPluginWhosePackageWasTampered() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());
        assertTrue(storage.writePackage("com.example.tool", "tampered").isSuccess());

        PluginManager restarted = newManager();
        PluginRecord record = restarted.find("com.example.tool");
        assertNotNull(record);
        assertFalse(record.isEnabled());
        assertNotNull(record.getError());
        assertTrue(record.getError().contains("integrity"));
        assertEquals(0, extensions.count("com.example.tool"));
    }

    @Test
    public void initRepairsForgedCommunityRecordForBuiltinId() {
        List<PluginRecord> persisted = new ArrayList<>(manager.getAll());
        for (int i = 0; i < persisted.size(); i++) {
            PluginRecord record = persisted.get(i);
            if (record.getId().equals(BuiltinPluginCatalog.ID_WEBSITE)) {
                persisted.set(i, record.buildUpon()
                        .type(PluginType.COMMUNITY)
                        .enabled(false)
                        .essential(false)
                        .packageHash("deadbeef")
                        .build());
            }
        }
        storage.saveRecords(persisted);

        PluginManager restarted = newManager();
        PluginRecord website = restarted.find(BuiltinPluginCatalog.ID_WEBSITE);
        assertNotNull(website);
        assertEquals(PluginType.BUILT_IN, website.getType());
        assertTrue(website.isEnabled());
        assertTrue(website.isEssential());
        assertNull(website.getPackageHash());
        assertEquals(1, extensions.count(BuiltinPluginCatalog.ID_WEBSITE));
    }

    // ------------------------------------------------------------------- install

    @Test
    public void installRegistersDisabledCommunityPluginWithIntegrityHash() {
        PluginResult<String> result = manager.install(COMMUNITY_MANIFEST);
        assertTrue(result.isSuccess());
        PluginRecord record = manager.find("com.example.tool");
        assertNotNull(record);
        assertFalse(record.isEnabled());
        assertFalse(record.isEssential());
        assertEquals(PluginType.COMMUNITY, record.getType());
        assertTrue(record.getGrantedPermissions().isEmpty());
        assertEquals(Collections.singletonList("workspace.read"),
                record.getDeclaredPermissions());
        assertNotNull(record.getPackageHash());
        assertEquals(storage.sha256(COMMUNITY_MANIFEST), record.getPackageHash());
        assertEquals(1000L, record.getInstalledAt());
        assertTrue(storage.hasPackage("com.example.tool"));
        // Untrusted by default: no contributions until explicitly enabled.
        assertEquals(0, extensions.count("com.example.tool"));
    }

    @Test
    public void installRejectsInvalidManifest() {
        assertEquals(PluginError.INVALID_MANIFEST, manager.install("not json").getError());
        assertEquals(PluginError.INVALID_MANIFEST, manager.install("").getError());
        assertNull(manager.find("com.example.tool"));
    }

    @Test
    public void installRejectsBuiltinTypePackages() {
        String json = "{\"id\":\"com.evil\",\"name\":\"E\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"type\":\"builtin\"}";
        assertEquals(PluginError.INVALID_MANIFEST, manager.install(json).getError());
        assertNull(manager.find("com.evil"));
    }

    @Test
    public void installRejectsDuplicatesIncludingBuiltinIds() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertEquals(PluginError.ALREADY_INSTALLED,
                installCommunity("com.example.tool").getError());
        String builtinJson = "{\"id\":\"" + BuiltinPluginCatalog.ID_WEBSITE
                + "\",\"name\":\"W\",\"version\":\"1.0.0\",\"apiVersion\":1,"
                + "\"type\":\"community\"}";
        assertEquals(PluginError.ALREADY_INSTALLED, manager.install(builtinJson).getError());
    }

    @Test
    public void installRejectsIncompatibleAndUnsafePackages() {
        String future = "{\"id\":\"com.future\",\"name\":\"F\",\"version\":\"1.0.0\","
                + "\"apiVersion\":999,\"type\":\"community\"}";
        assertEquals(PluginError.INCOMPATIBLE_API, manager.install(future).getError());
        assertEquals(PluginError.INVALID_ID, manager.install(manifestWithId("../evil")).getError());
        assertEquals(PluginError.INVALID_ID, manager.install(manifestWithId("a/b")).getError());
        assertEquals(6, manager.getAll().size()); // built-ins only, nothing installed
    }

    @Test
    public void installRejectsExtensionPointsWithoutRuntimeConsumers() {
        String reserved = "{\"id\":\"com.example.reserved\",\"name\":\"R\","
                + "\"version\":\"1.0.0\",\"apiVersion\":1,\"type\":\"community\","
                + "\"extensions\":[{\"point\":\"editor\",\"id\":\"ed\"}]}";
        assertEquals(PluginError.UNSUPPORTED_EXTENSION, manager.install(reserved).getError());
        assertNull(manager.find("com.example.reserved"));
        assertEquals(6, manager.getAll().size());
    }

    @Test
    public void preflightAcceptsValidPackageWithoutWritingAnything() {
        PluginResult<PluginManifest> result =
                manager.preflightInstall(validManifest("com.example.tool"));
        assertTrue(result.getDetail(), result.isSuccess());
        assertNull(manager.find("com.example.tool"));
        assertFalse(storage.hasPackage("com.example.tool"));
    }

    @Test
    public void preflightRejectsReservedBuiltinNamespace() {
        assertEquals(PluginError.RESERVED_ID,
                manager.preflightInstall(validManifest("builtin.evil")).getError());
        assertEquals(PluginError.RESERVED_ID,
                manager.install(manifestWithId("builtin.evil")).getError());
        assertNull(manager.find("builtin.evil"));
        assertFalse(new File(temporaryFolder.getRoot(), "builtin.evil").exists());
    }

    @Test
    public void duplicateInstallDoesNotOverwriteInstalledPackage() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        String stored = storage.readPackage("com.example.tool");
        String updated = "{\"id\":\"com.example.tool\",\"name\":\"Updated\","
                + "\"version\":\"9.9.9\",\"apiVersion\":1,\"type\":\"community\"}";

        assertEquals(PluginError.ALREADY_INSTALLED,
                manager.preflightInstall(validManifest("com.example.tool")).getError());
        assertEquals(PluginError.ALREADY_INSTALLED, manager.install(updated).getError());
        assertEquals(stored, storage.readPackage("com.example.tool"));
        assertEquals("1.0.0", manager.find("com.example.tool").getVersion());
    }

    @Test
    public void failedInstallLeavesNoPackageOrRecord() throws Exception {
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        assertTrue(dir.mkdirs());
        File temp = new File(dir, "plugin.json.tmp");
        assertTrue(temp.mkdir());
        File blocker = new File(temp, "blocker");
        assertTrue(blocker.createNewFile());
        try {
            PluginResult<String> result = installCommunity("com.example.tool");
            assertEquals(PluginError.STORAGE_FAILED, result.getError());
            assertNull(manager.find("com.example.tool"));
            assertFalse(storage.hasPackage("com.example.tool"));
            assertEquals(6, manager.getAll().size());
        } finally {
            blocker.delete();
            temp.delete();
            dir.delete();
        }
    }

    // -------------------------------------------------------------------- enable

    @Test
    public void enableRegistersContributionsAndMarksEnabled() {
        declared.put("com.example.tool", Collections.singletonList(
                contribution("com.example.tool", "run")));
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.grantPermissions("com.example.tool",
                Collections.singletonList(PluginPermission.WORKSPACE_READ)).isSuccess());
        PluginResult<Void> result = manager.enable("com.example.tool");
        assertTrue(result.isSuccess());
        PluginRecord record = manager.find("com.example.tool");
        assertTrue(record.isEnabled());
        assertNull(record.getError());
        assertEquals(1, extensions.count("com.example.tool"));
    }

    @Test
    public void enableIsIdempotent() {
        declared.put("com.example.tool", Collections.singletonList(
                contribution("com.example.tool", "run")));
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());
        assertEquals(1, extensions.count("com.example.tool"));
    }

    @Test
    public void enableRejectsUnknownPlugin() {
        assertEquals(PluginError.NOT_FOUND, manager.enable("com.absent").getError());
    }

    @Test
    public void enableRejectsTamperedPackageAndRecordsError() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(storage.writePackage("com.example.tool", "tampered content").isSuccess());
        PluginResult<Void> result = manager.enable("com.example.tool");
        assertEquals(PluginError.INTEGRITY_FAILED, result.getError());
        PluginRecord record = manager.find("com.example.tool");
        assertFalse(record.isEnabled());
        assertNotNull(record.getError());
        assertEquals(0, extensions.count("com.example.tool"));
    }

    @Test
    public void enableFailureIsIsolatedPerPlugin() {
        failingSources.add("com.bad");
        declared.put("com.good", Collections.singletonList(contribution("com.good", "run")));
        assertTrue(installCommunity("com.bad").isSuccess());
        assertTrue(installCommunity("com.good").isSuccess());

        PluginResult<Void> bad = manager.enable("com.bad");
        assertEquals(PluginError.ACTIVATION_FAILED, bad.getError());
        assertNotNull(manager.find("com.bad").getError());

        // The other plugin still enables normally.
        assertTrue(manager.enable("com.good").isSuccess());
        assertTrue(manager.find("com.good").isEnabled());
        assertEquals(1, extensions.count("com.good"));
    }

    // ------------------------------------------------------------------ disable

    @Test
    public void disableRemovesContributionsButKeepsRecordPackageAndGrants() {
        declared.put("com.example.tool", Collections.singletonList(
                contribution("com.example.tool", "run")));
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.grantPermissions("com.example.tool",
                Collections.singletonList(PluginPermission.WORKSPACE_READ)).isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());

        PluginResult<Void> result = manager.disable("com.example.tool");
        assertTrue(result.isSuccess());
        PluginRecord record = manager.find("com.example.tool");
        assertNotNull(record);
        assertFalse(record.isEnabled());
        assertEquals(Collections.singletonList("workspace.read"),
                record.getGrantedPermissions());
        assertEquals(0, extensions.count("com.example.tool"));
        assertTrue(storage.hasPackage("com.example.tool"));
    }

    @Test
    public void disableIsIdempotent() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.disable("com.example.tool").isSuccess());
        assertTrue(manager.disable("com.example.tool").isSuccess());
    }

    @Test
    public void disableRejectsEssentialBuiltins() {
        assertEquals(PluginError.BUILT_IN_PROTECTED,
                manager.disable(BuiltinPluginCatalog.ID_THEMES).getError());
        assertTrue(manager.find(BuiltinPluginCatalog.ID_THEMES).isEnabled());
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void disableRejectsUnknownPlugin() {
        assertEquals(PluginError.NOT_FOUND, manager.disable("com.absent").getError());
    }

    // ---------------------------------------------------------------- uninstall

    @Test
    public void uninstallRejectsBuiltins() {
        assertEquals(PluginError.BUILT_IN_PROTECTED,
                manager.uninstall(BuiltinPluginCatalog.ID_WEBSITE).getError());
        assertNotNull(manager.find(BuiltinPluginCatalog.ID_WEBSITE));
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void uninstallRemovesRecordPackageContributionsAndGrants() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.grantPermissions("com.example.tool",
                Collections.singletonList(PluginPermission.WORKSPACE_READ)).isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());

        PluginResult<Void> result = manager.uninstall("com.example.tool");
        assertTrue(result.isSuccess());
        assertNull(manager.find("com.example.tool"));
        assertEquals(0, extensions.count("com.example.tool"));
        assertFalse(storage.hasPackage("com.example.tool"));
        assertEquals(6, manager.getAll().size());
        assertEquals(PluginError.NOT_FOUND,
                manager.revokeAllPermissions("com.example.tool").getError());
    }

    @Test
    public void uninstallCleansContributionsOfDisabledPluginToo() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());
        assertTrue(manager.disable("com.example.tool").isSuccess());
        // Defensive sweep: plugin already disabled, cleanup must still be complete.
        assertTrue(manager.uninstall("com.example.tool").isSuccess());
        assertEquals(0, extensions.count("com.example.tool"));
        assertNull(manager.find("com.example.tool"));
    }

    @Test
    public void uninstallRejectsUnknownPlugin() {
        assertEquals(PluginError.NOT_FOUND, manager.uninstall("com.absent").getError());
    }

    @Test
    public void uninstallRemovesOnlyThePluginPackageDirectory() throws Exception {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(storage.writePackage("com.other.tool",
                manifestWithId("com.other.tool")).isSuccess());
        File keep = new File(temporaryFolder.getRoot(), "keep.txt");
        try (FileOutputStream out = new FileOutputStream(keep)) {
            out.write("user data".getBytes(StandardCharsets.UTF_8));
        }

        assertTrue(manager.uninstall("com.example.tool").isSuccess());

        assertFalse(new File(temporaryFolder.getRoot(), "com.example.tool").exists());
        assertTrue(storage.hasPackage("com.other.tool"));
        assertTrue(keep.isFile());
        assertEquals("user data", new String(java.nio.file.Files.readAllBytes(
                keep.toPath()), StandardCharsets.UTF_8));
    }

    // -------------------------------------------------------------- permissions

    @Test
    public void grantOnlyRecordsDeclaredPermissionsAndRevokeAllClears() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        manager.grantPermissions("com.example.tool", Arrays.asList(
                PluginPermission.WORKSPACE_READ, PluginPermission.NETWORK_ACCESS));
        PluginRecord record = manager.find("com.example.tool");
        assertEquals(Collections.singletonList("workspace.read"),
                record.getGrantedPermissions());
        assertTrue(manager.revokeAllPermissions("com.example.tool").isSuccess());
        assertTrue(manager.find("com.example.tool").getGrantedPermissions().isEmpty());
        assertEquals(PluginError.NOT_FOUND,
                manager.grantPermissions("com.absent",
                        Collections.singletonList(PluginPermission.WORKSPACE_READ)).getError());
    }

    @Test
    public void grantedPermissionsSurviveDisableButNotUninstall() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        manager.grantPermissions("com.example.tool",
                Collections.singletonList(PluginPermission.WORKSPACE_READ));
        manager.enable("com.example.tool");
        manager.disable("com.example.tool");
        assertEquals(1, manager.find("com.example.tool").getGrantedPermissions().size());
        manager.uninstall("com.example.tool");
        assertNull(manager.find("com.example.tool"));
    }

    // --------------------------------------------------------------- persistence

    @Test
    public void communityPluginStateSurvivesRestart() {
        declared.put("com.example.tool", Collections.singletonList(
                contribution("com.example.tool", "run")));
        assertTrue(installCommunity("com.example.tool").isSuccess());
        manager.grantPermissions("com.example.tool",
                Collections.singletonList(PluginPermission.WORKSPACE_READ));
        manager.enable("com.example.tool");

        PluginManager restarted = newManager();
        PluginRecord record = restarted.find("com.example.tool");
        assertNotNull(record);
        assertTrue(record.isEnabled());
        assertEquals(Collections.singletonList("workspace.read"),
                record.getGrantedPermissions());
        assertEquals(1, extensions.count("com.example.tool"));
    }

    @Test
    public void corruptedMetadataRestoresBuiltinsOnly() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        metadata.set("{CORRUPT");
        manager = newManager();
        assertEquals(6, manager.getAll().size());
        assertNull(manager.find("com.example.tool"));
        assertEquals(5, extensions.totalCount());
    }

    @Test
    public void extensionRegistryExposesEnabledContributions() {
        declared.put("com.example.tool", Collections.singletonList(
                contribution("com.example.tool", "run")));
        assertTrue(installCommunity("com.example.tool").isSuccess());
        manager.enable("com.example.tool");
        assertEquals(1, extensions.getEnabled(ExtensionPoint.COMMAND).size());
        // Disable removes the registration entirely; re-enable re-registers it.
        manager.disable("com.example.tool");
        assertTrue(extensions.getEnabled(ExtensionPoint.COMMAND).isEmpty());
        assertTrue(extensions.getAll(ExtensionPoint.COMMAND).isEmpty());
        manager.enable("com.example.tool");
        assertEquals(1, extensions.getEnabled(ExtensionPoint.COMMAND).size());
    }

    @Test
    public void installedProjectTypeExtensionRegistersOnlyWhenEnabled() {
        manager = newProductionManager();
        assertTrue(manager.install(PROJECT_TYPE_MANIFEST).isSuccess());
        assertEquals(0, extensions.count(PROJECT_TYPE_ID));
        assertEquals(5, extensions.getEnabled(ExtensionPoint.PROJECT_TYPE).size());

        assertTrue(manager.enable(PROJECT_TYPE_ID).isSuccess());
        ExtensionContribution installed = null;
        for (ExtensionContribution contribution :
                extensions.getEnabled(ExtensionPoint.PROJECT_TYPE)) {
            if (PROJECT_TYPE_ID.equals(contribution.getPluginId())) {
                installed = contribution;
            }
        }
        assertNotNull(installed);
        assertEquals("formatterType", installed.getExtensionId());
        assertEquals("formatter", installed.getData().get("type"));
        assertEquals("Formatter Project", installed.getData().get("label"));

        assertTrue(manager.disable(PROJECT_TYPE_ID).isSuccess());
        assertEquals(0, extensions.count(PROJECT_TYPE_ID));
        assertEquals(5, extensions.getEnabled(ExtensionPoint.PROJECT_TYPE).size());

        assertTrue(manager.enable(PROJECT_TYPE_ID).isSuccess());
        assertTrue(manager.uninstall(PROJECT_TYPE_ID).isSuccess());
        assertEquals(0, extensions.count(PROJECT_TYPE_ID));
        assertEquals(5, extensions.getEnabled(ExtensionPoint.PROJECT_TYPE).size());
    }

    // -------------------------------------------------------------------- update

    @Test
    public void updateReplacesPackageAndPreservesInstallIdentity() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        String updated = communityManifest("com.example.tool", "2.0.0", "Example Tool 2",
                "\"workspace.read\"");
        now.set(2000L);

        PluginResult<String> result = manager.update(updated);
        assertTrue(result.getDetail(), result.isSuccess());

        PluginRecord record = manager.find("com.example.tool");
        assertEquals("2.0.0", record.getVersion());
        assertEquals("Example Tool 2", record.getName());
        assertEquals(1000L, record.getInstalledAt());
        assertEquals(2000L, record.getUpdatedAt());
        assertEquals(storage.sha256(updated), record.getPackageHash());
        assertEquals(updated, storage.readPackage("com.example.tool"));
        assertFalse(record.isEnabled());
        assertEquals(1, manager.getAll().size() - 6);
    }

    @Test
    public void updateOfEnabledPluginReactivatesNewContributions() {
        manager = newProductionManager();
        String first = projectTypeManifest("1.0.0", "formatterTypeV1", "Formatter One");
        String second = projectTypeManifest("2.0.0", "formatterTypeV2", "Formatter Two");
        assertTrue(manager.install(first).isSuccess());
        assertTrue(manager.enable(PROJECT_TYPE_ID).isSuccess());
        assertEquals(6, extensions.getEnabled(ExtensionPoint.PROJECT_TYPE).size());

        PluginResult<String> result = manager.update(second);
        assertTrue(result.getDetail(), result.isSuccess());

        PluginRecord record = manager.find(PROJECT_TYPE_ID);
        assertEquals("2.0.0", record.getVersion());
        assertTrue(record.isEnabled());
        assertEquals(second, storage.readPackage(PROJECT_TYPE_ID));
        assertEquals(6, extensions.getEnabled(ExtensionPoint.PROJECT_TYPE).size());
        boolean seenNew = false;
        for (ExtensionContribution contribution :
                extensions.getEnabled(ExtensionPoint.PROJECT_TYPE)) {
            if (!PROJECT_TYPE_ID.equals(contribution.getPluginId())) {
                continue;
            }
            assertEquals("formatterTypeV2", contribution.getExtensionId());
            assertEquals("Formatter Two", contribution.getData().get("label"));
            seenNew = true;
        }
        assertTrue("new package contributions must be active", seenNew);
    }

    @Test
    public void updateRetainsOnlyStillDeclaredGrants() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());

        String updated = communityManifest("com.example.tool", "2.0.0", "Tool",
                "\"workspace.read\",\"network.access\"");
        assertTrue(manager.update(updated).isSuccess());

        PluginRecord record = manager.find("com.example.tool");
        assertEquals(Collections.singletonList("workspace.read"),
                record.getGrantedPermissions());
        assertTrue(record.hasDeclaredPermission("network.access"));
        assertFalse(record.hasGrantedPermission("network.access"));
    }

    @Test
    public void updateDropsGrantsForPermissionsNoLongerDeclared() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());

        String updated = communityManifest("com.example.tool", "2.0.0", "Tool",
                "\"network.access\"");
        assertTrue(manager.update(updated).isSuccess());

        PluginRecord record = manager.find("com.example.tool");
        assertTrue(record.getGrantedPermissions().isEmpty());
        assertEquals(Collections.singletonList("network.access"),
                record.getDeclaredPermissions());
    }

    @Test
    public void updateAllowsSameVersionReinstall() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        String repaired = communityManifest("com.example.tool", "1.0.0", "Renamed Tool", "");

        PluginResult<String> result = manager.update(repaired);
        assertTrue(result.getDetail(), result.isSuccess());

        PluginRecord record = manager.find("com.example.tool");
        assertEquals("1.0.0", record.getVersion());
        assertEquals("Renamed Tool", record.getName());
        assertEquals(storage.sha256(repaired), record.getPackageHash());
        assertEquals(repaired, storage.readPackage("com.example.tool"));
    }

    @Test
    public void updateRejectsDowngradeAndLeavesInstalledStateUntouched() {
        assertTrue(manager.install(COMMUNITY_MANIFEST).isSuccess());
        String older = communityManifest("com.example.tool", "2.0.9", "Tool", "");

        PluginResult<String> result = manager.update(older);
        assertEquals(PluginError.VERSION_DOWNGRADE, result.getError());
        PluginRecord record = manager.find("com.example.tool");
        assertEquals("2.1.0", record.getVersion());
        assertEquals(COMMUNITY_MANIFEST, storage.readPackage("com.example.tool"));
        assertEquals(storage.sha256(COMMUNITY_MANIFEST), record.getPackageHash());
    }

    @Test
    public void updateRejectsInvalidAndIncompatiblePackages() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        String future = "{\"id\":\"com.example.tool\",\"name\":\"T\",\"version\":\"9.0.0\","
                + "\"apiVersion\":999,\"type\":\"community\"}";

        assertEquals(PluginError.INVALID_MANIFEST, manager.update("not json").getError());
        assertEquals(PluginError.INCOMPATIBLE_API, manager.update(future).getError());
        assertEquals(PluginError.NOT_FOUND,
                manager.update(communityManifest("com.absent", "1.0.0", "A", "")).getError());
        assertEquals("1.0.0", manager.find("com.example.tool").getVersion());
        assertEquals(manifestWithId("com.example.tool"),
                storage.readPackage("com.example.tool"));
    }

    @Test
    public void updateRejectsBuiltinIds() {
        String forged = "{\"id\":\"" + BuiltinPluginCatalog.ID_WEBSITE + "\","
                + "\"name\":\"W\",\"version\":\"9.0.0\",\"apiVersion\":1,"
                + "\"type\":\"community\"}";

        assertEquals(PluginError.BUILT_IN_PROTECTED, manager.update(forged).getError());
        PluginRecord website = manager.find(BuiltinPluginCatalog.ID_WEBSITE);
        assertNotNull(website);
        assertEquals(BuiltinPluginCatalog.BUILTIN_VERSION, website.getVersion());
        assertEquals(PluginType.BUILT_IN, website.getType());
        assertFalse(storage.hasPackage(BuiltinPluginCatalog.ID_WEBSITE));
    }

    @Test
    public void updateRejectsMissingInstalledPackage() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(storage.deletePackage("com.example.tool"));

        PluginResult<String> result =
                manager.update(communityManifest("com.example.tool", "2.0.0", "T", ""));
        assertEquals(PluginError.MISSING_PACKAGE, result.getError());
        assertEquals("1.0.0", manager.find("com.example.tool").getVersion());
    }

    @Test
    public void updateRejectsTamperedInstalledPackage() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(storage.writePackage("com.example.tool",
                communityManifest("com.example.tool", "1.0.0", "Tampered", "")).isSuccess());

        PluginResult<String> result =
                manager.update(communityManifest("com.example.tool", "2.0.0", "T", ""));
        assertEquals(PluginError.INTEGRITY_FAILED, result.getError());
        assertEquals("1.0.0", manager.find("com.example.tool").getVersion());
    }

    @Test
    public void failedPackageWriteLeavesInstalledStateUntouched() throws Exception {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        File dir = new File(temporaryFolder.getRoot(), "com.example.tool");
        File temp = new File(dir, "plugin.json.tmp");
        assertTrue(temp.mkdir());
        File blocker = new File(temp, "blocker");
        assertTrue(blocker.createNewFile());
        try {
            PluginResult<String> result =
                    manager.update(communityManifest("com.example.tool", "2.0.0", "T", ""));
            assertEquals(PluginError.STORAGE_FAILED, result.getError());
            PluginRecord record = manager.find("com.example.tool");
            assertEquals("1.0.0", record.getVersion());
            assertEquals(manifestWithId("com.example.tool"),
                    storage.readPackage("com.example.tool"));
            assertEquals(storage.sha256(manifestWithId("com.example.tool")),
                    record.getPackageHash());
        } finally {
            blocker.delete();
            temp.delete();
        }
    }

    @Test
    public void failedRegistryPersistRollsBackPackageAndContributions() {
        manager = newProductionManager();
        String first = projectTypeManifest("1.0.0", "formatterTypeV1", "Formatter One");
        String second = projectTypeManifest("2.0.0", "formatterTypeV2", "Formatter Two");
        assertTrue(manager.install(first).isSuccess());
        assertTrue(manager.enable(PROJECT_TYPE_ID).isSuccess());

        failMetadataSave.set(true);
        PluginResult<String> result;
        try {
            result = manager.update(second);
        } finally {
            failMetadataSave.set(false);
        }

        assertEquals(PluginError.STORAGE_FAILED, result.getError());
        PluginRecord record = manager.find(PROJECT_TYPE_ID);
        assertEquals("1.0.0", record.getVersion());
        assertTrue(record.isEnabled());
        assertEquals(first, storage.readPackage(PROJECT_TYPE_ID));
        assertEquals(storage.sha256(first), record.getPackageHash());

        boolean seenOld = false;
        for (ExtensionContribution contribution :
                extensions.getEnabled(ExtensionPoint.PROJECT_TYPE)) {
            if (!PROJECT_TYPE_ID.equals(contribution.getPluginId())) {
                continue;
            }
            assertEquals("formatterTypeV1", contribution.getExtensionId());
            seenOld = true;
        }
        assertTrue("rollback must restore the previous contributions", seenOld);
    }

    @Test
    public void updatedPluginSurvivesRestartWithNewHashAndRetainedGrants() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());
        String updated = communityManifest("com.example.tool", "2.0.0", "Tool",
                "\"workspace.read\"");
        assertTrue(manager.update(updated).isSuccess());

        PluginManager restarted = newManager();
        PluginRecord record = restarted.find("com.example.tool");
        assertNotNull(record);
        assertEquals("2.0.0", record.getVersion());
        assertEquals(storage.sha256(updated), record.getPackageHash());
        assertEquals(Collections.singletonList("workspace.read"),
                record.getGrantedPermissions());
    }

    // -------------------------------------------------------------- permission api

    @Test
    public void setPermissionGrantedGrantsAndRevokesOneDeclaredPermission() {
        assertTrue(installCommunity("com.example.tool").isSuccess());

        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());
        assertTrue(manager.find("com.example.tool")
                .hasGrantedPermission("workspace.read"));

        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, false).isSuccess());
        assertFalse(manager.find("com.example.tool")
                .hasGrantedPermission("workspace.read"));

        // Idempotent revoke.
        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, false).isSuccess());
    }

    @Test
    public void setPermissionGrantedRejectsUndeclaredUnknownAndBuiltin() {
        assertTrue(installCommunity("com.example.tool").isSuccess());

        assertEquals(PluginError.PERMISSION_DENIED,
                manager.setPermissionGranted("com.example.tool",
                        PluginPermission.NETWORK_ACCESS, true).getError());
        assertFalse(manager.find("com.example.tool")
                .hasGrantedPermission("network.access"));
        assertEquals(PluginError.NOT_FOUND,
                manager.setPermissionGranted("com.absent",
                        PluginPermission.WORKSPACE_READ, true).getError());
        assertEquals(PluginError.BUILT_IN_PROTECTED,
                manager.setPermissionGranted(BuiltinPluginCatalog.ID_WEBSITE,
                        PluginPermission.WORKSPACE_READ, true).getError());
    }

    @Test
    public void bulkPermissionApisProtectBuiltins() {
        assertEquals(PluginError.BUILT_IN_PROTECTED,
                manager.grantPermissions(BuiltinPluginCatalog.ID_WEBSITE,
                        Collections.singletonList(PluginPermission.WORKSPACE_READ)).getError());
        assertEquals(PluginError.BUILT_IN_PROTECTED,
                manager.revokeAllPermissions(BuiltinPluginCatalog.ID_WEBSITE).getError());
        assertTrue(manager.find(BuiltinPluginCatalog.ID_WEBSITE)
                .getGrantedPermissions().isEmpty());
    }

    @Test
    public void failedPermissionPersistRollsBackAndReportsStorageFailure() {
        assertTrue(installCommunity("com.example.tool").isSuccess());

        failMetadataSave.set(true);
        PluginResult<Void> result;
        try {
            result = manager.setPermissionGranted("com.example.tool",
                    PluginPermission.WORKSPACE_READ, true);
        } finally {
            failMetadataSave.set(false);
        }

        assertEquals(PluginError.STORAGE_FAILED, result.getError());
        assertFalse(manager.find("com.example.tool")
                .hasGrantedPermission("workspace.read"));
    }

    @Test
    public void permissionGrantSurvivesRestart() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());

        PluginManager restarted = newManager();
        assertTrue(restarted.find("com.example.tool")
                .hasGrantedPermission("workspace.read"));
    }

    @Test
    public void revokingGrantDeniesPluginContextImmediately() {
        FakeWorkspaceStorage workspace = new FakeWorkspaceStorage();
        workspace.addDirectory(FakeWorkspaceStorage.ROOT);
        Map<String, String> files = new HashMap<>();
        files.put("readme.txt", "hello");
        workspace.restoreDirectory(FakeWorkspaceStorage.ROOT, files);

        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.enable("com.example.tool").isSuccess());
        PluginContext context = new PluginContext("com.example.tool", manager::find,
                manager.getPermissionManager(), workspace);

        assertEquals(PluginError.PERMISSION_DENIED,
                context.readFile(FakeWorkspaceStorage.ROOT, "readme.txt").getError());

        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, true).isSuccess());
        PluginResult<String> allowed =
                context.readFile(FakeWorkspaceStorage.ROOT, "readme.txt");
        assertTrue(allowed.getDetail(), allowed.isSuccess());
        assertEquals("hello", allowed.getData());

        assertTrue(manager.setPermissionGranted("com.example.tool",
                PluginPermission.WORKSPACE_READ, false).isSuccess());
        assertEquals(PluginError.PERMISSION_DENIED,
                context.readFile(FakeWorkspaceStorage.ROOT, "readme.txt").getError());
        assertFalse(context.hasPermission(PluginPermission.WORKSPACE_READ));
    }

    @Test
    public void packageQueriesDistinguishMissingAndModifiedState() {
        assertTrue(installCommunity("com.example.tool").isSuccess());
        assertTrue(manager.hasPackage("com.example.tool"));
        assertTrue(manager.isPackageIntact("com.example.tool"));

        assertTrue(storage.writePackage("com.example.tool",
                communityManifest("com.example.tool", "1.0.0", "Tampered", "")).isSuccess());
        assertTrue(manager.hasPackage("com.example.tool"));
        assertFalse(manager.isPackageIntact("com.example.tool"));

        assertTrue(storage.deletePackage("com.example.tool"));
        assertFalse(manager.hasPackage("com.example.tool"));
        assertFalse(manager.isPackageIntact("com.example.tool"));
        // Built-ins have no package by design.
        assertFalse(manager.hasPackage(BuiltinPluginCatalog.ID_WEBSITE));
    }
}
