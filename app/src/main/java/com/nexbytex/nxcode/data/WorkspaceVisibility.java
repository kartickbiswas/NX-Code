package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * List visibility for registry records. Hiding a record is a display choice only: the
 * registry entry and the workspace folder always survive.
 */
public final class WorkspaceVisibility {

    private WorkspaceVisibility() {
    }

    @NonNull
    public static List<WorkspaceRecord> visible(@NonNull List<WorkspaceRecord> records,
                                                boolean includeMissing) {
        if (includeMissing) {
            return new ArrayList<>(records);
        }
        List<WorkspaceRecord> visible = new ArrayList<>();
        for (WorkspaceRecord record : records) {
            if (record.getStatus() != WorkspaceStatus.MISSING) {
                visible.add(record);
            }
        }
        return visible;
    }
}
