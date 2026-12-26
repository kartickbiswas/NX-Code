package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates manifest values before a plugin can be installed or activated: identity,
 * version format, API version field, entry-point safety, the permission set, and
 * extension declarations.
 *
 * <p>Validation is fail-fast: the first violated rule is reported as a
 * {@link PluginResult} error with developer-facing detail.
 */
public final class ManifestValidator {

    /**
     * Plugin ids double as package directory names, so they are restricted to lowercase
     * alphanumeric segments joined by {@code . _ -}. Slashes, leading dots and {@code ..}
     * are rejected, which makes every valid id a safe single path segment.
     */
    private static final String ID_PATTERN = "^[a-z0-9]+([._-][a-z0-9]+)*$";

    private static final int ID_MAX_LENGTH = 128;

    private static final String VERSION_PATTERN = "^\\d+\\.\\d+\\.\\d+([-.][A-Za-z0-9.-]+)?$";

    private static final int NAME_MAX_LENGTH = 100;
    private static final int ENTRY_POINT_MAX_LENGTH = 256;

    private static final String EXTENSION_ID_PATTERN = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$";
    private static final String PROJECT_TYPE_VALUE_PATTERN =
            "^[A-Za-z0-9][A-Za-z0-9 ._+-]{0,63}$";
    private static final int MAX_EXTENSIONS = 32;
    private static final int MAX_EXTENSION_DATA_ENTRIES = 8;
    private static final int EXTENSION_DATA_KEY_MAX_LENGTH = 64;
    private static final int EXTENSION_DATA_VALUE_MAX_LENGTH = 512;
    private static final int PROJECT_TYPE_LABEL_MAX_LENGTH = 64;

    private static final Set<String> PROJECT_TYPE_DATA_KEYS =
            java.util.Collections.unmodifiableSet(new HashSet<>(
                    java.util.Arrays.asList("type", "label")));

    /** Parses and validates manifest JSON in one step. */
    @NonNull
    public PluginResult<PluginManifest> parseAndValidate(@Nullable String json) {
        final PluginManifest manifest;
        try {
            manifest = PluginManifest.parse(json);
        } catch (PluginManifestException e) {
            return PluginResult.error(PluginError.INVALID_MANIFEST, e.getMessage());
        }
        return validate(manifest);
    }

    /** Validates an already-parsed manifest. */
    @NonNull
    public PluginResult<PluginManifest> validate(@NonNull PluginManifest manifest) {
        PluginResult<PluginManifest> idCheck = checkId(manifest.getId());
        if (!idCheck.isSuccess()) {
            return idCheck;
        }
        if (manifest.getName().length() > NAME_MAX_LENGTH) {
            return PluginResult.error(PluginError.INVALID_NAME,
                    "name exceeds " + NAME_MAX_LENGTH + " characters");
        }
        if (!manifest.getVersion().matches(VERSION_PATTERN)) {
            return PluginResult.error(PluginError.INVALID_VERSION,
                    "unsupported version format: " + manifest.getVersion());
        }
        if (manifest.getApiVersion() < 1) {
            return PluginResult.error(PluginError.INVALID_API_VERSION,
                    "apiVersion must be a positive integer, got " + manifest.getApiVersion());
        }
        PluginResult<PluginManifest> entryCheck = checkEntryPoint(manifest.getEntryPoint());
        if (!entryCheck.isSuccess()) {
            return entryCheck;
        }
        for (String permission : manifest.getPermissions()) {
            if (!PluginPermission.isKnownId(permission)) {
                return PluginResult.error(PluginError.UNKNOWN_PERMISSION,
                        "unknown permission: " + permission);
            }
        }
        return validateExtensions(manifest);
    }

    /**
     * Value rules for extension declarations. A declaration is accepted only when this
     * build both knows the point and actually consumes it; reserved points are rejected
     * rather than registered as inert "working" capabilities.
     */
    @NonNull
    private PluginResult<PluginManifest> validateExtensions(@NonNull PluginManifest manifest) {
        List<PluginManifest.Extension> extensions = manifest.getExtensions();
        if (extensions.size() > MAX_EXTENSIONS) {
            return PluginResult.error(PluginError.INVALID_EXTENSION,
                    "manifest declares more than " + MAX_EXTENSIONS + " extensions");
        }
        Set<String> seen = new HashSet<>();
        for (PluginManifest.Extension extension : extensions) {
            ExtensionPoint point = ExtensionPoint.fromId(extension.getPointId());
            if (point == null) {
                return PluginResult.error(PluginError.UNKNOWN_EXTENSION_POINT,
                        "unknown extension point: " + extension.getPointId());
            }
            if (!point.isConsumable()) {
                return PluginResult.error(PluginError.UNSUPPORTED_EXTENSION,
                        "extension point '" + point.getId()
                                + "' has no runtime consumer in this build");
            }
            if (!extension.getExtensionId().matches(EXTENSION_ID_PATTERN)) {
                return PluginResult.error(PluginError.INVALID_EXTENSION,
                        "unsafe extension id: " + extension.getExtensionId());
            }
            if (!seen.add(point.getId() + '\u0000' + extension.getExtensionId())) {
                return PluginResult.error(PluginError.INVALID_EXTENSION,
                        "duplicate extension: " + extension.getExtensionId());
            }
            Map<String, String> data = extension.getData();
            if (data.size() > MAX_EXTENSION_DATA_ENTRIES) {
                return PluginResult.error(PluginError.INVALID_EXTENSION,
                        "too many data entries for extension " + extension.getExtensionId());
            }
            for (Map.Entry<String, String> entry : data.entrySet()) {
                if (entry.getKey().length() > EXTENSION_DATA_KEY_MAX_LENGTH
                        || entry.getValue().length() > EXTENSION_DATA_VALUE_MAX_LENGTH) {
                    return PluginResult.error(PluginError.INVALID_EXTENSION,
                            "extension data entry is too large: " + entry.getKey());
                }
                if (point == ExtensionPoint.PROJECT_TYPE
                        && !PROJECT_TYPE_DATA_KEYS.contains(entry.getKey())) {
                    return PluginResult.error(PluginError.INVALID_EXTENSION,
                            "unsupported projectType data key: " + entry.getKey());
                }
            }
            if (point == ExtensionPoint.PROJECT_TYPE) {
                PluginResult<PluginManifest> projectType = validateProjectTypeData(extension);
                if (!projectType.isSuccess()) {
                    return projectType;
                }
            }
        }
        return PluginResult.ok(manifest);
    }

    @NonNull
    private PluginResult<PluginManifest> validateProjectTypeData(
            @NonNull PluginManifest.Extension extension) {
        String type = extension.getData().get("type");
        String label = extension.getData().get("label");
        if (type == null || !type.matches(PROJECT_TYPE_VALUE_PATTERN)) {
            return PluginResult.error(PluginError.INVALID_EXTENSION,
                    "projectType extension " + extension.getExtensionId()
                            + " needs a safe 'type' value");
        }
        if (isBuiltinProjectType(type)) {
            return PluginResult.error(PluginError.INVALID_EXTENSION,
                    "projectType '" + type + "' is built in and cannot be redefined");
        }
        if (label == null || label.trim().isEmpty()
                || label.length() > PROJECT_TYPE_LABEL_MAX_LENGTH
                || label.indexOf('\n') >= 0 || label.indexOf('\r') >= 0
                || label.indexOf('\0') >= 0) {
            return PluginResult.error(PluginError.INVALID_EXTENSION,
                    "projectType extension " + extension.getExtensionId()
                            + " needs a display label (max "
                            + PROJECT_TYPE_LABEL_MAX_LENGTH + " characters)");
        }
        return PluginResult.ok(null);
    }

    private static boolean isBuiltinProjectType(@NonNull String type) {
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        return normalized.equals(WorkspaceRecord.TYPE_BLANK.toLowerCase(Locale.ROOT))
                || normalized.equals(WorkspaceRecord.TYPE_WEBSITE.toLowerCase(Locale.ROOT))
                || normalized.equals(WorkspaceRecord.TYPE_ANDROID.toLowerCase(Locale.ROOT))
                || normalized.equals(WorkspaceRecord.TYPE_NODEJS.toLowerCase(Locale.ROOT))
                || normalized.equals(WorkspaceRecord.TYPE_PYTHON.toLowerCase(Locale.ROOT));
    }

    /** Validates a raw plugin id (used before any storage path is built from it). */
    @NonNull
    public PluginResult<PluginManifest> checkId(@Nullable String id) {
        if (id == null || id.length() > ID_MAX_LENGTH || !id.matches(ID_PATTERN)) {
            return PluginResult.error(PluginError.INVALID_ID,
                    "id must match " + ID_PATTERN + " (max " + ID_MAX_LENGTH
                            + " chars), got: " + id);
        }
        if (id.contains("..")) {
            return PluginResult.error(PluginError.INVALID_ID,
                    "id must not contain '..': " + id);
        }
        return PluginResult.ok(null);
    }

    public boolean isValidId(@Nullable String id) {
        return checkId(id).isSuccess();
    }

    @NonNull
    private PluginResult<PluginManifest> checkEntryPoint(@Nullable String entryPoint) {
        if (entryPoint == null || entryPoint.isEmpty()) {
            return PluginResult.ok(null);
        }
        if (entryPoint.length() > ENTRY_POINT_MAX_LENGTH) {
            return PluginResult.error(PluginError.INVALID_ENTRY_POINT,
                    "entryPoint exceeds " + ENTRY_POINT_MAX_LENGTH + " characters");
        }
        if (entryPoint.startsWith("/") || entryPoint.contains("..")
                || entryPoint.indexOf('\\') >= 0 || entryPoint.indexOf('\0') >= 0) {
            return PluginResult.error(PluginError.INVALID_ENTRY_POINT,
                    "unsafe entryPoint path: " + entryPoint);
        }
        for (int i = 0; i < entryPoint.length(); i++) {
            char c = entryPoint.charAt(i);
            boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-'
                    || c == '/';
            if (!safe) {
                return PluginResult.error(PluginError.INVALID_ENTRY_POINT,
                        "entryPoint contains unsupported character '" + c + "'");
            }
        }
        return PluginResult.ok(null);
    }
}
