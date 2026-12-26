package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.workspace.TimeSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Plugin lifecycle orchestrator: discovery of built-ins, install, enable, disable,
 * uninstall, permission grants, and startup restore of registered extensions.
 *
 * <p>Design rules:
 * <ul>
 *   <li>Untrusted by default — installed community plugins start disabled with zero
 *       permission grants.</li>
 *   <li>Every plugin operation is isolated: a failure on one plugin records an error on
 *       that record only and never corrupts registry state of others.</li>
 *   <li>Built-in plugins cannot be uninstalled; essential plugins cannot be disabled.</li>
 *   <li>Disabling or uninstalling always removes the plugin's extension contributions
 *       and (on uninstall) its permission grants and package files.</li>
 * </ul>
 *
 * <p>Threading: synchronous and main-thread safe (SharedPreferences-backed metadata,
 * in-memory extension registry). All access goes through this class.
 */
public final class PluginManager {

    private final PluginRegistry registry;
    private final PluginStorage storage;
    private final ExtensionRegistry extensions;
    private final PluginRuntime runtime;
    private final List<PluginRecord> builtinTemplates;
    private final TimeSource timeSource;

    private final ManifestValidator validator = new ManifestValidator();
    private final PluginCompatibilityChecker compatibility = new PluginCompatibilityChecker();
    private final PluginPermissionManager permissions = new PluginPermissionManager();
    private final PluginVersionComparator versions = new PluginVersionComparator();

    public PluginManager(@NonNull PluginRegistry registry,
                         @NonNull PluginStorage storage,
                         @NonNull ExtensionRegistry extensions,
                         @NonNull PluginRuntime runtime,
                         @NonNull List<PluginRecord> builtinTemplates,
                         @NonNull TimeSource timeSource) {
        this.registry = registry;
        this.storage = storage;
        this.extensions = extensions;
        this.runtime = runtime;
        this.builtinTemplates = new ArrayList<>(builtinTemplates);
        this.timeSource = timeSource;
    }

    /**
     * Startup restore: loads persisted metadata, (re)seeds built-ins without clobbering
     * runtime state, and re-registers extensions for every enabled plugin. Failures are
     * recorded per plugin and do not abort startup.
     */
    public void init() {
        registry.load();
        for (PluginRecord template : builtinTemplates) {
            ensureBuiltin(template);
        }
        for (PluginRecord record : registry.getAll()) {
            if (!record.isEnabled()) {
                continue;
            }
            if (!verifyInstalledPackage(record)) {
                // Never activate from a package that no longer matches its recorded hash.
                registry.put(record.buildUpon()
                        .enabled(false)
                        .error("package integrity check failed; plugin disabled")
                        .build());
                continue;
            }
            PluginResult<Void> activation = runtime.activate(record);
            if (activation.isSuccess()) {
                if (record.getError() != null) {
                    registry.put(record.buildUpon().error(null).build());
                }
            } else {
                registry.put(record.buildUpon().error(activation.getDetail()).build());
            }
        }
    }

    // ------------------------------------------------------------------ queries

    @NonNull
    public List<PluginRecord> getAll() {
        return registry.getAll();
    }

    @Nullable
    public PluginRecord find(@Nullable String pluginId) {
        return registry.find(pluginId);
    }

    @NonNull
    public ExtensionRegistry getExtensionRegistry() {
        return extensions;
    }

    /** True when the plugin has a package file on disk (built-ins have none). */
    public boolean hasPackage(@NonNull String pluginId) {
        return storage.hasPackage(pluginId);
    }

    /** True when a community package still hashes to the installed record's value. */
    public boolean isPackageIntact(@NonNull String pluginId) {
        PluginRecord record = registry.find(pluginId);
        return record != null
                && record.getType() == PluginType.COMMUNITY
                && record.getPackageHash() != null
                && storage.verifyPackage(pluginId, record.getPackageHash());
    }

    // ---------------------------------------------------------------- lifecycle

    /**
     * Installs a community plugin from package manifest JSON: validates identity, values,
     * compatibility and permission set; stores the package atomically; registers the
     * record disabled with zero grants (untrusted until explicitly enabled). A registry
     * persistence failure removes the just-written package so no partial install remains.
     */
    @NonNull
    public PluginResult<String> install(@NonNull String manifestJson) {
        PluginResult<PluginManifest> validation = validator.parseAndValidate(manifestJson);
        if (!validation.isSuccess()) {
            return PluginResult.error(validation.getError(), validation.getDetail());
        }
        PluginResult<PluginManifest> preflight = preflightInstall(validation.getData());
        if (!preflight.isSuccess()) {
            return PluginResult.error(preflight.getError(), preflight.getDetail());
        }
        PluginManifest manifest = preflight.getData();
        PluginResult<Void> written = storage.writePackage(manifest.getId(), manifestJson);
        if (!written.isSuccess()) {
            return PluginResult.error(written.getError(), written.getDetail());
        }
        long now = timeSource.now();
        PluginRecord record = new PluginRecord.Builder()
                .id(manifest.getId())
                .name(manifest.getName())
                .description(manifest.getDescription())
                .version(manifest.getVersion())
                .apiVersion(manifest.getApiVersion())
                .type(PluginType.COMMUNITY)
                .entryPoint(manifest.getEntryPoint())
                .declaredPermissions(manifest.getPermissions())
                .grantedPermissions(Collections.emptyList())
                .enabled(false)
                .essential(false)
                .packageHash(storage.sha256(manifestJson))
                .installedAt(now)
                .updatedAt(now)
                .build();
        try {
            registry.put(record);
        } catch (RuntimeException e) {
            // Registry persistence failed after the in-memory insert: drop both sides so
            // the plugin is either fully installed or not installed at all.
            try {
                registry.load();
            } catch (RuntimeException ignored) {
                // Best effort; the package is still removed below.
            }
            storage.deletePackage(record.getId());
            return PluginResult.error(PluginError.STORAGE_FAILED,
                    "could not persist plugin registry: " + e.getMessage());
        }
        return PluginResult.ok(record.getId());
    }

    /**
     * Read-only checks that must pass before a package is written: the manifest itself,
     * community type, duplicate/built-in id collisions, reserved built-in namespace, and
     * API compatibility. Used by {@link #install(String)} and by the install UI so the
     * user sees validation problems before consenting.
     */
    @NonNull
    public PluginResult<PluginManifest> preflightInstall(@NonNull PluginManifest manifest) {
        PluginResult<PluginManifest> validation = validator.validate(manifest);
        if (!validation.isSuccess()) {
            return validation;
        }
        if (manifest.getType() != PluginType.COMMUNITY) {
            return PluginResult.error(PluginError.INVALID_MANIFEST,
                    "built-in plugins ship with NX Code and cannot be installed: "
                            + manifest.getId());
        }
        if (registry.find(manifest.getId()) != null) {
            return PluginResult.error(PluginError.ALREADY_INSTALLED,
                    "plugin already installed: " + manifest.getId());
        }
        if (isReservedId(manifest.getId())) {
            return PluginResult.error(PluginError.RESERVED_ID,
                    "plugin id is reserved for a built-in plugin: " + manifest.getId());
        }
        PluginResult<Void> compat = compatibility.ensureCompatible(manifest.getApiVersion());
        if (!compat.isSuccess()) {
            return PluginResult.error(compat.getError(), compat.getDetail());
        }
        return PluginResult.ok(manifest);
    }

    /**
     * Read-only checks for replacing an installed community plugin. The existing package
     * must still be present and match its recorded hash, the new manifest must remain
     * compatible, and downgrades are refused. Nothing is modified.
     */
    @NonNull
    public PluginResult<PluginManifest> preflightUpdate(@NonNull PluginManifest manifest) {
        PluginResult<PluginManifest> validation = validator.validate(manifest);
        if (!validation.isSuccess()) {
            return validation;
        }
        if (manifest.getType() != PluginType.COMMUNITY) {
            return PluginResult.error(PluginError.INVALID_MANIFEST,
                    "updates must be community plugin packages: " + manifest.getId());
        }
        PluginRecord current = registry.find(manifest.getId());
        if (current == null) {
            return PluginResult.error(PluginError.NOT_FOUND,
                    "no installed plugin: " + manifest.getId());
        }
        if (current.getType() != PluginType.COMMUNITY) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "built-in plugins cannot be updated: " + manifest.getId());
        }
        if (isReservedId(manifest.getId())) {
            return PluginResult.error(PluginError.RESERVED_ID,
                    "plugin id is reserved for a built-in plugin: " + manifest.getId());
        }
        PluginResult<Void> compat = compatibility.ensureCompatible(manifest.getApiVersion());
        if (!compat.isSuccess()) {
            return PluginResult.error(compat.getError(), compat.getDetail());
        }
        if (!storage.hasPackage(current.getId())) {
            return PluginResult.error(PluginError.MISSING_PACKAGE,
                    "installed package is missing: " + current.getId());
        }
        if (current.getPackageHash() == null
                || !storage.verifyPackage(current.getId(), current.getPackageHash())) {
            return PluginResult.error(PluginError.INTEGRITY_FAILED,
                    "installed package does not match its recorded hash: " + current.getId());
        }
        if (versions.isDowngrade(manifest.getVersion(), current.getVersion())) {
            return PluginResult.error(PluginError.VERSION_DOWNGRADE,
                    "package version " + manifest.getVersion() + " is older than installed "
                            + current.getVersion());
        }
        return PluginResult.ok(manifest);
    }

    /**
     * Replaces an installed community plugin package in place.
     *
     * <p>The new package is written atomically over the old one. If the plugin is enabled,
     * its contributions are moved to the new manifest before the registry record changes;
     * any activation or persistence failure restores the previous package and re-activates
     * the previous contributions. Existing grants are retained only for permissions the new
     * manifest still declares, and newly declared permissions start ungranted.
     */
    @NonNull
    public PluginResult<String> update(@NonNull String manifestJson) {
        PluginResult<PluginManifest> validation = validator.parseAndValidate(manifestJson);
        if (!validation.isSuccess()) {
            return PluginResult.error(validation.getError(), validation.getDetail());
        }
        PluginResult<PluginManifest> preflight = preflightUpdate(validation.getData());
        if (!preflight.isSuccess()) {
            return PluginResult.error(preflight.getError(), preflight.getDetail());
        }
        PluginManifest manifest = preflight.getData();
        PluginRecord previous = registry.find(manifest.getId());
        if (previous == null) {
            return PluginResult.error(PluginError.NOT_FOUND,
                    "no installed plugin: " + manifest.getId());
        }
        String previousPackage = storage.readPackage(manifest.getId());
        if (previousPackage == null) {
            return PluginResult.error(PluginError.MISSING_PACKAGE,
                    "installed package is missing: " + manifest.getId());
        }

        List<String> retainedGrants = new ArrayList<>();
        for (String grant : previous.getGrantedPermissions()) {
            if (manifest.getPermissions().contains(grant)) {
                retainedGrants.add(grant);
            }
        }
        long now = timeSource.now();
        PluginRecord updated = new PluginRecord.Builder()
                .id(manifest.getId())
                .name(manifest.getName())
                .description(manifest.getDescription())
                .version(manifest.getVersion())
                .apiVersion(manifest.getApiVersion())
                .type(PluginType.COMMUNITY)
                .entryPoint(manifest.getEntryPoint())
                .declaredPermissions(manifest.getPermissions())
                .grantedPermissions(retainedGrants)
                .enabled(previous.isEnabled())
                .essential(false)
                .packageHash(storage.sha256(manifestJson))
                .installedAt(previous.getInstalledAt())
                .updatedAt(now)
                .build();

        PluginResult<Void> written = storage.writePackage(manifest.getId(), manifestJson);
        if (!written.isSuccess()) {
            return PluginResult.error(written.getError(), written.getDetail());
        }

        if (previous.isEnabled()) {
            PluginResult<Void> rewired = rewireRuntime(previous, updated);
            if (!rewired.isSuccess()) {
                restoreRuntime(previous, previousPackage);
                return PluginResult.error(rewired.getError(), rewired.getDetail());
            }
        } else {
            // Defensive: a disabled record must not leave stale contributions behind.
            extensions.unregisterPlugin(manifest.getId());
        }

        try {
            registry.put(updated);
        } catch (RuntimeException e) {
            try {
                registry.load();
            } catch (RuntimeException ignored) {
                // Best effort: the previous package is still restored below.
            }
            restoreRuntime(previous, previousPackage);
            return PluginResult.error(PluginError.STORAGE_FAILED,
                    "could not persist plugin update: " + e.getMessage());
        }
        return PluginResult.ok(updated.getId());
    }

    /**
     * Moves an enabled plugin from its previous contributions to the updated ones. The
     * package is already the new one when this runs, so activation reads the new manifest.
     */
    @NonNull
    private PluginResult<Void> rewireRuntime(@NonNull PluginRecord previous,
                                             @NonNull PluginRecord updated) {
        PluginResult<Void> deactivation = runtime.deactivate(previous.getId());
        if (!deactivation.isSuccess()) {
            return deactivation;
        }
        return runtime.activate(updated);
    }

    /** Best-effort rollback: restore the old package, then re-activate the old record. */
    private void restoreRuntime(@NonNull PluginRecord previous, @NonNull String previousPackage) {
        if (!storage.writePackage(previous.getId(), previousPackage).isSuccess()) {
            return;
        }
        runtime.deactivate(previous.getId());
        if (previous.isEnabled()) {
            runtime.activate(previous);
        }
    }

    /**
     * Enables a plugin: compatibility re-check, package integrity verification, then
     * runtime activation (extension registration). On failure the record keeps
     * {@code enabled=false} and stores the error detail.
     */
    @NonNull
    public PluginResult<Void> enable(@NonNull String pluginId) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.isEnabled()) {
            return PluginResult.ok(null);
        }
        PluginResult<Void> compat = compatibility.ensureCompatible(record.getApiVersion());
        if (!compat.isSuccess()) {
            registry.put(record.buildUpon().error(compat.getDetail()).build());
            return PluginResult.error(compat.getError(), compat.getDetail());
        }
        if (!verifyInstalledPackage(record)) {
            String detail = "package integrity check failed for " + pluginId;
            registry.put(record.buildUpon().error(detail).build());
            return PluginResult.error(PluginError.INTEGRITY_FAILED, detail);
        }
        PluginResult<Void> activation = runtime.activate(record);
        if (!activation.isSuccess()) {
            registry.put(record.buildUpon().error(activation.getDetail()).build());
            return activation;
        }
        registry.put(record.buildUpon()
                .enabled(true)
                .error(null)
                .updatedAt(timeSource.now())
                .build());
        return PluginResult.ok(null);
    }

    /**
     * Disables a plugin: removes its extension contributions. The plugin keeps its
     * record, package and grants, but every access path checks {@code enabled} first.
     */
    @NonNull
    public PluginResult<Void> disable(@NonNull String pluginId) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.isEssential()) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "essential plugin cannot be disabled: " + pluginId);
        }
        if (!record.isEnabled()) {
            return PluginResult.ok(null);
        }
        PluginResult<Void> deactivation = runtime.deactivate(pluginId);
        if (!deactivation.isSuccess()) {
            registry.put(record.buildUpon().error(deactivation.getDetail()).build());
            return deactivation;
        }
        registry.put(record.buildUpon()
                .enabled(false)
                .error(null)
                .updatedAt(timeSource.now())
                .build());
        return PluginResult.ok(null);
    }

    /**
     * Uninstalls a plugin: deactivates it, removes every extension contribution,
     * revokes all permission grants, deletes package files and drops the record.
     * Built-in plugins are refused. Only the plugin's own app-private package directory
     * is removed; workspace and user files are never touched. If the package cannot be
     * deleted the record is kept (disabled, with an error) so the user can retry.
     */
    @NonNull
    public PluginResult<Void> uninstall(@NonNull String pluginId) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.getType() == PluginType.BUILT_IN) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "built-in plugins cannot be uninstalled: " + pluginId);
        }
        if (record.isEnabled()) {
            PluginResult<Void> deactivation = runtime.deactivate(pluginId);
            if (!deactivation.isSuccess()) {
                registry.put(record.buildUpon().error(deactivation.getDetail()).build());
                return deactivation;
            }
        }
        // Defensive second sweep: cleanup must be reliable even if the runtime state
        // and the record disagree.
        extensions.unregisterPlugin(pluginId);
        if (!storage.deletePackage(pluginId)) {
            registry.put(record.buildUpon()
                    .enabled(false)
                    .error("could not remove plugin package files")
                    .updatedAt(timeSource.now())
                    .build());
            return PluginResult.error(PluginError.STORAGE_FAILED,
                    "could not remove plugin package for " + pluginId);
        }
        registry.remove(pluginId);
        return PluginResult.ok(null);
    }

    // ---------------------------------------------------------------- permissions

    /**
     * Grants or revokes one permission the plugin actually declared. The change is
     * persisted synchronously, and {@link PluginContext} reloads the record on every API
     * call, so a revocation blocks the next operation immediately.
     *
     * <p>Data-only contributions are not permission-gated in this build, so revoking a
     * grant never has to deactivate them. Permissions without a live API consumer
     * ({@code workspace.write}, {@code workspace.create}, {@code terminal.execute},
     * {@code network.access}) are recorded but cannot be exercised.
     */
    @NonNull
    public PluginResult<Void> setPermissionGranted(@NonNull String pluginId,
                                                   @NonNull PluginPermission permission,
                                                   boolean granted) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.getType() == PluginType.BUILT_IN) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "built-in plugin permissions cannot be changed: " + pluginId);
        }
        if (!record.hasDeclaredPermission(permission.getId())) {
            return PluginResult.error(PluginError.PERMISSION_DENIED,
                    pluginId + " does not declare " + permission.getId());
        }
        PluginRecord updated = granted
                ? permissions.grant(record, Collections.singletonList(permission))
                : permissions.revoke(record, permission);
        if (updated.equals(record)) {
            return PluginResult.ok(null);
        }
        return persistUpdated(updated.buildUpon().updatedAt(timeSource.now()).build(),
                "permission change");
    }

    /** Grants the requested permissions that the plugin actually declared. */
    @NonNull
    public PluginResult<Void> grantPermissions(@NonNull String pluginId,
                                               @NonNull Collection<PluginPermission> requested) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.getType() == PluginType.BUILT_IN) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "built-in plugin permissions cannot be changed: " + pluginId);
        }
        PluginRecord updated = permissions.grant(record, requested);
        if (!updated.equals(record)) {
            return persistUpdated(updated.buildUpon().updatedAt(timeSource.now()).build(),
                    "permission grant");
        }
        return PluginResult.ok(null);
    }

    /** Revokes every grant held by the plugin (revocation support for consent UIs). */
    @NonNull
    public PluginResult<Void> revokeAllPermissions(@NonNull String pluginId) {
        PluginRecord record = registry.find(pluginId);
        if (record == null) {
            return PluginResult.error(PluginError.NOT_FOUND, "no plugin: " + pluginId);
        }
        if (record.getType() == PluginType.BUILT_IN) {
            return PluginResult.error(PluginError.BUILT_IN_PROTECTED,
                    "built-in plugin permissions cannot be changed: " + pluginId);
        }
        PluginRecord updated = permissions.revokeAll(record);
        if (!updated.equals(record)) {
            return persistUpdated(updated.buildUpon().updatedAt(timeSource.now()).build(),
                    "permission revocation");
        }
        return PluginResult.ok(null);
    }

    @NonNull
    public PluginPermissionManager getPermissionManager() {
        return permissions;
    }

    /** Persists a record change and rolls the in-memory registry back if it fails. */
    @NonNull
    private PluginResult<Void> persistUpdated(@NonNull PluginRecord record,
                                              @NonNull String operation) {
        try {
            registry.put(record);
            return PluginResult.ok(null);
        } catch (RuntimeException e) {
            try {
                registry.load();
            } catch (RuntimeException ignored) {
                // Best effort: the operation is reported as failed either way.
            }
            return PluginResult.error(PluginError.STORAGE_FAILED,
                    "could not persist " + operation + ": " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- internals

    /**
     * Seeds or refreshes a built-in record. Existing runtime state (enabled, error,
     * installedAt) is preserved so a restart never flips user-visible state; built-ins
     * are always essential, enabled, permission-free and package-less.
     */
    private void ensureBuiltin(@NonNull PluginRecord template) {
        PluginRecord existing = registry.find(template.getId());
        if (existing == null) {
            registry.put(template);
            return;
        }
        if (existing.getType() != PluginType.BUILT_IN) {
            // A forged/tampered record must not shadow the built-in: restore the template.
            registry.put(template);
            return;
        }
        PluginRecord merged = existing.buildUpon()
                .name(template.getName())
                .description(template.getDescription())
                .version(template.getVersion())
                .apiVersion(template.getApiVersion())
                .type(PluginType.BUILT_IN)
                .entryPoint(template.getEntryPoint())
                .declaredPermissions(template.getDeclaredPermissions())
                .grantedPermissions(Collections.emptyList())
                .enabled(true)
                .essential(true)
                .packageHash(null)
                .build();
        if (!merged.equals(existing)) {
            registry.put(merged);
        }
    }

    /** Built-ins need no package; community plugins must match their recorded hash. */
    private boolean verifyInstalledPackage(@NonNull PluginRecord record) {
        if (record.getType() != PluginType.COMMUNITY) {
            return true;
        }
        String expectedHash = record.getPackageHash();
        return expectedHash != null && storage.verifyPackage(record.getId(), expectedHash);
    }

    /** The {@code builtin.*} namespace and every shipped plugin id are unreachable for installs. */
    private boolean isReservedId(@NonNull String pluginId) {
        if (pluginId.equals("builtin") || pluginId.startsWith("builtin.")) {
            return true;
        }
        for (PluginRecord template : builtinTemplates) {
            if (template.getId().equals(pluginId)) {
                return true;
            }
        }
        return false;
    }
}
