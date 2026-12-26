package com.nexbytex.nxcode.data.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Test;

import java.util.Arrays;

/** Manifest parsing: structure errors are rejected before any value validation. */
public class PluginManifestTest {

    private static final String FULL_JSON = "{"
            + "\"id\":\"com.example.tool\","
            + "\"name\":\"Example Tool\","
            + "\"description\":\"Does example things\","
            + "\"version\":\"1.2.3\","
            + "\"apiVersion\":1,"
            + "\"type\":\"community\","
            + "\"entryPoint\":\"src/index.js\","
            + "\"permissions\":[\"workspace.read\",\"workspace.write\"]"
            + "}";

    private static final String EXTENSION_JSON = "{\"id\":\"com.example.tool\","
            + "\"name\":\"Example Tool\",\"version\":\"1.0.0\",\"apiVersion\":1,"
            + "\"extensions\":[{\"point\":\"projectType\",\"id\":\"formatterType\","
            + "\"data\":{\"type\":\"formatter\",\"label\":\"Formatter Project\"}}]}";

    private static String manifestWithExtensions(String extensionsArray) {
        return "{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1,"
                + "\"extensions\":" + extensionsArray + "}";
    }

    @Test
    public void parsesFullManifest() throws Exception {
        PluginManifest manifest = PluginManifest.parse(FULL_JSON);
        assertEquals("com.example.tool", manifest.getId());
        assertEquals("Example Tool", manifest.getName());
        assertEquals("Does example things", manifest.getDescription());
        assertEquals("1.2.3", manifest.getVersion());
        assertEquals(1, manifest.getApiVersion());
        assertEquals(PluginType.COMMUNITY, manifest.getType());
        assertEquals("src/index.js", manifest.getEntryPoint());
        assertEquals(Arrays.asList("workspace.read", "workspace.write"),
                manifest.getPermissions());
    }

    @Test
    public void parsesMinimalManifestWithDefaults() throws Exception {
        PluginManifest manifest = PluginManifest.parse(
                "{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1}");
        assertEquals("", manifest.getDescription());
        assertEquals(PluginType.COMMUNITY, manifest.getType());
        assertEquals("", manifest.getEntryPoint());
        assertTrue(manifest.getPermissions().isEmpty());
        assertTrue(manifest.getExtensions().isEmpty());
    }

    @Test
    public void parsesExtensionDeclarations() throws Exception {
        PluginManifest manifest = PluginManifest.parse(EXTENSION_JSON);
        assertEquals(1, manifest.getExtensions().size());
        PluginManifest.Extension extension = manifest.getExtensions().get(0);
        assertEquals("projectType", extension.getPointId());
        assertEquals("formatterType", extension.getExtensionId());
        assertEquals("formatter", extension.getData().get("type"));
        assertEquals("Formatter Project", extension.getData().get("label"));
    }

    @Test
    public void rejectsMalformedExtensionStructures() {
        assertParseFails(manifestWithExtensions("{}"));
        assertParseFails(manifestWithExtensions("[1]"));
        assertParseFails(manifestWithExtensions("[{\"id\":\"x\"}]"));
        assertParseFails(manifestWithExtensions("[{\"point\":\"projectType\"}]"));
        assertParseFails(manifestWithExtensions(
                "[{\"point\":\"projectType\",\"id\":\"x\",\"data\":[]}]"));
        assertParseFails(manifestWithExtensions(
                "[{\"point\":\"projectType\",\"id\":\"x\",\"data\":{\"type\":1}}]"));
        assertParseFails(manifestWithExtensions(
                "[{\"point\":\"\",\"id\":\"x\"}]"));
        assertParseFails(manifestWithExtensions(
                "[{\"point\":\"projectType\",\"id\":\"\"}]"));
    }

    @Test
    public void rejectsNullAndEmptyDocuments() {
        assertParseFails(null);
        assertParseFails("");
        assertParseFails("   ");
    }

    @Test
    public void rejectsNonObjectDocuments() {
        assertParseFails("[1,2,3]");
        assertParseFails("\"just a string\"");
    }

    @Test
    public void rejectsMalformedJson() {
        assertParseFails("{\"id\": ");
    }

    @Test
    public void rejectsMissingRequiredFields() {
        assertParseFails("{\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1}");
        assertParseFails("{\"id\":\"a.b\",\"version\":\"1.0.0\",\"apiVersion\":1}");
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"apiVersion\":1}");
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\"}");
    }

    @Test
    public void rejectsEmptyRequiredStrings() {
        assertParseFails("{\"id\":\"\",\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1}");
        assertParseFails("{\"id\":\"a.b\",\"name\":\"\",\"version\":\"1.0.0\",\"apiVersion\":1}");
    }

    @Test
    public void rejectsNonStringRequiredFields() {
        assertParseFails("{\"id\":42,\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1}");
    }

    @Test
    public void rejectsNonIntegerApiVersion() {
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\","
                + "\"apiVersion\":\"one\"}");
    }

    @Test
    public void rejectsUnknownType() {
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"type\":\"evil\"}");
    }

    @Test
    public void rejectsPermissionsThatAreNotAnArray() {
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"permissions\":\"workspace.read\"}");
    }

    @Test
    public void rejectsNonStringPermissionEntries() {
        assertParseFails("{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\","
                + "\"apiVersion\":1,\"permissions\":[1]}");
    }

    @Test
    public void parsesExplicitBuiltinType() throws Exception {
        PluginManifest manifest = PluginManifest.parse(
                "{\"id\":\"a.b\",\"name\":\"A\",\"version\":\"1.0.0\",\"apiVersion\":1,"
                        + "\"type\":\"builtin\"}");
        assertEquals(PluginType.BUILT_IN, manifest.getType());
    }

    private static void assertParseFails(String json) {
        try {
            PluginManifest.parse(json);
            fail("expected PluginManifestException for: " + json);
        } catch (PluginManifestException expected) {
            assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty());
        }
    }
}
