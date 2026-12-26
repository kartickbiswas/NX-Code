package com.nexbytex.nxcode.ui.home;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.WorkspaceQuery;
import com.nexbytex.nxcode.data.WorkspaceSort;
import com.nexbytex.nxcode.data.WorkspaceVisibility;
import com.nexbytex.nxcode.data.model.SortMode;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;

import java.util.Collections;
import java.util.List;

/** Display-only projection of the registry; never mutates workspace records. */
public final class HomeUiState {

    private final List<WorkspaceRecord> items;
    private final boolean repositoryEmpty;
    private final boolean noMatches;
    private final boolean hiddenMissing;
    private final String query;
    private final SortMode sortMode;
    private final int totalProjects;
    private final WorkspaceRecord continueWorkspace;

    private HomeUiState(@NonNull List<WorkspaceRecord> items, boolean repositoryEmpty,
                        boolean noMatches, boolean hiddenMissing, @NonNull String query,
                        @NonNull SortMode sortMode, int totalProjects,
                        @Nullable WorkspaceRecord continueWorkspace) {
        this.items = Collections.unmodifiableList(items);
        this.repositoryEmpty = repositoryEmpty;
        this.noMatches = noMatches;
        this.hiddenMissing = hiddenMissing;
        this.query = query;
        this.sortMode = sortMode;
        this.totalProjects = totalProjects;
        this.continueWorkspace = continueWorkspace;
    }

    @NonNull
    public static HomeUiState from(@NonNull List<WorkspaceRecord> records, boolean showMissing,
                                   @NonNull String query, @NonNull SortMode sortMode) {
        List<WorkspaceRecord> visible = WorkspaceVisibility.visible(records, showMissing);
        List<WorkspaceRecord> items = WorkspaceSort.sort(
                WorkspaceQuery.filter(visible, query), sortMode);
        List<WorkspaceRecord> recent = WorkspaceSort.sort(visible, SortMode.RECENTLY_OPENED);
        WorkspaceRecord last = recent.isEmpty() ? null : recent.get(0);
        // Continue means the last visible project actually opened, not the first search
        // result or a newly created workspace. An unavailable last record is not replaced
        // with an unrelated older project; its row retains the normal recovery actions.
        WorkspaceRecord resumable = last != null && last.getLastOpenedAt() > 0
                && last.getStatus() == WorkspaceStatus.READY ? last : null;
        return new HomeUiState(items, records.isEmpty(),
                !records.isEmpty() && items.isEmpty(),
                !showMissing && visible.size() < records.size(),
                query, sortMode, records.size(), resumable);
    }

    @NonNull
    public List<WorkspaceRecord> getItems() {
        return items;
    }

    public boolean isRepositoryEmpty() {
        return repositoryEmpty;
    }

    public boolean isNoMatches() {
        return noMatches;
    }

    /** True when records have been hidden by the Show Missing Projects preference. */
    public boolean isHiddenMissing() {
        return hiddenMissing;
    }

    @NonNull
    public String getQuery() {
        return query;
    }

    @NonNull
    public SortMode getSortMode() {
        return sortMode;
    }

    public int getTotalProjects() {
        return totalProjects;
    }

    @Nullable
    public WorkspaceRecord getContinueWorkspace() {
        return continueWorkspace;
    }
}
