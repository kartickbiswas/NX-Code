package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.List;

/**
 * Persistent workspace registry. Room is the production implementation; an in-memory
 * implementation exists for JVM tests.
 *
 * <p>All non-{@link LiveData} methods are blocking and must run on a background thread.
 * {@link WorkspaceManager} owns that threading; Room additionally refuses main-thread queries.
 */
public interface WorkspaceRepository {

    @NonNull
    LiveData<List<WorkspaceRecord>> observeWorkspaces();

    @NonNull
    List<WorkspaceRecord> getAll();

    @Nullable
    WorkspaceRecord getById(@NonNull String workspaceId);

    @Nullable
    WorkspaceRecord getByRootUri(@NonNull String rootUri);

    void insert(@NonNull WorkspaceRecord record);

    void update(@NonNull WorkspaceRecord record);

    void delete(@NonNull String workspaceId);

    /** Highest allocated workspace number, or 0 when the registry is empty. */
    int getMaxNumber();

    /** Whether any record already uses this display number. */
    boolean isNumberTaken(int number);
}
