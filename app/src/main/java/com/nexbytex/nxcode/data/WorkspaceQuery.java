package com.nexbytex.nxcode.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class WorkspaceQuery {

    private WorkspaceQuery() {
    }

    @NonNull
    public static List<WorkspaceRecord> filter(@NonNull List<WorkspaceRecord> records,
                                               @Nullable String query) {
        if (query == null) {
            return new ArrayList<>(records);
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return new ArrayList<>(records);
        }
        List<WorkspaceRecord> matches = new ArrayList<>();
        for (WorkspaceRecord record : records) {
            if (matches(record, normalized)) {
                matches.add(record);
            }
        }
        return matches;
    }

    private static boolean matches(WorkspaceRecord record, String normalized) {
        return contains(record.getName(), normalized)
                || contains(record.getNumberLabel(), normalized)
                || contains(record.getType(), normalized)
                || contains(record.getDescription(), normalized);
    }

    private static boolean contains(@Nullable String value, String normalized) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalized);
    }
}
