package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Which editor tabs were open in one workspace and which one was selected. Deliberately
 * contains no text: dirty buffers stay in {@link EditorDraft}s, so a session can be
 * rewritten on every structural change without touching user work.
 */
public final class EditorSession {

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

    private final String workspaceId;
    private final List<Tab> tabs;
    @Nullable
    private final String selectedTabId;

    public EditorSession(@NonNull String workspaceId, @NonNull List<Tab> tabs,
                         @Nullable String selectedTabId) {
        this.workspaceId = workspaceId;
        this.tabs = Collections.unmodifiableList(new ArrayList<>(tabs));
        this.selectedTabId = selectedTabId == null || selectedTabId.isEmpty()
                ? null : selectedTabId;
    }

    @NonNull
    public String getWorkspaceId() {
        return workspaceId;
    }

    @NonNull
    public List<Tab> getTabs() {
        return tabs;
    }

    @Nullable
    public String getSelectedTabId() {
        return selectedTabId;
    }

    public boolean isEmpty() {
        return tabs.isEmpty();
    }
}
