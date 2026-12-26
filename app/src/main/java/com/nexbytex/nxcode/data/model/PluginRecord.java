package com.nexbytex.nxcode.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.plugin.PluginApiVersion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Installed-plugin metadata and state. Immutable; use {@link #buildUpon()} for updates.
 *
 * <p>Permission identifiers are stored as strings ({@code workspace.read}, ...) so the
 * record stays a plain persistence model; the known permission set lives in
 * {@link com.nexbytex.nxcode.data.plugin.PluginPermission}.
 */
public final class PluginRecord {

    private final String id;
    private final String name;
    private final String description;
    private final String version;
    private final int apiVersion;
    private final PluginType type;
    private final String entryPoint;
    private final List<String> declaredPermissions;
    private final List<String> grantedPermissions;
    private final boolean enabled;
    private final boolean essential;
    private final String error;
    private final String packageHash;
    private final long installedAt;
    private final long updatedAt;

    private PluginRecord(Builder builder) {
        this.id = builder.id;
        this.name = builder.name;
        this.description = builder.description;
        this.version = builder.version;
        this.apiVersion = builder.apiVersion;
        this.type = builder.type;
        this.entryPoint = builder.entryPoint;
        this.declaredPermissions = Collections.unmodifiableList(
                new ArrayList<>(builder.declaredPermissions));
        this.grantedPermissions = Collections.unmodifiableList(
                new ArrayList<>(builder.grantedPermissions));
        this.enabled = builder.enabled;
        this.essential = builder.essential;
        this.error = builder.error;
        this.packageHash = builder.packageHash;
        this.installedAt = builder.installedAt;
        this.updatedAt = builder.updatedAt;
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
    public List<String> getDeclaredPermissions() {
        return declaredPermissions;
    }

    @NonNull
    public List<String> getGrantedPermissions() {
        return grantedPermissions;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Essential plugins cannot be disabled; built-ins cannot be uninstalled. */
    public boolean isEssential() {
        return essential;
    }

    /** Last activation/operation failure detail, or null when healthy. */
    @Nullable
    public String getError() {
        return error;
    }

    /** SHA-256 of the installed package manifest, or null for built-ins. */
    @Nullable
    public String getPackageHash() {
        return packageHash;
    }

    public long getInstalledAt() {
        return installedAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public boolean hasDeclaredPermission(@NonNull String permissionId) {
        return declaredPermissions.contains(permissionId);
    }

    public boolean hasGrantedPermission(@NonNull String permissionId) {
        return grantedPermissions.contains(permissionId);
    }

    @NonNull
    public Builder buildUpon() {
        return new Builder(this);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PluginRecord)) {
            return false;
        }
        PluginRecord that = (PluginRecord) o;
        return apiVersion == that.apiVersion
                && enabled == that.enabled
                && essential == that.essential
                && installedAt == that.installedAt
                && updatedAt == that.updatedAt
                && id.equals(that.id)
                && name.equals(that.name)
                && description.equals(that.description)
                && version.equals(that.version)
                && type == that.type
                && entryPoint.equals(that.entryPoint)
                && declaredPermissions.equals(that.declaredPermissions)
                && grantedPermissions.equals(that.grantedPermissions)
                && Objects.equals(error, that.error)
                && Objects.equals(packageHash, that.packageHash);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, description, version, apiVersion, type, entryPoint,
                declaredPermissions, grantedPermissions, enabled, essential, error, packageHash,
                installedAt, updatedAt);
    }

    @NonNull
    @Override
    public String toString() {
        return "PluginRecord{" + id + " v" + version + " " + type
                + (enabled ? " enabled" : " disabled")
                + (essential ? " essential" : "")
                + (error != null ? " error=" + error : "") + "}";
    }

    public static final class Builder {
        private String id = "";
        private String name = "";
        private String description = "";
        private String version = "";
        private int apiVersion = PluginApiVersion.CURRENT;
        private PluginType type = PluginType.COMMUNITY;
        private String entryPoint = "";
        private List<String> declaredPermissions = new ArrayList<>();
        private List<String> grantedPermissions = new ArrayList<>();
        private boolean enabled;
        private boolean essential;
        private String error;
        private String packageHash;
        private long installedAt;
        private long updatedAt;

        public Builder() {
        }

        public Builder(@NonNull PluginRecord source) {
            this.id = source.id;
            this.name = source.name;
            this.description = source.description;
            this.version = source.version;
            this.apiVersion = source.apiVersion;
            this.type = source.type;
            this.entryPoint = source.entryPoint;
            this.declaredPermissions = new ArrayList<>(source.declaredPermissions);
            this.grantedPermissions = new ArrayList<>(source.grantedPermissions);
            this.enabled = source.enabled;
            this.essential = source.essential;
            this.error = source.error;
            this.packageHash = source.packageHash;
            this.installedAt = source.installedAt;
            this.updatedAt = source.updatedAt;
        }

        public Builder id(@NonNull String value) {
            this.id = value;
            return this;
        }

        public Builder name(@NonNull String value) {
            this.name = value;
            return this;
        }

        public Builder description(@NonNull String value) {
            this.description = value;
            return this;
        }

        public Builder version(@NonNull String value) {
            this.version = value;
            return this;
        }

        public Builder apiVersion(int value) {
            this.apiVersion = value;
            return this;
        }

        public Builder type(@NonNull PluginType value) {
            this.type = value;
            return this;
        }

        public Builder entryPoint(@NonNull String value) {
            this.entryPoint = value;
            return this;
        }

        public Builder declaredPermissions(@NonNull List<String> value) {
            this.declaredPermissions = new ArrayList<>(value);
            return this;
        }

        public Builder grantedPermissions(@NonNull List<String> value) {
            this.grantedPermissions = new ArrayList<>(value);
            return this;
        }

        public Builder enabled(boolean value) {
            this.enabled = value;
            return this;
        }

        public Builder essential(boolean value) {
            this.essential = value;
            return this;
        }

        public Builder error(String value) {
            this.error = value;
            return this;
        }

        public Builder packageHash(String value) {
            this.packageHash = value;
            return this;
        }

        public Builder installedAt(long value) {
            this.installedAt = value;
            return this;
        }

        public Builder updatedAt(long value) {
            this.updatedAt = value;
            return this;
        }

        @NonNull
        public PluginRecord build() {
            return new PluginRecord(this);
        }
    }
}
