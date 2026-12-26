package com.nexbytex.nxcode.data.db;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.Map;

/**
 * Flat persistence row for the workspace registry. Maps are stored as JSON strings so the
 * schema stays primitive-only; conversion lives in {@link EntityCodec}.
 */
@Entity(tableName = "workspaces")
public final class WorkspaceEntity {

    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "id")
    public String id;

    @ColumnInfo(name = "number")
    public int number;

    @ColumnInfo(name = "name")
    @NonNull
    public String name;

    @ColumnInfo(name = "description")
    public String description;

    @ColumnInfo(name = "type")
    public String type;

    @ColumnInfo(name = "root_uri")
    public String rootUri;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    @ColumnInfo(name = "modified_at")
    public long modifiedAt;

    @ColumnInfo(name = "last_opened_at")
    public long lastOpenedAt;

    @ColumnInfo(name = "last_verified_at")
    public long lastVerifiedAt;

    @ColumnInfo(name = "configuration")
    @NonNull
    public String configuration;

    @ColumnInfo(name = "settings")
    @NonNull
    public String settings;

    @ColumnInfo(name = "plugin_id")
    public String pluginId;

    @ColumnInfo(name = "plugin_version")
    public String pluginVersion;

    @ColumnInfo(name = "status")
    @NonNull
    public String status;

    @SuppressWarnings("unused") // Room needs a no-arg constructor.
    public WorkspaceEntity() {
        this.id = "";
        this.number = 0;
        this.name = "";
        this.description = null;
        this.type = null;
        this.rootUri = null;
        this.createdAt = 0L;
        this.modifiedAt = 0L;
        this.lastOpenedAt = 0L;
        this.lastVerifiedAt = 0L;
        this.configuration = "{}";
        this.settings = "{}";
        this.pluginId = null;
        this.pluginVersion = null;
        this.status = WorkspaceStatus.UNVERIFIED.name();
    }

    @Ignore
    public WorkspaceEntity(@NonNull String id, int number, @NonNull String name,
                           @Nullable String description, @Nullable String type,
                           @Nullable String rootUri, long createdAt, long modifiedAt,
                           long lastOpenedAt, long lastVerifiedAt,
                           @NonNull String configuration, @NonNull String settings,
                           @Nullable String pluginId, @Nullable String pluginVersion,
                           @NonNull String status) {
        this.id = id;
        this.number = number;
        this.name = name;
        this.description = description;
        this.type = type;
        this.rootUri = rootUri;
        this.createdAt = createdAt;
        this.modifiedAt = modifiedAt;
        this.lastOpenedAt = lastOpenedAt;
        this.lastVerifiedAt = lastVerifiedAt;
        this.configuration = configuration;
        this.settings = settings;
        this.pluginId = pluginId;
        this.pluginVersion = pluginVersion;
        this.status = status;
    }

    @NonNull
    public static WorkspaceEntity fromRecord(@NonNull WorkspaceRecord record) {
        return new WorkspaceEntity(record.getId(), record.getNumber(), record.getName(),
                record.getDescription(), record.getType(), record.getRootUri(),
                record.getCreatedAt(), record.getModifiedAt(), record.getLastOpenedAt(),
                record.getLastVerifiedAt(),
                EntityCodec.writeMap(record.getConfiguration()),
                EntityCodec.writeMap(record.getSettings()),
                record.getPluginId(), record.getPluginVersion(),
                record.getStatus().name());
    }

    @NonNull
    public WorkspaceRecord toRecord() {
        WorkspaceStatus parsedStatus;
        try {
            parsedStatus = WorkspaceStatus.valueOf(status);
        } catch (RuntimeException e) {
            parsedStatus = WorkspaceStatus.UNVERIFIED;
        }
        Map<String, String> configurationMap = EntityCodec.readMap(configuration);
        Map<String, String> settingsMap = EntityCodec.readMap(settings);
        return new WorkspaceRecord(number, id, name, description, type, rootUri,
                createdAt, modifiedAt, lastOpenedAt, lastVerifiedAt,
                configurationMap, settingsMap, pluginId, pluginVersion, parsedStatus);
    }
}
