package com.nexbytex.nxcode.data.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Open-tab structure captured in a backup. Contains no editor text: dirty buffers are
 * carried separately as {@link BackupDraft} entries.
 */
public final class BackupSession {

    public static final class Tab {
        private final String tabId;
        private final boolean fileBacked;
        private final String parentTreeUri;
        private final String fileName;
        private final String displayName;

        public Tab(@NonNull String tabId, boolean fileBacked,
                   @NonNull String parentTreeUri, @NonNull String fileName,
                   @NonNull String displayName) {
            this.tabId = tabId;
            this.fileBacked = fileBacked;
            this.parentTreeUri = parentTreeUri;
            this.fileName = fileName;
            this.displayName = displayName;
        }

        @NonNull
        public String getTabId() {
            return tabId;
        }

        public boolean isFileBacked() {
            return fileBacked;
        }

        @NonNull
        public String getParentTreeUri() {
            return parentTreeUri;
        }

        @NonNull
        public String getFileName() {
            return fileName;
        }

        @NonNull
        public String getDisplayName() {
            return displayName;
        }
    }

    private final String selectedTabId;
    private final List<Tab> tabs;

    public BackupSession(@Nullable String selectedTabId, @NonNull List<Tab> tabs) {
        this.selectedTabId = selectedTabId == null || selectedTabId.isEmpty()
                ? null : selectedTabId;
        this.tabs = Collections.unmodifiableList(new ArrayList<>(tabs));
    }

    @Nullable
    public String getSelectedTabId() {
        return selectedTabId;
    }

    @NonNull
    public List<Tab> getTabs() {
        return tabs;
    }

    public boolean isEmpty() {
        return tabs.isEmpty();
    }
}
