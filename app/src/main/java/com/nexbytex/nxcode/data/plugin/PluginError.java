package com.nexbytex.nxcode.data.plugin;

/**
 * Stable error codes for plugin operations. The UI maps these to string resources;
 * {@code getDetail()} carries developer-facing specifics for logs and tests.
 */
public enum PluginError {
    /** The manifest is missing, not an object, or missing required fields. */
    INVALID_MANIFEST,
    /** The selected package is empty, oversized, binary, or not readable as manifest JSON. */
    INVALID_PACKAGE,
    /** The plugin id uses the namespace reserved for plugins that ship with NX Code. */
    RESERVED_ID,
    /** The installed plugin package file is absent. */
    MISSING_PACKAGE,
    /** The candidate package is older than the installed version. */
    VERSION_DOWNGRADE,
    /** The plugin id is malformed or unsafe for storage paths. */
    INVALID_ID,
    /** The plugin name is empty or too long. */
    INVALID_NAME,
    /** The version string is not a supported version format. */
    INVALID_VERSION,
    /** The API version field is missing or not a positive integer. */
    INVALID_API_VERSION,
    /** The entry point is malformed or references an unsafe path. */
    INVALID_ENTRY_POINT,
    /** The manifest declares a permission that is not part of the known permission set. */
    UNKNOWN_PERMISSION,
    /** The manifest declares an extension point this build does not know. */
    UNKNOWN_EXTENSION_POINT,
    /** The extension point is known but has no runtime consumer in this build. */
    UNSUPPORTED_EXTENSION,
    /** An extension declaration is malformed, unsafe, duplicated or uses unknown data keys. */
    INVALID_EXTENSION,
    /** The manifest API version is outside the supported range for this build. */
    INCOMPATIBLE_API,
    /** A plugin with this id is already installed. */
    ALREADY_INSTALLED,
    /** No plugin with this id exists. */
    NOT_FOUND,
    /** Built-in or essential plugins cannot be disabled or uninstalled. */
    BUILT_IN_PROTECTED,
    /** The stored package no longer matches its recorded hash. */
    INTEGRITY_FAILED,
    /** Plugin activation failed; the plugin is left in an error state. */
    ACTIVATION_FAILED,
    /** Package or metadata storage failed. */
    STORAGE_FAILED,
    /** The plugin exists but is currently disabled. */
    PLUGIN_DISABLED,
    /** The plugin does not hold the required granted permission. */
    PERMISSION_DENIED,
    /** A path argument is unsafe (traversal, absolute, or empty). */
    INVALID_PATH,
    /** The requested workspace file is missing or unreadable. */
    READ_FAILED;
}
