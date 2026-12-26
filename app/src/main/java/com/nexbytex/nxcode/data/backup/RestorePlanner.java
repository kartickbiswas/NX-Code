package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Read-only conflict analysis for a backup. The planner never touches the registry; the
 * execution service re-runs the same checks before inserting, because the registry may
 * change between preview and confirmation.
 */
public final class RestorePlanner {

    public static final class Item {
        private final BackupWorkspace workspace;
        private final boolean idConflict;
        private final boolean numberConflict;
        private final boolean rootConflict;

        Item(@NonNull BackupWorkspace workspace, boolean idConflict, boolean numberConflict,
             boolean rootConflict) {
            this.workspace = workspace;
            this.idConflict = idConflict;
            this.numberConflict = numberConflict;
            this.rootConflict = rootConflict;
        }

        @NonNull
        public BackupWorkspace getWorkspace() {
            return workspace;
        }

        public boolean hasIdConflict() {
            return idConflict;
        }

        public boolean hasNumberConflict() {
            return numberConflict;
        }

        public boolean hasRootConflict() {
            return rootConflict;
        }

        public boolean hasConflict() {
            return idConflict || numberConflict || rootConflict;
        }
    }

    private final List<Item> items;

    private RestorePlanner(@NonNull List<Item> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    @NonNull
    public static RestorePlanner plan(@NonNull BackupManifest manifest,
                                      @NonNull List<WorkspaceRecord> existing) {
        Set<String> ids = new HashSet<>();
        Set<Integer> numbers = new HashSet<>();
        Set<String> roots = new HashSet<>();
        for (WorkspaceRecord record : existing) {
            ids.add(record.getId());
            numbers.add(record.getNumber());
            if (record.getRootUri() != null) {
                roots.add(record.getRootUri());
            }
        }
        List<Item> items = new ArrayList<>();
        for (BackupWorkspace workspace : manifest.getWorkspaces()) {
            WorkspaceRecord record = workspace.getRecord();
            String rootUri = record.getRootUri();
            items.add(new Item(workspace, ids.contains(record.getId()),
                    numbers.contains(record.getNumber()),
                    rootUri != null && roots.contains(rootUri)));
        }
        return new RestorePlanner(items);
    }

    @NonNull
    public List<Item> getItems() {
        return items;
    }

    public int getConflictCount() {
        int count = 0;
        for (Item item : items) {
            if (item.hasConflict()) {
                count++;
            }
        }
        return count;
    }

    public int getCleanCount() {
        return items.size() - getConflictCount();
    }

    public int getWorkspaceCount() {
        return items.size();
    }
}
