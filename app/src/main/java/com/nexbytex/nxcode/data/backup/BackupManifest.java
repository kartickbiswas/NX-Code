package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.AppSettingsBackup;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Versioned, human-readable backup manifest written to a user-selected SAF folder.
 *
 * <p>Contains registry metadata, workspace configuration/settings, the portable
 * {@code .nxworkspace.json} snapshot when readable, editor tab structure, recoverable
 * drafts, and an optional versioned section of portable app preferences. It never contains
 * workspace project files, storage locations or SAF grants, AI tool permissions, plugin
 * permissions, credentials, or API keys; detected secrets are masked or omitted at capture
 * time. Schema v1 backups predate the app-settings section and remain readable.
 */
public final class BackupManifest {

    public static final String FORMAT = "nxcode-backup";
    public static final int SCHEMA_VERSION = 2;
    public static final String FILE_PREFIX = "nxcode-backup-";
    public static final String FILE_EXTENSION = ".json";

    public static final int MAX_WORKSPACES = 500;
    public static final int MAX_TABS = 50;
    public static final int MAX_DRAFTS = 20;
    public static final int MAX_DRAFT_CHARS = 500_000;
    public static final int MAX_MAP_ENTRIES = 200;
    public static final int MAX_WARNINGS = 50;
    public static final int MAX_MANIFEST_JSON_CHARS = 2 * 1024 * 1024;

    public enum Status {
        OK,
        MALFORMED,
        INVALID_FIELDS,
        UNSUPPORTED_SCHEMA
    }

    public static final class ParseResult {
        private final Status status;
        private final BackupManifest manifest;
        private final String detail;

        private ParseResult(@NonNull Status status, @Nullable BackupManifest manifest,
                            @NonNull String detail) {
            this.status = status;
            this.manifest = manifest;
            this.detail = detail;
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        @Nullable
        public BackupManifest getManifest() {
            return manifest;
        }

        /** Short, non-sensitive explanation used in UI and tests. */
        @NonNull
        public String getDetail() {
            return detail;
        }

        public boolean isOk() {
            return status == Status.OK && manifest != null;
        }
    }

    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final String appVersion;
    private final long createdAt;
    private final List<BackupWorkspace> workspaces;
    private final AppSettingsBackup appSettings;

    public BackupManifest(@NonNull String appVersion, long createdAt,
                          @NonNull List<BackupWorkspace> workspaces) {
        this(appVersion, createdAt, workspaces, null);
    }

    public BackupManifest(@NonNull String appVersion, long createdAt,
                          @NonNull List<BackupWorkspace> workspaces,
                          @Nullable AppSettingsBackup appSettings) {
        this.appVersion = appVersion;
        this.createdAt = createdAt;
        this.workspaces = Collections.unmodifiableList(new ArrayList<>(workspaces));
        this.appSettings = appSettings;
    }

    @NonNull
    public String getAppVersion() {
        return appVersion;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    @NonNull
    public List<BackupWorkspace> getWorkspaces() {
        return workspaces;
    }

    /** Portable app preferences captured with this backup, or null for schema v1 backups. */
    @Nullable
    public AppSettingsBackup getAppSettings() {
        return appSettings;
    }

    public boolean hasAppSettings() {
        return appSettings != null && appSettings.hasApplicableValues();
    }

    public int getWorkspaceCount() {
        return workspaces.size();
    }

    @NonNull
    public String suggestedFileName() {
        return FILE_PREFIX + FILE_TIME.format(Instant.ofEpochMilli(createdAt)) + FILE_EXTENSION;
    }

    @NonNull
    public String toJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("createdAt", createdAt);
            root.put("appVersion", appVersion);
            JSONArray array = new JSONArray();
            for (BackupWorkspace workspace : workspaces) {
                array.put(writeWorkspace(workspace));
            }
            root.put("workspaces", array);
            if (appSettings != null) {
                root.put("appSettings", appSettings.toJson());
            }
            return root.toString(2);
        } catch (JSONException e) {
            // All values are primitive strings/numbers; this cannot happen for valid models.
            throw new IllegalStateException("Unable to serialize backup", e);
        }
    }

    @NonNull
    private static JSONObject writeWorkspace(@NonNull BackupWorkspace workspace)
            throws JSONException {
        WorkspaceRecord record = workspace.getRecord();
        JSONObject object = new JSONObject();
        object.put("id", record.getId());
        object.put("number", record.getNumber());
        object.put("name", record.getName());
        object.put("description", record.getDescription() == null
                ? JSONObject.NULL : record.getDescription());
        object.put("type", record.getType() == null ? JSONObject.NULL : record.getType());
        object.put("rootUri", record.getRootUri() == null
                ? JSONObject.NULL : record.getRootUri());
        object.put("createdAt", record.getCreatedAt());
        object.put("modifiedAt", record.getModifiedAt());
        object.put("lastOpenedAt", record.getLastOpenedAt());
        object.put("lastVerifiedAt", record.getLastVerifiedAt());
        object.put("configuration", new JSONObject(record.getConfiguration()));
        object.put("settings", new JSONObject(record.getSettings()));
        object.put("pluginId", record.getPluginId() == null
                ? JSONObject.NULL : record.getPluginId());
        object.put("pluginVersion", record.getPluginVersion() == null
                ? JSONObject.NULL : record.getPluginVersion());
        object.put("status", record.getStatus().name());
        object.put("rootState", workspace.getRootState().name());
        object.put("manifestState", workspace.getManifestState().name());
        if (workspace.getManifestJson() != null) {
            object.put("workspaceManifest", workspace.getManifestJson());
        } else {
            object.put("workspaceManifest", JSONObject.NULL);
        }

        JSONObject editor = new JSONObject();
        editor.put("session", workspace.getSession() == null
                ? JSONObject.NULL : writeSession(workspace.getSession()));
        JSONArray drafts = new JSONArray();
        for (BackupDraft draft : workspace.getDrafts()) {
            drafts.put(writeDraft(draft));
        }
        editor.put("drafts", drafts);
        object.put("editor", editor);

        JSONArray warnings = new JSONArray();
        for (String warning : workspace.getWarnings()) {
            warnings.put(warning);
        }
        object.put("warnings", warnings);
        object.put("redactions", workspace.getRedactions());
        return object;
    }

    @NonNull
    private static JSONObject writeSession(@NonNull BackupSession session)
            throws JSONException {
        JSONObject object = new JSONObject();
        object.put("selectedTabId", session.getSelectedTabId() == null
                ? JSONObject.NULL : session.getSelectedTabId());
        JSONArray tabs = new JSONArray();
        for (BackupSession.Tab tab : session.getTabs()) {
            JSONObject item = new JSONObject();
            item.put("tabId", tab.getTabId());
            item.put("fileBacked", tab.isFileBacked());
            item.put("parentTreeUri", tab.getParentTreeUri());
            item.put("fileName", tab.getFileName());
            item.put("displayName", tab.getDisplayName());
            tabs.put(item);
        }
        object.put("tabs", tabs);
        return object;
    }

    @NonNull
    private static JSONObject writeDraft(@NonNull BackupDraft draft) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("draftId", draft.getDraftId());
        object.put("fileBacked", draft.isFileBacked());
        object.put("parentTreeUri", draft.getParentTreeUri());
        object.put("fileName", draft.getFileName());
        object.put("displayName", draft.getDisplayName());
        object.put("content", draft.getContent());
        object.put("savedContent", draft.getSavedContent());
        object.put("selectionStart", draft.getSelectionStart());
        object.put("selectionEnd", draft.getSelectionEnd());
        object.put("updatedAt", draft.getUpdatedAt());
        return object;
    }

    @NonNull
    public static ParseResult parse(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ParseResult(Status.MALFORMED, null, "empty");
        }
        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            return new ParseResult(Status.MALFORMED, null, "invalid json");
        } catch (RuntimeException e) {
            return new ParseResult(Status.MALFORMED, null, "invalid json");
        }
        try {
            if (!FORMAT.equals(root.optString("format", ""))) {
                throw new InvalidBackup("unsupported format");
            }
            int schemaVersion = requireInt(root, "schemaVersion");
            if (schemaVersion > SCHEMA_VERSION) {
                return new ParseResult(Status.UNSUPPORTED_SCHEMA, null,
                        "schema " + schemaVersion);
            }
            if (schemaVersion < 1) {
                throw new InvalidBackup("invalid schema");
            }
            long createdAt = requireLong(root, "createdAt");
            if (createdAt <= 0L) {
                throw new InvalidBackup("invalid createdAt");
            }
            String appVersion = optString(root, "appVersion", 100);
            JSONArray array = root.optJSONArray("workspaces");
            if (array == null) {
                throw new InvalidBackup("missing workspaces");
            }
            if (array.length() > MAX_WORKSPACES) {
                throw new InvalidBackup("too many workspaces");
            }
            List<BackupWorkspace> workspaces = new ArrayList<>(array.length());
            Set<String> ids = new HashSet<>();
            Set<Integer> numbers = new HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    throw new InvalidBackup("invalid workspace entry");
                }
                BackupWorkspace workspace = parseWorkspace(object);
                String id = workspace.getRecord().getId();
                if (!ids.add(id)) {
                    throw new InvalidBackup("duplicate workspace id");
                }
                if (!numbers.add(workspace.getRecord().getNumber())) {
                    throw new InvalidBackup("duplicate workspace number");
                }
                workspaces.add(workspace);
            }
            // An absent section is a schema v1 backup. A damaged section never blocks
            // workspace recovery; it is reported as invalid and ignored on restore.
            AppSettingsBackup appSettings = null;
            if (root.has("appSettings") && !root.isNull("appSettings")) {
                JSONObject settingsObject = root.optJSONObject("appSettings");
                appSettings = settingsObject == null
                        ? AppSettingsBackup.invalid()
                        : AppSettingsBackup.parse(settingsObject);
            }
            return new ParseResult(Status.OK,
                    new BackupManifest(appVersion, createdAt, workspaces, appSettings), "");
        } catch (InvalidBackup e) {
            return new ParseResult(Status.INVALID_FIELDS, null, e.getMessage());
        } catch (JSONException e) {
            return new ParseResult(Status.INVALID_FIELDS, null, "invalid field");
        } catch (RuntimeException e) {
            return new ParseResult(Status.INVALID_FIELDS, null, "invalid field");
        }
    }

    @NonNull
    private static BackupWorkspace parseWorkspace(@NonNull JSONObject object)
            throws JSONException, InvalidBackup {
        String id = requireString(object, "id", 200);
        int number = requireInt(object, "number");
        if (number <= 0) {
            throw new InvalidBackup("invalid workspace number");
        }
        String name = requireString(object, "name", 500);
        String description = nullableString(object, "description", 2000);
        String type = nullableString(object, "type", 200);
        String rootUri = nullableString(object, "rootUri", 4000);
        long createdAt = requireLong(object, "createdAt");
        long modifiedAt = requireLong(object, "modifiedAt");
        long lastOpenedAt = requireLong(object, "lastOpenedAt");
        long lastVerifiedAt = requireLong(object, "lastVerifiedAt");
        if (createdAt < 0L || modifiedAt < 0L || lastOpenedAt < 0L || lastVerifiedAt < 0L) {
            throw new InvalidBackup("negative timestamp");
        }
        Map<String, String> configuration = readMap(object, "configuration");
        Map<String, String> settings = readMap(object, "settings");
        String pluginId = nullableString(object, "pluginId", 200);
        String pluginVersion = nullableString(object, "pluginVersion", 200);
        String statusName = requireString(object, "status", 50);
        WorkspaceStatus status;
        try {
            status = WorkspaceStatus.valueOf(statusName);
        } catch (IllegalArgumentException e) {
            throw new InvalidBackup("invalid status");
        }
        WorkspaceRecord record = new WorkspaceRecord(number, id, name, description, type,
                rootUri, createdAt, modifiedAt, lastOpenedAt, lastVerifiedAt,
                configuration, settings, pluginId, pluginVersion, status);

        BackupWorkspace.RootState rootState = parseEnum(BackupWorkspace.RootState.class,
                requireString(object, "rootState", 50), "invalid root state");
        BackupWorkspace.ManifestState manifestState = parseEnum(
                BackupWorkspace.ManifestState.class,
                requireString(object, "manifestState", 50), "invalid manifest state");
        String manifestJson = optString(object, "workspaceManifest",
                MAX_MANIFEST_JSON_CHARS);
        if (manifestJson.isEmpty()) {
            manifestJson = null;
        }

        List<String> warnings = new ArrayList<>();
        JSONArray warningArray = object.optJSONArray("warnings");
        if (warningArray != null) {
            for (int i = 0; i < warningArray.length() && warnings.size() < MAX_WARNINGS; i++) {
                String warning = warningArray.optString(i, "");
                if (!warning.isEmpty() && warning.length() <= 200) {
                    warnings.add(warning);
                }
            }
        }
        int redactions = object.optInt("redactions", 0);
        if (redactions < 0) {
            redactions = 0;
        }

        BackupSession session = null;
        List<BackupDraft> drafts = new ArrayList<>();
        JSONObject editor = object.optJSONObject("editor");
        if (editor != null) {
            JSONObject sessionObject = editor.optJSONObject("session");
            if (sessionObject != null) {
                session = parseSession(sessionObject);
            }
            JSONArray draftArray = editor.optJSONArray("drafts");
            if (draftArray != null) {
                Set<String> draftIds = new HashSet<>();
                for (int i = 0; i < draftArray.length() && drafts.size() < MAX_DRAFTS; i++) {
                    JSONObject draftObject = draftArray.optJSONObject(i);
                    BackupDraft draft = draftObject == null ? null : parseDraft(draftObject);
                    if (draft == null) {
                        if (!warnings.contains(BackupWorkspace.WARN_DRAFTS_PARTIAL)) {
                            warnings.add(BackupWorkspace.WARN_DRAFTS_PARTIAL);
                        }
                        continue;
                    }
                    if (!draftIds.add(draft.getDraftId())) {
                        if (!warnings.contains(BackupWorkspace.WARN_DRAFTS_PARTIAL)) {
                            warnings.add(BackupWorkspace.WARN_DRAFTS_PARTIAL);
                        }
                        continue;
                    }
                    drafts.add(draft);
                }
                if (draftArray.length() > MAX_DRAFTS
                        && !warnings.contains(BackupWorkspace.WARN_DRAFTS_PARTIAL)) {
                    warnings.add(BackupWorkspace.WARN_DRAFTS_PARTIAL);
                }
            }
        }
        return new BackupWorkspace(record, rootState, manifestState, manifestJson, session,
                drafts, warnings, redactions);
    }

    @Nullable
    private static BackupSession parseSession(@NonNull JSONObject object) {
        JSONArray array = object.optJSONArray("tabs");
        if (array == null) {
            return null;
        }
        List<BackupSession.Tab> tabs = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < array.length() && tabs.size() < MAX_TABS; i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String tabId = item.optString("tabId", "");
            String displayName = item.optString("displayName", "");
            boolean fileBacked = item.optBoolean("fileBacked", false);
            String parentTreeUri = item.optString("parentTreeUri", "");
            String fileName = item.optString("fileName", "");
            if (tabId.isEmpty() || displayName.isEmpty() || tabId.length() > 200
                    || displayName.length() > 500 || parentTreeUri.length() > 4000
                    || fileName.length() > 500) {
                continue;
            }
            if (fileBacked && (parentTreeUri.isEmpty() || fileName.isEmpty())) {
                continue;
            }
            if (!ids.add(tabId)) {
                continue;
            }
            tabs.add(new BackupSession.Tab(tabId, fileBacked, parentTreeUri, fileName,
                    displayName));
        }
        String selected = object.optString("selectedTabId", "");
        String selectedTabId = ids.contains(selected) ? selected : null;
        return new BackupSession(selectedTabId, tabs);
    }

    @Nullable
    private static BackupDraft parseDraft(@NonNull JSONObject object) {
        String draftId = object.optString("draftId", "");
        String displayName = object.optString("displayName", "");
        String parentTreeUri = object.optString("parentTreeUri", "");
        String fileName = object.optString("fileName", "");
        boolean fileBacked = object.optBoolean("fileBacked", false);
        String content = object.optString("content", "");
        String savedContent = object.optString("savedContent", "");
        int selectionStart = object.optInt("selectionStart", 0);
        int selectionEnd = object.optInt("selectionEnd", 0);
        long updatedAt = object.optLong("updatedAt", 0L);
        if (draftId.isEmpty() || draftId.length() > 200 || displayName.isEmpty()
                || displayName.length() > 500 || parentTreeUri.length() > 4000
                || fileName.length() > 500 || content.length() > MAX_DRAFT_CHARS
                || savedContent.length() > MAX_DRAFT_CHARS || selectionStart < 0
                || selectionEnd < selectionStart || updatedAt < 0L) {
            return null;
        }
        if (fileBacked && (parentTreeUri.isEmpty() || fileName.isEmpty())) {
            return null;
        }
        return new BackupDraft(draftId, fileBacked, parentTreeUri, fileName, displayName,
                content, savedContent, selectionStart, selectionEnd, updatedAt);
    }

    @NonNull
    private static Map<String, String> readMap(@NonNull JSONObject parent,
                                               @NonNull String key) throws InvalidBackup {
        JSONObject object = parent.optJSONObject(key);
        if (object == null) {
            return Collections.emptyMap();
        }
        if (object.length() > MAX_MAP_ENTRIES) {
            throw new InvalidBackup("configuration too large");
        }
        Map<String, String> result = new LinkedHashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            if (name.length() > 200) {
                throw new InvalidBackup("invalid configuration key");
            }
            Object value = object.opt(name);
            String text = value == null || value == JSONObject.NULL
                    ? "" : String.valueOf(value);
            if (text.length() > 10_000) {
                throw new InvalidBackup("configuration value too large");
            }
            result.put(name, text);
        }
        return result;
    }

    @NonNull
    private static String requireString(@NonNull JSONObject object, @NonNull String key,
                                        int maxLength) throws InvalidBackup {
        String value = nullableString(object, key, maxLength);
        if (value == null || value.isEmpty()) {
            throw new InvalidBackup("missing " + key);
        }
        return value;
    }

    @Nullable
    private static String nullableString(@NonNull JSONObject object, @NonNull String key,
                                         int maxLength) throws InvalidBackup {
        if (!object.has(key) || object.isNull(key)) {
            return null;
        }
        Object value = object.opt(key);
        if (!(value instanceof String)) {
            throw new InvalidBackup("invalid " + key);
        }
        String text = (String) value;
        if (text.length() > maxLength) {
            throw new InvalidBackup(key + " too long");
        }
        return text;
    }

    @NonNull
    private static String optString(@NonNull JSONObject object, @NonNull String key,
                                    int maxLength) {
        Object value = object.opt(key);
        if (!(value instanceof String)) {
            return "";
        }
        String text = (String) value;
        return text.length() > maxLength ? "" : text;
    }

    private static int requireInt(@NonNull JSONObject object, @NonNull String key)
            throws InvalidBackup {
        Object value = object.opt(key);
        if (!(value instanceof Number)) {
            throw new InvalidBackup("missing " + key);
        }
        double number = ((Number) value).doubleValue();
        if (number != Math.rint(number) || number > Integer.MAX_VALUE
                || number < Integer.MIN_VALUE) {
            throw new InvalidBackup("invalid " + key);
        }
        return (int) number;
    }

    private static long requireLong(@NonNull JSONObject object, @NonNull String key)
            throws InvalidBackup {
        Object value = object.opt(key);
        if (!(value instanceof Number)) {
            throw new InvalidBackup("missing " + key);
        }
        double number = ((Number) value).doubleValue();
        if (number != Math.rint(number) || number > Long.MAX_VALUE
                || number < Long.MIN_VALUE) {
            throw new InvalidBackup("invalid " + key);
        }
        return (long) number;
    }

    @NonNull
    private static <E extends Enum<E>> E parseEnum(@NonNull Class<E> type,
                                                   @NonNull String name,
                                                   @NonNull String message)
            throws InvalidBackup {
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            throw new InvalidBackup(message);
        }
    }

    private static final class InvalidBackup extends Exception {
        InvalidBackup(String message) {
            super(message);
        }
    }
}
