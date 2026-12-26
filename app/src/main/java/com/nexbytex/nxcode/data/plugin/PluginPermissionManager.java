package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Permission rules for plugins: grants are only ever recorded for permissions the plugin
 * actually declared, and a permission counts as held only when it is both declared and
 * granted. Whether the plugin is currently enabled is enforced separately by
 * {@link PluginContext} / {@link PluginManager}.
 */
public final class PluginPermissionManager {

    /** True when the record declares and was granted the permission. */
    public boolean isGranted(@NonNull PluginRecord record, @NonNull PluginPermission permission) {
        String id = permission.getId();
        return record.hasDeclaredPermission(id) && record.hasGrantedPermission(id);
    }

    /** Returns a copy of the record with the given permissions granted (declared only). */
    @NonNull
    public PluginRecord grant(@NonNull PluginRecord record,
                              @NonNull Collection<PluginPermission> requested) {
        Set<String> granted = new LinkedHashSet<>(record.getGrantedPermissions());
        for (PluginPermission permission : requested) {
            if (record.hasDeclaredPermission(permission.getId())) {
                granted.add(permission.getId());
            }
        }
        return record.buildUpon()
                .grantedPermissions(new ArrayList<>(granted))
                .build();
    }

    /** Returns a copy of the record with the given permission revoked. */
    @NonNull
    public PluginRecord revoke(@NonNull PluginRecord record,
                               @NonNull PluginPermission permission) {
        List<String> granted = new ArrayList<>(record.getGrantedPermissions());
        granted.remove(permission.getId());
        return record.buildUpon().grantedPermissions(granted).build();
    }

    /** Returns a copy of the record with every grant removed (used on uninstall). */
    @NonNull
    public PluginRecord revokeAll(@NonNull PluginRecord record) {
        return record.buildUpon().grantedPermissions(new ArrayList<>()).build();
    }

    /** Declared permissions parsed into the known set, skipping unknown identifiers. */
    @NonNull
    public List<PluginPermission> declaredOf(@NonNull PluginRecord record) {
        List<PluginPermission> declared = new ArrayList<>();
        for (String id : record.getDeclaredPermissions()) {
            PluginPermission permission = PluginPermission.fromId(id);
            if (permission != null) {
                declared.add(permission);
            }
        }
        return declared;
    }
}
