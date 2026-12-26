package com.nexbytex.nxcode.data.db;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * Room database for the workspace registry. Schema version 1 (initial Step 2 schema).
 * Construction is cheap — the database file is not touched until the first query, which
 * always happens off the main thread.
 */
@Database(entities = {WorkspaceEntity.class}, version = 1, exportSchema = false)
public abstract class WorkspaceDatabase extends RoomDatabase {

    private static final String DATABASE_NAME = "nxcode-workspaces.db";

    private static volatile WorkspaceDatabase instance;

    @NonNull
    public abstract WorkspaceDao workspaceDao();

    @NonNull
    public static WorkspaceDatabase getInstance(@NonNull Context context) {
        WorkspaceDatabase local = instance;
        if (local == null) {
            synchronized (WorkspaceDatabase.class) {
                local = instance;
                if (local == null) {
                    instance = local = create(context.getApplicationContext());
                }
            }
        }
        return local;
    }

    @VisibleForTesting
    @NonNull
    public static WorkspaceDatabase create(@NonNull Context context) {
        return Room.databaseBuilder(context, WorkspaceDatabase.class, DATABASE_NAME)
                .build();
    }

    @VisibleForTesting
    @NonNull
    public static WorkspaceDatabase inMemory(@NonNull Context context) {
        return Room.inMemoryDatabaseBuilder(context, WorkspaceDatabase.class)
                .allowMainThreadQueries()
                .build();
    }

    /** Test hook: clears the cached singleton so isolated tests can rebuild it. */
    @VisibleForTesting
    public static void resetForTesting() {
        synchronized (WorkspaceDatabase.class) {
            WorkspaceDatabase local = instance;
            instance = null;
            if (local != null && local.isOpen()) {
                local.close();
            }
        }
    }
}
