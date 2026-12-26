package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared builders for backup tests. */
public final class BackupTestFixtures {

    public static final long NOW = 1_700_000_000_000L;

    private BackupTestFixtures() {
    }

    @NonNull
    public static WorkspaceRecord record(@NonNull String id, int number, @NonNull String name,
                                         @Nullable String rootUri) {
        return record(id, number, name, rootUri, Collections.emptyMap(),
                Collections.emptyMap());
    }

    @NonNull
    public static WorkspaceRecord record(@NonNull String id, int number, @NonNull String name,
                                         @Nullable String rootUri,
                                         @NonNull Map<String, String> configuration,
                                         @NonNull Map<String, String> settings) {
        return new WorkspaceRecord(number, id, name, "Description of " + name, "Website",
                rootUri, NOW - 10_000L, NOW - 5_000L, NOW - 4_000L, NOW - 3_000L,
                configuration, settings, "plugin.website", "1.2.0", WorkspaceStatus.READY);
    }

    @NonNull
    public static BackupWorkspace workspace(@NonNull WorkspaceRecord record) {
        return workspace(record, BackupWorkspace.RootState.OK,
                BackupWorkspace.ManifestState.PRESENT, "{}", null,
                Collections.emptyList(), Collections.emptyList(), 0);
    }

    @NonNull
    public static BackupWorkspace workspace(@NonNull WorkspaceRecord record,
                                            @NonNull BackupWorkspace.RootState rootState,
                                            @NonNull BackupWorkspace.ManifestState manifestState,
                                            @Nullable String manifestJson,
                                            @Nullable BackupSession session,
                                            @NonNull List<BackupDraft> drafts,
                                            @NonNull List<String> warnings,
                                            int redactions) {
        return new BackupWorkspace(record, rootState, manifestState, manifestJson, session,
                drafts, warnings, redactions);
    }

    @NonNull
    public static BackupManifest manifest(@NonNull BackupWorkspace... workspaces) {
        return new BackupManifest("1.0", NOW,
                new ArrayList<>(Arrays.asList(workspaces)));
    }

    @NonNull
    public static Map<String, String> map(@NonNull String... keyValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
