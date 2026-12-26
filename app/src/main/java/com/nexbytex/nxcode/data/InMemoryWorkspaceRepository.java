package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Test fixture repository holding workspaces in memory. Production uses
 * {@link RoomWorkspaceRepository}; this class keeps the historical seed data for
 * query/sort/metrics unit tests and doubles as a fake registry for workspace logic tests.
 */
public final class InMemoryWorkspaceRepository implements WorkspaceRepository {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 86_400_000L;

    private List<WorkspaceRecord> workspaces;
    private MutableLiveData<List<WorkspaceRecord>> liveWorkspaces;

    public InMemoryWorkspaceRepository() {
        this(System.currentTimeMillis());
    }

    @VisibleForTesting
    InMemoryWorkspaceRepository(long now) {
        workspaces = seedWorkspaces(now);
    }

    /** Creates an empty registry for tests that manage their own records. */
    @VisibleForTesting
    public static InMemoryWorkspaceRepository empty() {
        InMemoryWorkspaceRepository repository =
                new InMemoryWorkspaceRepository(System.currentTimeMillis());
        repository.workspaces = new ArrayList<>();
        return repository;
    }

    @NonNull
    @Override
    public LiveData<List<WorkspaceRecord>> observeWorkspaces() {
        if (liveWorkspaces == null) {
            liveWorkspaces = new MutableLiveData<>();
            liveWorkspaces.setValue(workspaces);
        }
        return liveWorkspaces;
    }

    @NonNull
    @Override
    public List<WorkspaceRecord> getAll() {
        return new ArrayList<>(workspaces);
    }

    @Nullable
    @Override
    public WorkspaceRecord getById(@NonNull String workspaceId) {
        for (WorkspaceRecord record : workspaces) {
            if (record.getId().equals(workspaceId)) {
                return record;
            }
        }
        return null;
    }

    @Nullable
    @Override
    public WorkspaceRecord getByRootUri(@NonNull String rootUri) {
        for (WorkspaceRecord record : workspaces) {
            if (rootUri.equals(record.getRootUri())) {
                return record;
            }
        }
        return null;
    }

    @Override
    public void insert(@NonNull WorkspaceRecord record) {
        workspaces = addOrReplace(workspaces, record);
        publish();
    }

    @Override
    public void update(@NonNull WorkspaceRecord record) {
        workspaces = addOrReplace(workspaces, record);
        publish();
    }

    @Override
    public void delete(@NonNull String workspaceId) {
        workspaces = removeById(workspaces, workspaceId);
        publish();
    }

    @Override
    public int getMaxNumber() {
        int max = 0;
        for (WorkspaceRecord record : workspaces) {
            if (record.getNumber() > max) {
                max = record.getNumber();
            }
        }
        return max;
    }

    @Override
    public boolean isNumberTaken(int number) {
        for (WorkspaceRecord record : workspaces) {
            if (record.getNumber() == number) {
                return true;
            }
        }
        return false;
    }

    private void publish() {
        if (liveWorkspaces != null) {
            liveWorkspaces.setValue(new ArrayList<>(workspaces));
        }
    }

    @VisibleForTesting
    @NonNull
    public List<WorkspaceRecord> getSnapshot() {
        return workspaces;
    }

    @NonNull
    public static List<WorkspaceRecord> seedWorkspaces(long now) {
        List<WorkspaceRecord> seeded = new ArrayList<>();
        seeded.add(new WorkspaceRecord(1, "ws-001", "My Website", null, "Website",
                now - 30 * DAY, now - 12 * MINUTE, now - 12 * MINUTE,
                WorkspaceStatus.READY));
        seeded.add(new WorkspaceRecord(2, "ws-002", "NX Code App", null, "Android",
                now - 60 * DAY, now - 2 * HOUR, now - 3 * HOUR,
                WorkspaceStatus.READY));
        seeded.add(new WorkspaceRecord(3, "ws-003", "Portfolio Website",
                "Portfolio site with project showcase and contact form.", "Website",
                now - 10 * DAY, now - 26 * HOUR, now - 26 * HOUR,
                WorkspaceStatus.READY));
        seeded.add(new WorkspaceRecord(4, "ws-004", "Old Site", null, "Website",
                now - 200 * DAY, now - 5 * DAY, now - 5 * DAY,
                WorkspaceStatus.MISSING));
        return seeded;
    }

    @NonNull
    public static List<WorkspaceRecord> removeById(@NonNull List<WorkspaceRecord> records,
                                                   @NonNull String workspaceId) {
        List<WorkspaceRecord> result = new ArrayList<>(records.size());
        for (WorkspaceRecord record : records) {
            if (!record.getId().equals(workspaceId)) {
                result.add(record);
            }
        }
        return result;
    }

    @NonNull
    private static List<WorkspaceRecord> addOrReplace(@NonNull List<WorkspaceRecord> records,
                                                      @NonNull WorkspaceRecord record) {
        List<WorkspaceRecord> result = new ArrayList<>(records.size());
        boolean replaced = false;
        for (WorkspaceRecord existing : records) {
            if (existing.getId().equals(record.getId())) {
                result.add(record);
                replaced = true;
            } else {
                result.add(existing);
            }
        }
        if (!replaced) {
            result.add(record);
        }
        return result;
    }
}
