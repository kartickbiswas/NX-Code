package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Contribution source used by the declared runtime: built-ins come from the catalog,
 * community plugins from their validated, integrity-recorded package manifest.
 */
public class PluginContributionSourceTest {

    private static final String COMMUNITY_ID = "com.example.tool";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private PluginStorage storage;
    private PluginContributionSource source;

    @Before
    public void setUp() {
        storage = new PluginStorage(new PluginStorage.MetadataStore() {
            @Override
            public String loadMetadata() {
                return null;
            }

            @Override
            public void saveMetadata(String data) {
            }
        }, temporaryFolder.getRoot());
        Map<String, List<ExtensionContribution>> builtins =
                new HashMap<>(BuiltinPluginCatalog.contributions());
        source = new PluginContributionSource(builtins, storage);
    }

    private static String manifest(String id, String extensionsArray) {
        return "{\"id\":\"" + id + "\",\"name\":\"Tool\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"type\":\"community\""
                + (extensionsArray == null ? "" : ",\"extensions\":" + extensionsArray)
                + "}";
    }

    @Test
    public void builtinContributionsComeFromTheCatalog() {
        List<ExtensionContribution> contributions =
                source.contributionsFor(BuiltinPluginCatalog.ID_WEBSITE);
        assertEquals(1, contributions.size());
        ExtensionContribution contribution = contributions.get(0);
        assertEquals(ExtensionPoint.PROJECT_TYPE, contribution.getPoint());
        assertEquals(WorkspaceRecord.TYPE_WEBSITE, contribution.getData().get("type"));
    }

    @Test
    public void communityContributionsAreReadFromTheStoredManifest() {
        assertTrue(storage.writePackage(COMMUNITY_ID, manifest(COMMUNITY_ID,
                "[{\"point\":\"projectType\",\"id\":\"formatterType\","
                        + "\"data\":{\"type\":\"formatter\",\"label\":\"Formatter\"}}]"))
                .isSuccess());

        List<ExtensionContribution> contributions = source.contributionsFor(COMMUNITY_ID);
        assertEquals(1, contributions.size());
        ExtensionContribution contribution = contributions.get(0);
        assertEquals(COMMUNITY_ID, contribution.getPluginId());
        assertEquals(ExtensionPoint.PROJECT_TYPE, contribution.getPoint());
        assertEquals("formatterType", contribution.getExtensionId());
        assertEquals("formatter", contribution.getData().get("type"));
        assertEquals("Formatter", contribution.getData().get("label"));
    }

    @Test
    public void pluginWithoutPackageContributesNothing() {
        assertTrue(source.contributionsFor("com.example.absent").isEmpty());
    }

    @Test
    public void invalidStoredManifestFailsActivation() {
        assertTrue(storage.writePackage(COMMUNITY_ID, "not json").isSuccess());
        assertFailsActivation();
    }

    @Test
    public void reservedExtensionPointInStoredManifestFailsActivation() {
        assertTrue(storage.writePackage(COMMUNITY_ID, manifest(COMMUNITY_ID,
                "[{\"point\":\"editor\",\"id\":\"editor\"}]")).isSuccess());
        assertFailsActivation();
    }

    @Test
    public void packageDeclaringAnotherPluginIdFailsActivation() {
        assertTrue(storage.writePackage(COMMUNITY_ID,
                manifest("com.example.other", null)).isSuccess());
        assertFailsActivation();
    }

    private void assertFailsActivation() {
        try {
            source.contributionsFor(COMMUNITY_ID);
            fail("expected IllegalStateException for an invalid stored package");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty());
        }
    }
}
