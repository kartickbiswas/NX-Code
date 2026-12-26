package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class WorkspaceSort {

    private WorkspaceSort() {
    }

    @NonNull
    public static List<WorkspaceRecord> sort(@NonNull List<WorkspaceRecord> records,
                                             @NonNull SortMode mode) {
        List<WorkspaceRecord> sorted = new ArrayList<>(records);
        sorted.sort(comparatorFor(mode));
        return sorted;
    }

    private static Comparator<WorkspaceRecord> comparatorFor(SortMode mode) {
        Comparator<WorkspaceRecord> primary;
        switch (mode) {
            case RECENTLY_MODIFIED:
                primary = Comparator.comparingLong(WorkspaceRecord::getModifiedAt).reversed();
                break;
            case NAME:
                primary = Comparator.comparing(WorkspaceRecord::getName,
                        String.CASE_INSENSITIVE_ORDER);
                break;
            case CREATED:
                primary = Comparator.comparingLong(WorkspaceRecord::getCreatedAt).reversed();
                break;
            case STATUS:
                primary = Comparator.comparingInt(
                        record -> statusRank(record.getStatus()));
                break;
            case RECENTLY_OPENED:
            default:
                primary = Comparator.comparingLong(WorkspaceRecord::getLastOpenedAt).reversed();
                break;
        }
        return primary.thenComparingInt(WorkspaceRecord::getNumber);
    }

    /**
     * Groups usable workspaces first, then ones that need a recovery step. The order is
     * explicit rather than enum ordinal so adding a status cannot silently reshuffle it.
     */
    private static int statusRank(@NonNull WorkspaceStatus status) {
        switch (status) {
            case READY:
                return 0;
            case UNVERIFIED:
                return 1;
            case RECOVERABLE:
                return 2;
            case INVALID:
                return 3;
            case MISSING:
                return 4;
            case OFFLINE:
                return 5;
            case STORAGE_UNAVAILABLE:
                return 6;
            case NEEDS_ATTENTION:
            default:
                return 7;
        }
    }
}
