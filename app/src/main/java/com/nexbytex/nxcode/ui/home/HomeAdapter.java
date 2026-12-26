package com.nexbytex.nxcode.ui.home;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputEditText;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.common.RowText;

import java.util.List;
import java.util.Objects;

public final class HomeAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public static final int TYPE_HEADER = 0;
    public static final int TYPE_SEARCH = 1;
    public static final int TYPE_OVERVIEW = 2;
    public static final int TYPE_SECTION = 3;
    public static final int TYPE_WORKSPACE = 4;
    public static final int TYPE_NO_MATCH = 5;
    public static final int TYPE_EMPTY = 6;

    public interface QueryListener {

        void onQueryChanged(@NonNull String query);
    }

    private static final int HEADER_COUNT = 4;

    private final WorkspaceAdapter.Listener rowListener;
    private final View.OnClickListener sortListener;
    private final View.OnClickListener headerListener;
    private final QueryListener queryListener;

    private HomeUiState state;

    public HomeAdapter(@Nullable HomeUiState initialState,
                       @NonNull WorkspaceAdapter.Listener rowListener,
                       @NonNull View.OnClickListener sortListener,
                       @NonNull View.OnClickListener headerListener,
                       @NonNull QueryListener queryListener) {
        this.state = initialState;
        this.rowListener = rowListener;
        this.sortListener = sortListener;
        this.headerListener = headerListener;
        this.queryListener = queryListener;
    }

    void submitState(@NonNull HomeUiState newState) {
        HomeUiState old = state;
        state = newState;
        int newCount = getItemCount();
        if (old == null) {
            notifyItemRangeChanged(0, HEADER_COUNT);
            if (newCount > HEADER_COUNT) {
                notifyItemRangeInserted(HEADER_COUNT, newCount - HEADER_COUNT);
            }
            return;
        }
        int oldCount = countFor(old);
        boolean structureChanged = oldCount != newCount
                || old.isRepositoryEmpty() != newState.isRepositoryEmpty()
                || old.isNoMatches() != newState.isNoMatches()
                || old.isHiddenMissing() != newState.isHiddenMissing()
                || !sameIds(old.getItems(), newState.getItems());
        boolean rowsChanged = !structureChanged
                && !sameRecords(old.getItems(), newState.getItems());
        if (newCount > oldCount) {
            notifyItemRangeInserted(oldCount, newCount - oldCount);
        } else if (newCount < oldCount) {
            notifyItemRangeRemoved(newCount, oldCount - newCount);
        }
        int shared = Math.min(oldCount, newCount);
        if ((structureChanged || rowsChanged) && shared > HEADER_COUNT) {
            notifyItemRangeChanged(HEADER_COUNT, shared - HEADER_COUNT);
        }
        if (!old.getQuery().equals(newState.getQuery())) {
            notifyItemChanged(TYPE_SEARCH);
            if (newState.isNoMatches()) {
                notifyItemChanged(HEADER_COUNT);
            }
        }
        if (!Objects.equals(old.getContinueWorkspace(), newState.getContinueWorkspace())) {
            notifyItemChanged(TYPE_OVERVIEW);
        }
        if (old.getTotalProjects() != newState.getTotalProjects()
                || old.getItems().size() != newState.getItems().size()
                || old.getSortMode() != newState.getSortMode()) {
            notifyItemChanged(TYPE_SECTION);
        }
    }

    private static int countFor(@NonNull HomeUiState state) {
        if (state.isRepositoryEmpty() || state.isNoMatches()) {
            return HEADER_COUNT + 1;
        }
        return HEADER_COUNT + state.getItems().size();
    }

    private static boolean sameIds(@NonNull List<WorkspaceRecord> oldItems,
                                   @NonNull List<WorkspaceRecord> newItems) {
        if (oldItems.size() != newItems.size()) {
            return false;
        }
        for (int i = 0; i < newItems.size(); i++) {
            if (!oldItems.get(i).getId().equals(newItems.get(i).getId())) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameRecords(@NonNull List<WorkspaceRecord> oldItems,
                                       @NonNull List<WorkspaceRecord> newItems) {
        if (oldItems.size() != newItems.size()) {
            return false;
        }
        for (int i = 0; i < newItems.size(); i++) {
            if (!oldItems.get(i).equals(newItems.get(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int getItemCount() {
        if (state == null) {
            return HEADER_COUNT;
        }
        if (state.isRepositoryEmpty() || state.isNoMatches()) {
            return HEADER_COUNT + 1;
        }
        return HEADER_COUNT + state.getItems().size();
    }

    @Override
    public int getItemViewType(int position) {
        if (position < HEADER_COUNT) {
            return position;
        }
        if (state.isRepositoryEmpty()) {
            return TYPE_EMPTY;
        }
        if (state.isNoMatches()) {
            return TYPE_NO_MATCH;
        }
        return TYPE_WORKSPACE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TYPE_SEARCH:
                return new SearchHolder(
                        inflater.inflate(R.layout.item_home_search, parent, false),
                        queryListener);
            case TYPE_OVERVIEW:
                return new OverviewHolder(
                        inflater.inflate(R.layout.item_home_overview, parent, false));
            case TYPE_SECTION:
                return new SectionHolder(
                        inflater.inflate(R.layout.item_home_projects_header, parent, false),
                        sortListener);
            case TYPE_WORKSPACE:
                return new RowHolder(inflater.inflate(R.layout.item_workspace, parent, false));
            case TYPE_NO_MATCH:
                return new NoMatchHolder(
                        inflater.inflate(R.layout.item_home_no_match, parent, false));
            case TYPE_EMPTY:
                return new StaticHolder(
                        inflater.inflate(R.layout.item_home_empty_state, parent, false));
            case TYPE_HEADER:
            default:
                // The heading scrolls with the list, so its actions are rebound whenever the
                // holder is recreated; wiring them in the fragment would lose them on recycle.
                View header = inflater.inflate(R.layout.item_home_header, parent, false);
                header.findViewById(R.id.home_notifications_action)
                        .setOnClickListener(headerListener);
                header.findViewById(R.id.home_profile_action)
                        .setOnClickListener(headerListener);
                return new StaticHolder(header);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (state == null) {
            return;
        }
        switch (getItemViewType(position)) {
            case TYPE_SEARCH:
                ((SearchHolder) holder).bind(state.getQuery());
                break;
            case TYPE_OVERVIEW:
                ((OverviewHolder) holder).bind(state.getContinueWorkspace(), rowListener);
                break;
            case TYPE_SECTION:
                ((SectionHolder) holder).bind(state);
                break;
            case TYPE_WORKSPACE:
                ((RowHolder) holder).bind(
                        state.getItems().get(position - HEADER_COUNT), rowListener);
                break;
            case TYPE_NO_MATCH:
                ((NoMatchHolder) holder).bind(state);
                break;
            default:
                break;
        }
    }

    static final class StaticHolder extends RecyclerView.ViewHolder {

        StaticHolder(@NonNull View itemView) {
            super(itemView);
        }
    }

    static final class NoMatchHolder extends RecyclerView.ViewHolder {

        private final TextView message;

        NoMatchHolder(@NonNull View itemView) {
            super(itemView);
            message = itemView.findViewById(R.id.home_no_match);
        }

        void bind(@NonNull HomeUiState state) {
            boolean hiddenOnly = state.getQuery().trim().isEmpty() && state.isHiddenMissing();
            message.setText(hiddenOnly
                    ? R.string.home_no_visible_projects
                    : R.string.home_no_match);
        }
    }

    static final class SearchHolder extends RecyclerView.ViewHolder {

        private final TextInputEditText input;

        SearchHolder(@NonNull View itemView, @NonNull QueryListener listener) {
            super(itemView);
            input = itemView.findViewById(R.id.home_search_input);
            input.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    listener.onQueryChanged(s == null ? "" : s.toString());
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
        }

        void bind(@NonNull String query) {
            CharSequence current = input.getText();
            if (current == null || !query.contentEquals(current)) {
                input.setText(query);
                input.setSelection(query.length());
            }
        }
    }

    static final class OverviewHolder extends RecyclerView.ViewHolder {

        private final View card;
        private final TextView name;
        private final TextView detail;
        private final View action;

        OverviewHolder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.home_overview);
            name = itemView.findViewById(R.id.home_continue_name);
            detail = itemView.findViewById(R.id.home_continue_detail);
            action = itemView.findViewById(R.id.home_continue_action);
        }

        void bind(@Nullable WorkspaceRecord record, @NonNull WorkspaceAdapter.Listener listener) {
            card.setVisibility(record == null ? View.GONE : View.VISIBLE);
            action.setOnClickListener(record == null ? null : v -> listener.onRowClicked(record));
            if (record == null) {
                return;
            }
            name.setText(record.getName());
            detail.setText(itemView.getResources().getString(R.string.home_continue_detail,
                    record.getNumberLabel(), RowText.relativeTime(record.getLastOpenedAt(),
                            System.currentTimeMillis(), itemView.getResources())));
            action.setContentDescription(itemView.getResources().getString(
                    R.string.home_continue_cd, record.getName()));
        }
    }

    static final class SectionHolder extends RecyclerView.ViewHolder {

        SectionHolder(@NonNull View itemView, @NonNull View.OnClickListener sortListener) {
            super(itemView);
            itemView.findViewById(R.id.home_sort).setOnClickListener(sortListener);
        }

        void bind(@NonNull HomeUiState state) {
            TextView count = itemView.findViewById(R.id.metric_total_value);
            count.setText(String.valueOf(state.getTotalProjects()));
            count.setContentDescription(itemView.getResources().getString(
                    R.string.home_project_count_cd, state.getTotalProjects()));
            TextView visibleCount = itemView.findViewById(R.id.home_visible_count);
            boolean subset = state.getItems().size() != state.getTotalProjects();
            visibleCount.setVisibility(subset ? View.VISIBLE : View.GONE);
            visibleCount.setText(itemView.getResources().getString(
                    R.string.home_showing_count, state.getItems().size(), state.getTotalProjects()));
        }
    }

    static final class RowHolder extends RecyclerView.ViewHolder {

        private final WorkspaceAdapter.Row row;

        RowHolder(@NonNull View itemView) {
            super(itemView);
            row = new WorkspaceAdapter.Row(itemView);
        }

        void bind(@NonNull WorkspaceRecord record, @NonNull WorkspaceAdapter.Listener listener) {
            row.bind(record, listener);
        }
    }
}
