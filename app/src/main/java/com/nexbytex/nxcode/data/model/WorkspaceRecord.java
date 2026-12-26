package com.nexbytex.nxcode.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class WorkspaceRecord {

    public static final String TYPE_WEBSITE = "Website";
    public static final String TYPE_ANDROID = "Android";
    public static final String TYPE_BLANK = "Blank";
    public static final String TYPE_NODEJS = "Node.js";
    public static final String TYPE_PYTHON = "Python";

    private final int number;
    private final String id;
    private final String name;
    private final String description;
    private final String type;
    private final String rootUri;
    private final long createdAt;
    private final long modifiedAt;
    private final long lastOpenedAt;
    private final long lastVerifiedAt;
    private final Map<String, String> configuration;
    private final Map<String, String> settings;
    private final String pluginId;
    private final String pluginVersion;
    private final WorkspaceStatus status;

    public WorkspaceRecord(int number, @NonNull String id, @NonNull String name,
                           @Nullable String description, @Nullable String type,
                           long createdAt, long modifiedAt, long lastOpenedAt,
                           @NonNull WorkspaceStatus status) {
        this(number, id, name, description, type, null, createdAt, modifiedAt, lastOpenedAt,
                0L, Collections.emptyMap(), Collections.emptyMap(), null, null, status);
    }

    public WorkspaceRecord(int number, @NonNull String id, @NonNull String name,
                           @Nullable String description, @Nullable String type,
                           @Nullable String rootUri,
                           long createdAt, long modifiedAt, long lastOpenedAt,
                           long lastVerifiedAt,
                           @NonNull Map<String, String> configuration,
                           @NonNull Map<String, String> settings,
                           @Nullable String pluginId, @Nullable String pluginVersion,
                           @NonNull WorkspaceStatus status) {
        this.number = number;
        this.id = id;
        this.name = name;
        this.description = description;
        this.type = type;
        this.rootUri = rootUri;
        this.createdAt = createdAt;
        this.modifiedAt = modifiedAt;
        this.lastOpenedAt = lastOpenedAt;
        this.lastVerifiedAt = lastVerifiedAt;
        this.configuration = Collections.unmodifiableMap(new LinkedHashMap<>(configuration));
        this.settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings));
        this.pluginId = pluginId;
        this.pluginVersion = pluginVersion;
        this.status = status;
    }

    public int getNumber() {
        return number;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @Nullable
    public String getDescription() {
        return description;
    }

    @Nullable
    public String getType() {
        return type;
    }

    @Nullable
    public String getRootUri() {
        return rootUri;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getModifiedAt() {
        return modifiedAt;
    }

    public long getLastOpenedAt() {
        return lastOpenedAt;
    }

    public long getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    @NonNull
    public Map<String, String> getConfiguration() {
        return configuration;
    }

    @NonNull
    public Map<String, String> getSettings() {
        return settings;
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
    public WorkspaceStatus getStatus() {
        return status;
    }

    @NonNull
    public String getNumberLabel() {
        return formatNumber(number);
    }

    @NonNull
    public static String formatNumber(int number) {
        return String.format(Locale.US, "#%03d", number);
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
        if (!(o instanceof WorkspaceRecord)) {
            return false;
        }
        WorkspaceRecord that = (WorkspaceRecord) o;
        return number == that.number
                && id.equals(that.id)
                && name.equals(that.name)
                && Objects.equals(description, that.description)
                && Objects.equals(type, that.type)
                && Objects.equals(rootUri, that.rootUri)
                && createdAt == that.createdAt
                && modifiedAt == that.modifiedAt
                && lastOpenedAt == that.lastOpenedAt
                && lastVerifiedAt == that.lastVerifiedAt
                && configuration.equals(that.configuration)
                && settings.equals(that.settings)
                && Objects.equals(pluginId, that.pluginId)
                && Objects.equals(pluginVersion, that.pluginVersion)
                && status == that.status;
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, id, name, description, type, rootUri, createdAt, modifiedAt,
                lastOpenedAt, lastVerifiedAt, configuration, settings, pluginId, pluginVersion,
                status);
    }

    public static final class Builder {
        private int number;
        private String id;
        private String name;
        private String description;
        private String type;
        private String rootUri;
        private long createdAt;
        private long modifiedAt;
        private long lastOpenedAt;
        private long lastVerifiedAt;
        private Map<String, String> configuration = Collections.emptyMap();
        private Map<String, String> settings = Collections.emptyMap();
        private String pluginId;
        private String pluginVersion;
        private WorkspaceStatus status = WorkspaceStatus.UNVERIFIED;

        public Builder(@NonNull WorkspaceRecord source) {
            this.number = source.number;
            this.id = source.id;
            this.name = source.name;
            this.description = source.description;
            this.type = source.type;
            this.rootUri = source.rootUri;
            this.createdAt = source.createdAt;
            this.modifiedAt = source.modifiedAt;
            this.lastOpenedAt = source.lastOpenedAt;
            this.lastVerifiedAt = source.lastVerifiedAt;
            this.configuration = source.configuration;
            this.settings = source.settings;
            this.pluginId = source.pluginId;
            this.pluginVersion = source.pluginVersion;
            this.status = source.status;
        }

        public Builder number(int value) {
            this.number = value;
            return this;
        }

        public Builder id(@NonNull String value) {
            this.id = value;
            return this;
        }

        public Builder name(@NonNull String value) {
            this.name = value;
            return this;
        }

        public Builder description(@Nullable String value) {
            this.description = value;
            return this;
        }

        public Builder type(@Nullable String value) {
            this.type = value;
            return this;
        }

        public Builder rootUri(@Nullable String value) {
            this.rootUri = value;
            return this;
        }

        public Builder createdAt(long value) {
            this.createdAt = value;
            return this;
        }

        public Builder modifiedAt(long value) {
            this.modifiedAt = value;
            return this;
        }

        public Builder lastOpenedAt(long value) {
            this.lastOpenedAt = value;
            return this;
        }

        public Builder lastVerifiedAt(long value) {
            this.lastVerifiedAt = value;
            return this;
        }

        public Builder configuration(@NonNull Map<String, String> value) {
            this.configuration = value;
            return this;
        }

        public Builder settings(@NonNull Map<String, String> value) {
            this.settings = value;
            return this;
        }

        public Builder pluginId(@Nullable String value) {
            this.pluginId = value;
            return this;
        }

        public Builder pluginVersion(@Nullable String value) {
            this.pluginVersion = value;
            return this;
        }

        public Builder status(@NonNull WorkspaceStatus value) {
            this.status = value;
            return this;
        }

        @NonNull
        public WorkspaceRecord build() {
            return new WorkspaceRecord(number, id, name, description, type, rootUri,
                    createdAt, modifiedAt, lastOpenedAt, lastVerifiedAt, configuration, settings,
                    pluginId, pluginVersion, status);
        }
    }
}
