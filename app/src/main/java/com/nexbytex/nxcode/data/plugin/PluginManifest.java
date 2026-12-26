package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parsed plugin manifest ({@code plugin.json}). Parsing only extracts fields and rejects
 * structurally broken documents; value rules (id format, version format, permission set,
 * entry-point safety, extension declarations) are enforced by {@link ManifestValidator}.
 */
public final class PluginManifest {

    /** One declared extension: point identifier, extension identifier and string data. */
    public static final class Extension {
        private final String pointId;
        private final String extensionId;
        private final Map<String, String> data;

        public Extension(@NonNull String pointId, @NonNull String extensionId,
                         @NonNull Map<String, String> data) {
            this.pointId = pointId;
            this.extensionId = extensionId;
            this.data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
        }

        @NonNull
        public String getPointId() {
            return pointId;
        }

        @NonNull
        public String getExtensionId() {
            return extensionId;
        }

        @NonNull
        public Map<String, String> getData() {
            return data;
        }
    }

    private final String id;
    private final String name;
    private final String description;
    private final String version;
    private final int apiVersion;
    private final PluginType type;
    private final String entryPoint;
    private final List<String> permissions;
    private final List<Extension> extensions;

    private PluginManifest(String id, String name, String description, String version,
                           int apiVersion, PluginType type, String entryPoint,
                           List<String> permissions, List<Extension> extensions) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.version = version;
        this.apiVersion = apiVersion;
        this.type = type;
        this.entryPoint = entryPoint;
        this.permissions = Collections.unmodifiableList(new ArrayList<>(permissions));
        this.extensions = Collections.unmodifiableList(new ArrayList<>(extensions));
    }

    /**
     * Parses manifest JSON.
     *
     * @throws PluginManifestException when the document is not a JSON object, a required
     *                                 field is missing/empty, or a field has the wrong type
     */
    @NonNull
    public static PluginManifest parse(@Nullable String json) throws PluginManifestException {
        if (json == null || json.trim().isEmpty()) {
            throw new PluginManifestException("manifest is empty");
        }
        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            throw new PluginManifestException("manifest is not valid JSON: " + e.getMessage());
        }
        String id = requireString(root, "id");
        String name = requireString(root, "name");
        String version = requireString(root, "version");
        if (!root.has("apiVersion")) {
            throw new PluginManifestException("missing field: apiVersion");
        }
        int apiVersion;
        try {
            apiVersion = root.getInt("apiVersion");
        } catch (JSONException e) {
            throw new PluginManifestException("field apiVersion must be an integer");
        }
        String typeValue = root.optString("type", "community");
        PluginType type = PluginType.fromManifestValue(typeValue);
        if (type == null) {
            throw new PluginManifestException("unknown type: " + typeValue);
        }
        String description = root.optString("description", "");
        String entryPoint = root.optString("entryPoint", "");
        List<String> permissions = new ArrayList<>();
        if (root.has("permissions")) {
            JSONArray raw = root.optJSONArray("permissions");
            if (raw == null) {
                throw new PluginManifestException("field permissions must be an array");
            }
            for (int i = 0; i < raw.length(); i++) {
                Object value = raw.opt(i);
                if (!(value instanceof String)) {
                    throw new PluginManifestException("permission entries must be strings");
                }
                permissions.add((String) value);
            }
        }
        List<Extension> extensions = new ArrayList<>();
        if (root.has("extensions")) {
            JSONArray raw = root.optJSONArray("extensions");
            if (raw == null) {
                throw new PluginManifestException("field extensions must be an array");
            }
            for (int i = 0; i < raw.length(); i++) {
                JSONObject entry = raw.optJSONObject(i);
                if (entry == null) {
                    throw new PluginManifestException("extension entries must be objects");
                }
                String pointId = requireString(entry, "point");
                String extensionId = requireString(entry, "id");
                Map<String, String> data = new LinkedHashMap<>();
                if (entry.has("data")) {
                    JSONObject rawData = entry.optJSONObject("data");
                    if (rawData == null) {
                        throw new PluginManifestException(
                                "extension data must be an object: " + extensionId);
                    }
                    for (java.util.Iterator<String> keys = rawData.keys(); keys.hasNext(); ) {
                        String key = keys.next();
                        Object value = rawData.opt(key);
                        if (key.isEmpty() || !(value instanceof String)) {
                            throw new PluginManifestException(
                                    "extension data values must be strings: " + extensionId);
                        }
                        data.put(key, (String) value);
                    }
                }
                extensions.add(new Extension(pointId, extensionId, data));
            }
        }
        return new PluginManifest(id, name, description, version, apiVersion, type, entryPoint,
                permissions, extensions);
    }

    @NonNull
    private static String requireString(@NonNull JSONObject root, @NonNull String field)
            throws PluginManifestException {
        if (!root.has(field)) {
            throw new PluginManifestException("missing field: " + field);
        }
        Object value = root.opt(field);
        if (!(value instanceof String) || ((String) value).isEmpty()) {
            throw new PluginManifestException("field " + field + " must be a non-empty string");
        }
        return (String) value;
    }

    @NonNull
    public String getId() {
        return id;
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
    public String getVersion() {
        return version;
    }

    public int getApiVersion() {
        return apiVersion;
    }

    @NonNull
    public PluginType getType() {
        return type;
    }

    @NonNull
    public String getEntryPoint() {
        return entryPoint;
    }

    @NonNull
    public List<String> getPermissions() {
        return permissions;
    }

    @NonNull
    public List<Extension> getExtensions() {
        return extensions;
    }
}
