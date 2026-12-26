package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

/**
 * Scoped access to NX Code APIs for a single plugin — the only surface a plugin is
 * ever handed. Every operation:
 *
 * <ol>
 *   <li>loads the plugin's current record (so disabled/uninstalled state is always
 *       enforced),</li>
 *   <li>requires the plugin to be enabled,</li>
 *   <li>requires the relevant granted permission,</li>
 *   <li>applies path-safety rules (no traversal, no absolute paths, single safe
 *       segment under the workspace root).</li>
 * </ol>
 *
 * <p>There is intentionally no write/execute surface in v1: {@code workspace.read} file
 * access is the only capability exposed, and only plugins granted it can call.
 */
public final class PluginContext {

    /** Lookups the live record for a plugin id (backed by {@link PluginRegistry}). */
    public interface RecordSource {
        @Nullable
        PluginRecord find(@NonNull String pluginId);
    }

    private final String pluginId;
    private final RecordSource recordSource;
    private final PluginPermissionManager permissionManager;
    private final WorkspaceStorage storage;

    public PluginContext(@NonNull String pluginId,
                         @NonNull RecordSource recordSource,
                         @NonNull PluginPermissionManager permissionManager,
                         @NonNull WorkspaceStorage storage) {
        this.pluginId = pluginId;
        this.recordSource = recordSource;
        this.permissionManager = permissionManager;
        this.storage = storage;
    }

    @NonNull
    public String getPluginId() {
        return pluginId;
    }

    /** Whether the plugin is enabled, API-compatible and holds the permission grant. */
    public boolean hasPermission(@NonNull PluginPermission permission) {
        PluginRecord record = recordSource.find(pluginId);
        return record != null
                && record.isEnabled()
                && PluginApiVersion.isSupported(record.getApiVersion())
                && permissionManager.isGranted(record, permission);
    }

    /**
     * Reads a UTF-8 file directly under the workspace root on behalf of the plugin.
     *
     * @param treeUri workspace root (content:// tree URI)
     * @param fileName single file name under the root; traversal, separators, absolute
     *                 paths and empty names are rejected as {@link PluginError#INVALID_PATH}
     */
    @NonNull
    public PluginResult<String> readFile(@NonNull String treeUri, @NonNull String fileName) {
        PluginRecord record = recordSource.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "plugin not installed: " + pluginId);
        }
        if (!record.isEnabled()) {
            return PluginResult.error(PluginError.PLUGIN_DISABLED,
                    "plugin is disabled: " + pluginId);
        }
        if (!PluginApiVersion.isSupported(record.getApiVersion())) {
            return PluginResult.error(PluginError.INCOMPATIBLE_API,
                    pluginId + " targets API v" + record.getApiVersion()
                            + "; this build supports v" + PluginApiVersion.MIN_SUPPORTED
                            + "-v" + PluginApiVersion.CURRENT);
        }
        if (!permissionManager.isGranted(record, PluginPermission.WORKSPACE_READ)) {
            return PluginResult.error(PluginError.PERMISSION_DENIED,
                    pluginId + " lacks workspace.read");
        }
        PluginResult<Void> pathCheck = checkFileName(fileName);
        if (!pathCheck.isSuccess()) {
            return PluginResult.error(pathCheck.getError(), pathCheck.getDetail());
        }
        String content;
        try {
            content = storage.readFile(treeUri, fileName);
        } catch (RuntimeException e) {
            return PluginResult.error(PluginError.READ_FAILED, e.getMessage());
        }
        if (content == null) {
            return PluginResult.error(PluginError.READ_FAILED,
                    "missing or unreadable file: " + fileName);
        }
        return PluginResult.ok(content);
    }

    /** True when the file name is a safe single segment under the workspace root. */
    public static boolean isSafeFileName(@Nullable String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return false;
        }
        if (fileName.equals(".") || fileName.equals("..")) {
            return false;
        }
        if (fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0
                || fileName.indexOf('\0') >= 0) {
            return false;
        }
        return true;
    }

    @NonNull
    private PluginResult<Void> checkFileName(@NonNull String fileName) {
        if (!isSafeFileName(fileName)) {
            return PluginResult.error(PluginError.INVALID_PATH,
                    "unsafe file name: '" + fileName + "'");
        }
        return PluginResult.ok(null);
    }
}
