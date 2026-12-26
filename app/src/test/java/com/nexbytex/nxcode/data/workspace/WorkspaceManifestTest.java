package com.nexbytex.nxcode.data.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class WorkspaceManifestTest {

    private static final long CREATED = 1_700_000_000_000L;
    private static final long UPDATED = 1_700_000_600_000L;

    @Test
    public void roundTripPreservesAllFields() {
        Map<String, String> configuration = new LinkedHashMap<>();
        configuration.put("template", "Landing");
        configuration.put("stack", "None");
        Map<String, String> settings = Collections.singletonMap("editor.tabSize", "4");

        WorkspaceManifest manifest = WorkspaceManifest.create(
                "ws-42", 7, "My Site", "A description", WorkspaceRecord.TYPE_WEBSITE,
                "content://tree/abc", "builtin.website", "1.0.0",
                configuration, settings, CREATED, UPDATED);

        WorkspaceManifest.Result result = WorkspaceManifest.parse(manifest.toJson());

        assertTrue(result.isOk());
        WorkspaceManifest parsed = result.getManifest();
        assertEquals("ws-42", parsed.getId());
        assertEquals(7, parsed.getNumber());
        assertEquals("My Site", parsed.getName());
        assertEquals("A description", parsed.getDescription());
        assertEquals(WorkspaceRecord.TYPE_WEBSITE, parsed.getType());
        assertEquals("content://tree/abc", parsed.getRootUri());
        assertEquals("builtin.website", parsed.getPluginId());
        assertEquals("1.0.0", parsed.getPluginVersion());
        assertEquals(configuration, parsed.getConfiguration());
        assertEquals(settings, parsed.getSettings());
        assertEquals(CREATED, parsed.getCreatedAt());
        assertEquals(UPDATED, parsed.getUpdatedAt());
        assertEquals(WorkspaceManifest.SCHEMA_VERSION, parsed.getSchemaVersion());
    }

    @Test
    public void toJsonIsPrettyPrintedWithSchemaVersionTwoAndTrailingNewline() {
        WorkspaceManifest manifest = WorkspaceManifest.create(
                "ws-1", 1, "Site", "", WorkspaceRecord.TYPE_WEBSITE,
                "content://tree/a", null, null,
                Collections.emptyMap(), Collections.emptyMap(), CREATED, UPDATED);

        String json = manifest.toJson();

        assertTrue(json.endsWith("\n"));
        assertTrue(json.contains("\"schemaVersion\": 2"));
        assertTrue("Expected pretty multi-line output",
                json.split("\n", -1).length > 5);
        assertEquals(2, WorkspaceManifest.parse(json).getManifest().getSchemaVersion());
    }

    @Test
    public void toJsonUsesStableKeyOrder() {
        WorkspaceManifest manifest = WorkspaceManifest.create(
                "ws-1", 1, "Site", "", WorkspaceRecord.TYPE_WEBSITE,
                "content://tree/a", null, null,
                Collections.emptyMap(), Collections.emptyMap(), CREATED, UPDATED);

        String json = manifest.toJson();

        int schema = json.indexOf("\"schemaVersion\"");
        int workspace = json.indexOf("\"workspace\"");
        int storage = json.indexOf("\"storage\"");
        int project = json.indexOf("\"project\"");
        int configuration = json.indexOf("\"configuration\"");
        int settings = json.indexOf("\"settings\"");
        int metadata = json.indexOf("\"metadata\"");
        assertTrue(schema < workspace);
        assertTrue(workspace < storage);
        assertTrue(storage < project);
        assertTrue(project < configuration);
        assertTrue(configuration < settings);
        assertTrue(settings < metadata);
    }

    @Test
    public void parseNullOrBlankIsMalformed() {
        assertEquals(WorkspaceManifest.Status.MALFORMED, WorkspaceManifest.parse(null).getStatus());
        assertEquals(WorkspaceManifest.Status.MALFORMED, WorkspaceManifest.parse("").getStatus());
        assertEquals(WorkspaceManifest.Status.MALFORMED,
                WorkspaceManifest.parse("   ").getStatus());
    }

    @Test
    public void parseGarbageIsMalformed() {
        assertEquals(WorkspaceManifest.Status.MALFORMED,
                WorkspaceManifest.parse("{not json").getStatus());
    }

    @Test
    public void parseMissingSchemaVersionIsInvalidFields() {
        assertEquals(WorkspaceManifest.Status.INVALID_FIELDS,
                WorkspaceManifest.parse("{\"workspace\":{}}").getStatus());
    }

    @Test
    public void parseFutureSchemaVersionIsUnsupported() {
        assertEquals(WorkspaceManifest.Status.UNSUPPORTED_SCHEMA,
                WorkspaceManifest.parse("{\"schemaVersion\": 3}").getStatus());
    }

    @Test
    public void parseMissingWorkspaceOrStorageSectionIsInvalidFields() {
        assertEquals(WorkspaceManifest.Status.INVALID_FIELDS,
                WorkspaceManifest.parse("{\"schemaVersion\":2}").getStatus());
        assertEquals(WorkspaceManifest.Status.INVALID_FIELDS,
                WorkspaceManifest.parse("{\"schemaVersion\":2,\"workspace\":{}}").getStatus());
    }

    @Test
    public void parseIncompleteWorkspaceFieldsIsInvalidFields() {
        String json = "{"
                + "\"schemaVersion\":2,"
                + "\"workspace\":{\"id\":\"ws-1\",\"name\":\"\",\"type\":\"Website\",\"number\":1},"
                + "\"storage\":{\"rootUri\":\"content://x\"}"
                + "}";
        assertEquals(WorkspaceManifest.Status.INVALID_FIELDS, WorkspaceManifest.parse(json).getStatus());
    }

    @Test
    public void parseInvalidTimestampsFallsBackToEpoch() {
        WorkspaceManifest manifest = WorkspaceManifest.create(
                "ws-1", 1, "Site", "", WorkspaceRecord.TYPE_WEBSITE,
                "content://tree/a", null, null,
                Collections.emptyMap(), Collections.emptyMap(), 0L, 0L);

        WorkspaceManifest parsed = WorkspaceManifest.parse(manifest.toJson()).getManifest();

        assertEquals(0L, parsed.getCreatedAt());
        assertEquals(0L, parsed.getUpdatedAt());
    }
}
