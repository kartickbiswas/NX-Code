package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;

import com.nexbytex.nxcode.data.db.WorkspaceDao;
import com.nexbytex.nxcode.data.db.WorkspaceDatabase;
import com.nexbytex.nxcode.data.db.WorkspaceEntity;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * Production workspace registry backed by Room. Blocking methods must run off the main
 * thread (enforced by Room); {@link com.nexbytex.nxcode.data.workspace.WorkspaceManager}
 * provides that background executor. Only reads are observable via LiveData.
 */
public final class RoomWorkspaceRepository implements WorkspaceRepository {

    private final WorkspaceDao dao;
    private volatile LiveData<List<WorkspaceRecord>> observed;

    public RoomWorkspaceRepository(@NonNull WorkspaceDatabase database) {
        this.dao = database.workspaceDao();
    }

    @NonNull
    @Override
    public LiveData<List<WorkspaceRecord>> observeWorkspaces() {
        LiveData<List<WorkspaceRecord>> local = observed;
        if (local == null) {
            synchronized (this) {
                local = observed;
                if (local == null) {
                    MediatorLiveData<List<WorkspaceRecord>> mediator = new MediatorLiveData<>();
                    mediator.addSource(dao.observeAll(), entities ->
                            mediator.setValue(toRecords(entities)));
                    local = mediator;
                    observed = local;
                }
            }
        }
        return local;
    }

    @NonNull
    @Override
    public List<WorkspaceRecord> getAll() {
        return toRecords(dao.getAll());
    }

    @Nullable
    @Override
    public WorkspaceRecord getById(@NonNull String workspaceId) {
        WorkspaceEntity entity = dao.getById(workspaceId);
        return entity == null ? null : entity.toRecord();
    }

    @Nullable
    @Override
    public WorkspaceRecord getByRootUri(@NonNull String rootUri) {
        WorkspaceEntity entity = dao.getByRootUri(rootUri);
        return entity == null ? null : entity.toRecord();
    }

    @Override
    public void insert(@NonNull WorkspaceRecord record) {
        dao.insert(WorkspaceEntity.fromRecord(record));
    }

    @Override
    public void update(@NonNull WorkspaceRecord record) {
        dao.upsert(WorkspaceEntity.fromRecord(record));
    }

    @Override
    public void delete(@NonNull String workspaceId) {
        dao.deleteById(workspaceId);
    }

    @Override
    public int getMaxNumber() {
        Integer max = dao.maxNumber();
        return max == null ? 0 : max;
    }

    @Override
    public boolean isNumberTaken(int number) {
        return dao.countByNumber(number) > 0;
    }

    @NonNull
    private static List<WorkspaceRecord> toRecords(@Nullable List<WorkspaceEntity> entities) {
        List<WorkspaceRecord> records = new ArrayList<>();
        if (entities != null) {
            for (WorkspaceEntity entity : entities) {
                records.add(entity.toRecord());
            }
        }
        return records;
    }
}
