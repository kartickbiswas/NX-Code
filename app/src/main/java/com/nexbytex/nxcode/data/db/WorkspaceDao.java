package com.nexbytex.nxcode.data.db;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * Registry queries. Every non-LiveData method is blocking (Room refuses the main thread);
 * {@code WorkspaceManager} runs them on its background executor.
 */
@Dao
public interface WorkspaceDao {

    @Query("SELECT * FROM workspaces ORDER BY number ASC")
    LiveData<List<WorkspaceEntity>> observeAll();

    @Query("SELECT * FROM workspaces ORDER BY number ASC")
    List<WorkspaceEntity> getAll();

    @Query("SELECT * FROM workspaces WHERE id = :workspaceId LIMIT 1")
    WorkspaceEntity getById(String workspaceId);

    @Query("SELECT * FROM workspaces WHERE root_uri = :rootUri LIMIT 1")
    WorkspaceEntity getByRootUri(String rootUri);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(WorkspaceEntity entity);

    /** Upsert matching the in-memory repository's add-or-replace semantics. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(WorkspaceEntity entity);

    @Query("DELETE FROM workspaces WHERE id = :workspaceId")
    void deleteById(String workspaceId);

    @Query("SELECT MAX(number) FROM workspaces")
    Integer maxNumber();

    @Query("SELECT COUNT(*) FROM workspaces WHERE number = :number")
    int countByNumber(int number);
}
