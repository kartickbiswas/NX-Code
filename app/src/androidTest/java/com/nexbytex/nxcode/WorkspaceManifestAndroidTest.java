package com.nexbytex.nxcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.data.workspace.WorkspaceManifest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Device-side checks for {@code .nxworkspace.json}: deterministic serialization and parsing
 * with the Android {@code org.json} implementation actually shipped in the app.
 */
@RunWith(AndroidJUnit4.class)
public class WorkspaceManifestAndroidTest {

    @Test
    public void jsonRoundTripThroughAndroidOrgJsonPreservesManifest() {
        WorkspaceManifest original = sample();

        WorkspaceManifest.Result result = WorkspaceManifest.parse(original.toJson());

        assertTrue(result.isOk());
        WorkspaceManifest parsed = result.getManifest();
        assertNotNull(parsed);
        assertEquals(WorkspaceManifest.SCHEMA_VERSION, parsed.getSchemaVersion());
        assertEquals(original.getId(), parsed.getId());
        assertEquals(original.getNumber(), parsed.getNumber());
        assertEquals(original.getName(), parsed.getName());
        assertEquals(original.getDescription(), parsed.getDescription());
        assertEquals(original.getType(), parsed.getType());
        assertEquals(original.getRootUri(), parsed.getRootUri());
        assertEquals(original.getLocationType(), parsed.getLocationType());
        assertEquals(original.getPluginId(), parsed.getPluginId());
        assertEquals(original.getPluginVersion(), parsed.getPluginVersion());
        assertEquals(original.getConfiguration(), parsed.getConfiguration());
        assertEquals(original.getSettings(), parsed.getSettings());
        assertEquals(original.getCreatedAt(), parsed.getCreatedAt());
        assertEquals(original.getUpdatedAt(), parsed.getUpdatedAt());
    }

    @Test
    public void serializationUsesStableTopLevelKeyOrderAndTrailingNewline() {
        String json = sample().toJson();

        assertTrue(json.endsWith("}\n"));
        int schema = json.indexOf("\"schemaVersion\"");
        int workspace = json.indexOf("\"workspace\"");
        int storage = json.indexOf("\"storage\"");
        int project = json.indexOf("\"project\"");
        int configuration = json.indexOf("\"configuration\"");
        int settings = json.indexOf("\"settings\"");
        int metadata = json.indexOf("\"metadata\"");
        assertTrue(schema >= 0);
        assertTrue(schema < workspace);
        assertTrue(workspace < storage);
        assertTrue(storage < project);
        assertTrue(project < configuration);
        assertTrue(configuration < settings);
        assertTrue(settings < metadata);
        assertTrue(json.contains("  \"schemaVersion\": 2,\n"));
    }

    @Test
    public void malformedJsonIsReportedNotThrown() {
        assertEquals(WorkspaceManifest.Status.MALFORMED,
                WorkspaceManifest.parse("{not json").getStatus());
        assertEquals(WorkspaceManifest.Status.MALFORMED, WorkspaceManifest.parse("").getStatus());
        assertEquals(WorkspaceManifest.Status.MALFORMED, WorkspaceManifest.parse(null).getStatus());
    }

    @Test
    public void newerOrOlderSchemaVersionIsUnsupportedNotOverwritten() {
        String json = sample().toJson().replace("\"schemaVersion\": 2", "\"schemaVersion\": 1");

        WorkspaceManifest.Result result = WorkspaceManifest.parse(json);

        assertEquals(WorkspaceManifest.Status.UNSUPPORTED_SCHEMA, result.getStatus());
        assertNull(result.getManifest());
    }

    @Test
    public void missingRequiredWorkspaceFieldsAreInvalid() {
        String json = sample().toJson().replace("\"id\": \"ws-abc\"", "\"id\": \"\"");

        assertEquals(WorkspaceManifest.Status.INVALID_FIELDS,
                WorkspaceManifest.parse(json).getStatus());
    }

    private static WorkspaceManifest sample() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("language", "java");
        configuration.put("minSdk", "26");
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("wordWrap", "on");
        return WorkspaceManifest.create("ws-abc", 7, "Sample", "desc", "Website",
                "content://nx.test/root-a", "nx.sample", "1.0.0",
                configuration, settings, 1000L, 2000L);
    }
}
