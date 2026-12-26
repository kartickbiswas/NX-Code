package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * The registered built-ins must describe only real capabilities of this build:
 * the five project types (matching WorkspaceManager's plugin ids) and core themes.
 */
public class BuiltinPluginCatalogTest {

    private static final BuiltinPluginCatalog.Text TEXT = new BuiltinPluginCatalog.Text() {
        @Override
        public String name(String pluginId) {
            return "Name of " + pluginId;
        }

        @Override
        public String description(String pluginId) {
            return "Desc of " + pluginId;
        }
    };

    @Test
    public void registersExactlyTheRealCapabilities() {
        List<PluginRecord> records = BuiltinPluginCatalog.records(TEXT, 42L);
        assertEquals(new HashSet<>(Arrays.asList(
                BuiltinPluginCatalog.ID_BLANK,
                BuiltinPluginCatalog.ID_WEBSITE,
                BuiltinPluginCatalog.ID_ANDROID,
                BuiltinPluginCatalog.ID_NODEJS,
                BuiltinPluginCatalog.ID_PYTHON,
                BuiltinPluginCatalog.ID_THEMES)),
                new HashSet<>(ids(records)));
    }

    @Test
    public void recordsMatchWorkspaceManifestPluginIdsAndVersion() {
        // WorkspaceManager.pluginIdFor() stamps these same ids + 1.0.0 into manifests.
        for (PluginRecord record : BuiltinPluginCatalog.records(TEXT, 1L)) {
            assertEquals(PluginType.BUILT_IN, record.getType());
            assertEquals(BuiltinPluginCatalog.BUILTIN_VERSION, record.getVersion());
            assertEquals(PluginApiVersion.CURRENT, record.getApiVersion());
            assertTrue(record.isEssential());
            assertTrue(record.isEnabled());
            assertTrue(record.getDeclaredPermissions().isEmpty());
            assertTrue(record.getGrantedPermissions().isEmpty());
            assertEquals("", record.getEntryPoint());
            assertEquals(1L, record.getInstalledAt());
        }
    }

    @Test
    public void textProviderNamesAndDescriptionsFlowIntoRecords() {
        for (PluginRecord record : BuiltinPluginCatalog.records(TEXT, 0L)) {
            assertEquals("Name of " + record.getId(), record.getName());
            assertEquals("Desc of " + record.getId(), record.getDescription());
        }
    }

    @Test
    public void contributionsCoverExactlyTheFiveProjectTypes() {
        Map<String, List<ExtensionContribution>> contributions =
                BuiltinPluginCatalog.contributions();
        assertEquals(new HashSet<>(Arrays.asList(
                BuiltinPluginCatalog.ID_BLANK,
                BuiltinPluginCatalog.ID_WEBSITE,
                BuiltinPluginCatalog.ID_ANDROID,
                BuiltinPluginCatalog.ID_NODEJS,
                BuiltinPluginCatalog.ID_PYTHON)),
                contributions.keySet());
        // Themes are core capabilities applied by ThemePrefs, not a contribution.
        assertTrue(!contributions.containsKey(BuiltinPluginCatalog.ID_THEMES));

        Map<String, String> expectedTypes = new java.util.HashMap<>();
        expectedTypes.put(BuiltinPluginCatalog.ID_BLANK, WorkspaceRecord.TYPE_BLANK);
        expectedTypes.put(BuiltinPluginCatalog.ID_WEBSITE, WorkspaceRecord.TYPE_WEBSITE);
        expectedTypes.put(BuiltinPluginCatalog.ID_ANDROID, WorkspaceRecord.TYPE_ANDROID);
        expectedTypes.put(BuiltinPluginCatalog.ID_NODEJS, WorkspaceRecord.TYPE_NODEJS);
        expectedTypes.put(BuiltinPluginCatalog.ID_PYTHON, WorkspaceRecord.TYPE_PYTHON);
        for (Map.Entry<String, List<ExtensionContribution>> entry : contributions.entrySet()) {
            assertEquals(1, entry.getValue().size());
            ExtensionContribution contribution = entry.getValue().get(0);
            assertEquals(ExtensionPoint.PROJECT_TYPE, contribution.getPoint());
            assertEquals(entry.getKey(), contribution.getPluginId());
            assertEquals(expectedTypes.get(entry.getKey()),
                    contribution.getData().get("type"));
        }
    }

    private static List<String> ids(List<PluginRecord> records) {
        List<String> ids = new java.util.ArrayList<>();
        for (PluginRecord record : records) {
            ids.add(record.getId());
        }
        return ids;
    }
}
