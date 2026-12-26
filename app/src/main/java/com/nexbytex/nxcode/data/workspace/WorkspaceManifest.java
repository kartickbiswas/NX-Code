package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Portable workspace manifest written to {@code .nxworkspace.json} inside every workspace.
 *
 * <p>Human-readable, pretty-printed UTF-8 JSON with schemaVersion 2. The Room registry remains
 * the source of truth for NX Code; this file only describes the workspace itself. It must never
 * contain credentials or secrets.
 */
public final class WorkspaceManifest {

    public static final String FILE_NAME = ".nxworkspace.json";
    public static final int SCHEMA_VERSION = 2;
    public static final String LOCATION_TYPE_SAF = "saf";

    public enum Status {
        OK,
        MALFORMED,
        INVALID_FIELDS,
        UNSUPPORTED_SCHEMA
    }

    public static final class Result {
        private final Status status;
        private final WorkspaceManifest manifest;

        private Result(@NonNull Status status, @Nullable WorkspaceManifest manifest) {
            this.status = status;
            this.manifest = manifest;
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        @Nullable
        public WorkspaceManifest getManifest() {
            return manifest;
        }

        public boolean isOk() {
            return status == Status.OK && manifest != null;
        }
    }

    private final int schemaVersion;
    private final String id;
    private final int number;
    private final String name;
    private final String description;
    private final String type;
    private final String rootUri;
    private final String locationType;
    private final String pluginId;
    private final String pluginVersion;
    private final Map<String, String> configuration;
    private final Map<String, String> settings;
    private final long createdAt;
    private final long updatedAt;

    private WorkspaceManifest(int schemaVersion, @NonNull String id, int number,
                              @NonNull String name, @NonNull String description,
                              @NonNull String type, @NonNull String rootUri,
                              @NonNull String locationType,
                              @Nullable String pluginId, @Nullable String pluginVersion,
                              @NonNull Map<String, String> configuration,
                              @NonNull Map<String, String> settings,
                              long createdAt, long updatedAt) {
        this.schemaVersion = schemaVersion;
        this.id = id;
        this.number = number;
        this.name = name;
        this.description = description;
        this.type = type;
        this.rootUri = rootUri;
        this.locationType = locationType;
        this.pluginId = pluginId;
        this.pluginVersion = pluginVersion;
        this.configuration = Collections.unmodifiableMap(new LinkedHashMap<>(configuration));
        this.settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings));
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    @NonNull
    public static WorkspaceManifest create(@NonNull String id, int number, @NonNull String name,
                                           @Nullable String description, @NonNull String type,
                                           @NonNull String rootUri,
                                           @Nullable String pluginId,
                                           @Nullable String pluginVersion,
                                           @NonNull Map<String, String> configuration,
                                           @NonNull Map<String, String> settings,
                                           long createdAt, long updatedAt) {
        return new WorkspaceManifest(SCHEMA_VERSION, id, number,
                name, description == null ? "" : description, type, rootUri,
                LOCATION_TYPE_SAF, pluginId, pluginVersion, configuration, settings,
                createdAt, updatedAt);
    }

    @NonNull
    public static Result parse(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return new Result(Status.MALFORMED, null);
        }
        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            return new Result(Status.MALFORMED, null);
        }

        Object versionRaw = root.opt("schemaVersion");
        if (!(versionRaw instanceof Integer)) {
            return new Result(Status.INVALID_FIELDS, null);
        }
        int version = (Integer) versionRaw;
        if (version != SCHEMA_VERSION) {
            return new Result(Status.UNSUPPORTED_SCHEMA, null);
        }

        JSONObject workspace = root.optJSONObject("workspace");
        if (workspace == null) {
            return new Result(Status.INVALID_FIELDS, null);
        }
        String id = workspace.optString("id", "");
        String name = workspace.optString("name", "");
        String type = workspace.optString("type", "");
        int number = workspace.optInt("number", -1);
        if (id.isEmpty() || name.isEmpty() || type.isEmpty() || number < 1) {
            return new Result(Status.INVALID_FIELDS, null);
        }
        String description = workspace.optString("description", "");

        JSONObject storage = root.optJSONObject("storage");
        if (storage == null) {
            return new Result(Status.INVALID_FIELDS, null);
        }
        String rootUri = storage.optString("rootUri", "");
        String locationType = storage.optString("locationType", LOCATION_TYPE_SAF);

        String pluginId = null;
        String pluginVersion = null;
        JSONObject project = root.optJSONObject("project");
        if (project != null) {
            pluginId = project.optString("pluginId", null);
            pluginVersion = project.optString("pluginVersion", null);
        }

        Map<String, String> configuration;
        Map<String, String> settings;
        try {
            JSONObject configJson = root.optJSONObject("configuration");
            if (root.has("configuration") && configJson == null) {
                return new Result(Status.INVALID_FIELDS, null);
            }
            JSONObject settingsJson = root.optJSONObject("settings");
            if (root.has("settings") && settingsJson == null) {
                return new Result(Status.INVALID_FIELDS, null);
            }
            configuration = toStringMap(configJson);
            settings = toStringMap(settingsJson);
        } catch (JSONException e) {
            return new Result(Status.INVALID_FIELDS, null);
        }

        long createdAt = parseTimestamp(root, "metadata", "createdAt");
        long updatedAt = parseTimestamp(root, "metadata", "updatedAt");

        return new Result(Status.OK, new WorkspaceManifest(version, id, number, name, description,
                type, rootUri, locationType, pluginId, pluginVersion, configuration, settings,
                createdAt, updatedAt));
    }

    /**
     * Id contained in a manifest document, even when other fields fail validation. Used to
     * reject a damaged manifest that still declares a different workspace before any repair.
     */
    @Nullable
    public static String peekWorkspaceId(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject workspace = new JSONObject(json).optJSONObject("workspace");
            if (workspace == null) {
                return null;
            }
            String id = workspace.optString("id", "");
            return id.isEmpty() ? null : id;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Rewrites only {@code storage.rootUri} and {@code metadata.updatedAt} in an existing
     * schema-v2 manifest, leaving every other key (including fields written by newer tooling)
     * untouched. Returns null when the document cannot be safely edited.
     */
    @Nullable
    public static String rewriteLocation(@Nullable String json, @NonNull String rootUri,
                                         long updatedAt) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("schemaVersion", -1) != SCHEMA_VERSION) {
                return null;
            }
            JSONObject workspace = root.optJSONObject("workspace");
            JSONObject storage = root.optJSONObject("storage");
            if (workspace == null || storage == null
                    || workspace.optString("id", "").isEmpty()) {
                return null;
            }
            storage.put("rootUri", rootUri);
            JSONObject metadata = root.optJSONObject("metadata");
            if (metadata == null) {
                metadata = new JSONObject();
                root.put("metadata", metadata);
            }
            metadata.put("updatedAt", formatTimestamp(updatedAt));
            return root.toString(2) + "\n";
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Serializes with a deterministic key order and 2-space indentation so the file stays
     * readable and diffs stay stable. Written manually instead of relying on
     * {@link JSONObject}'s iteration order, which differs between Android and the JVM.
     */
    @NonNull
    public String toJson() {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(schemaVersion).append(",\n");
        sb.append("  \"workspace\": ").append(workspaceJson()).append(",\n");
        sb.append("  \"storage\": ").append(storageJson()).append(",\n");
        sb.append("  \"project\": ").append(projectJson()).append(",\n");
        sb.append("  \"configuration\": ").append(mapJson(configuration)).append(",\n");
        sb.append("  \"settings\": ").append(mapJson(settings)).append(",\n");
        sb.append("  \"metadata\": {\n");
        sb.append("    \"createdAt\": ").append(JSONObject.quote(formatTimestamp(createdAt)))
                .append(",\n");
        sb.append("    \"updatedAt\": ").append(JSONObject.quote(formatTimestamp(updatedAt)))
                .append('\n');
        sb.append("  }\n");
        sb.append("}\n");
        return sb.toString();
    }

    @NonNull
    private String workspaceJson() {
        StringBuilder sb = new StringBuilder(160);
        sb.append("{\n");
        sb.append("    \"id\": ").append(JSONObject.quote(id)).append(",\n");
        sb.append("    \"number\": ").append(number).append(",\n");
        sb.append("    \"name\": ").append(JSONObject.quote(name)).append(",\n");
        sb.append("    \"description\": ").append(JSONObject.quote(description)).append(",\n");
        sb.append("    \"type\": ").append(JSONObject.quote(type)).append('\n');
        sb.append("  }");
        return sb.toString();
    }

    @NonNull
    private String storageJson() {
        return "{\n"
                + "    \"rootUri\": " + JSONObject.quote(rootUri) + ",\n"
                + "    \"locationType\": " + JSONObject.quote(locationType) + "\n"
                + "  }";
    }

    @NonNull
    private String projectJson() {
        return "{\n"
                + "    \"pluginId\": " + JSONObject.quote(pluginId == null ? "" : pluginId)
                + ",\n"
                + "    \"pluginVersion\": "
                + JSONObject.quote(pluginVersion == null ? "" : pluginVersion) + "\n"
                + "  }";
    }

    @NonNull
    private static String mapJson(@NonNull Map<String, String> map) {
        if (map.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder(64);
        sb.append("{\n");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) {
                sb.append(",\n");
            }
            first = false;
            sb.append("    ").append(JSONObject.quote(entry.getKey())).append(": ")
                    .append(JSONObject.quote(entry.getValue() == null
                            ? "" : entry.getValue()));
        }
        sb.append("\n  }");
        return sb.toString();
    }

    @NonNull
    public byte[] toUtf8() {
        return toJson().getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, String> toStringMap(@Nullable JSONObject json)
            throws JSONException {
        Map<String, String> result = new LinkedHashMap<>();
        if (json == null) {
            return result;
        }
        Iterator<String> keys = json.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = json.get(key);
            result.put(key, value == JSONObject.NULL ? "" : String.valueOf(value));
        }
        return result;
    }

    private static long parseTimestamp(@NonNull JSONObject root, @NonNull String section,
                                       @NonNull String field) {
        JSONObject json = root.optJSONObject(section);
        if (json == null) {
            return 0L;
        }
        String value = json.optString(field, "");
        if (value.isEmpty()) {
            return 0L;
        }
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    @NonNull
    private static String formatTimestamp(long epochMillis) {
        if (epochMillis <= 0L) {
            return Instant.ofEpochMilli(0L).toString();
        }
        return Instant.ofEpochMilli(epochMillis).toString();
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    @NonNull
    public String getId() {
        return id;
    }

    public int getNumber() {
        return number;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getDescription() {
        return description;
    }

    @NonNull
    public String getType() {
        return type;
    }

    @NonNull
    public String getRootUri() {
        return rootUri;
    }

    @NonNull
    public String getLocationType() {
        return locationType;
    }

    @Nullable
    public String getPluginId() {
        return pluginId;
    }

    @Nullable
    public String getPluginVersion() {
        return pluginVersion;
    }

    @NonNull
    public Map<String, String> getConfiguration() {
        return configuration;
    }

    @NonNull
    public Map<String, String> getSettings() {
        return settings;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}
