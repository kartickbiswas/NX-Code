package com.nexbytex.nxcode.ui.explore;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.explore.ExploreEntry;
import com.nexbytex.nxcode.data.explore.ExploreItem;
import com.nexbytex.nxcode.data.explore.ExploreItemState;
import com.nexbytex.nxcode.data.explore.ExploreItemType;
import com.nexbytex.nxcode.data.explore.ExploreSnapshot;
import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Renders a Store snapshot as sections plus rows. Installed plugins come only from the
 * plugin registry; catalogue entries show their resolved (never assumed) state.
 */
public final class ExploreAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {

        void onInstalledPluginSelected(@NonNull PluginRecord record);

        void onEntrySelected(@NonNull ExploreEntry entry);

        void onEntryAction(@NonNull ExploreEntry entry);

        void onInstallFromFile();

        void onManagePlugins();

        void onClearSearch();
    }

    private static final int TYPE_SECTION = 0;
    private static final int TYPE_INSTALLED = 1;
    private static final int TYPE_BANNER = 2;
    private static final int TYPE_CARD = 3;
    private static final int TYPE_MESSAGE = 4;

    private static final int ACTION_NONE = 0;
    private static final int ACTION_CLEAR_SEARCH = 1;

    private final Context context;
    private final Listener listener;
    private final List<Row> rows = new ArrayList<>();

    public ExploreAdapter(@NonNull Context context, @NonNull Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void submit(@NonNull ExploreSnapshot snapshot) {
        List<Row> next = buildRows(snapshot, context.getResources());
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return rows.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return rows.get(oldPosition).key.equals(next.get(newPosition).key);
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return rows.get(oldPosition).equals(next.get(newPosition));
            }
        });
        rows.clear();
        rows.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    @NonNull
    private static List<Row> buildRows(@NonNull ExploreSnapshot snapshot,
                                       @NonNull Resources resources) {
        List<Row> result = new ArrayList<>();
        if (snapshot.hasInstalledSection()) {
            result.add(Row.section("section-installed", resources.getString(
                    R.string.explore_section_installed,
                    snapshot.getInstalledPlugins().size())));
            if (snapshot.isInstalledEmpty()) {
                String text = resources.getString(snapshot.hasQuery()
                        ? R.string.explore_installed_empty_query
                        : R.string.explore_installed_empty);
                result.add(Row.message("installed-empty", text, ACTION_NONE));
            } else {
                for (PluginRecord record : snapshot.getInstalledPlugins()) {
                    result.add(Row.installed(record));
                }
            }
        }
        if (!snapshot.isDiscoveryEmpty()) {
            result.add(Row.section("section-discover", resources.getString(
                    R.string.explore_section_discover, snapshot.getEntries().size())));
            if (snapshot.getCategory().showsInstalledPlugins()) {
                result.add(Row.banner());
            }
            for (ExploreEntry entry : snapshot.getEntries()) {
                result.add(Row.card(entry));
            }
        }
        if (snapshot.isEmpty()) {
            String text;
            int action = ACTION_NONE;
            if (snapshot.hasQuery()) {
                text = resources.getString(R.string.explore_no_results_title, snapshot.getQuery())
                        + "\n\n" + resources.getString(R.string.explore_no_results_message);
                action = ACTION_CLEAR_SEARCH;
            } else if (snapshot.isCategoryEmpty()) {
                text = resources.getString(R.string.explore_empty_category);
            } else {
                text = resources.getString(R.string.explore_empty_catalog);
            }
            result.add(Row.message("store-empty", text, action));
        }
        return result;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TYPE_SECTION:
                return new SectionHolder(
                        inflater.inflate(R.layout.item_explore_section, parent, false));
            case TYPE_INSTALLED:
                return new InstalledHolder(
                        inflater.inflate(R.layout.item_explore_installed, parent, false));
            case TYPE_BANNER:
                return new BannerHolder(
                        inflater.inflate(R.layout.item_explore_banner, parent, false));
            case TYPE_MESSAGE:
                return new MessageHolder(
                        inflater.inflate(R.layout.item_explore_message, parent, false));
            case TYPE_CARD:
            default:
                return new CardHolder(
                        inflater.inflate(R.layout.item_explore_card, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        switch (row.type) {
            case TYPE_SECTION:
                ((SectionHolder) holder).bind(row);
                break;
            case TYPE_INSTALLED:
                ((InstalledHolder) holder).bind(row);
                break;
            case TYPE_MESSAGE:
                ((MessageHolder) holder).bind(row);
                break;
            case TYPE_CARD:
                ((CardHolder) holder).bind(row);
                break;
            case TYPE_BANNER:
            default:
                break;
        }
    }

    private final class SectionHolder extends RecyclerView.ViewHolder {

        private final TextView title;

        SectionHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.explore_section_title);
        }

        void bind(@NonNull Row row) {
            title.setText(row.text);
        }
    }

    private final class InstalledHolder extends RecyclerView.ViewHolder {

        private final TextView name;
        private final TextView meta;

        InstalledHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.explore_installed_name);
            meta = itemView.findViewById(R.id.explore_installed_meta);
        }

        void bind(@NonNull Row row) {
            PluginRecord record = row.record;
            if (record == null) {
                return;
            }
            Resources resources = itemView.getResources();
            name.setText(record.getName());
            String status = record.getError() != null
                    ? resources.getString(R.string.plugin_status_error)
                    : record.isEnabled()
                    ? resources.getString(R.string.plugin_status_enabled)
                    : resources.getString(R.string.plugin_status_disabled);
            String type = record.getType() == PluginType.BUILT_IN
                    ? resources.getString(R.string.plugin_detail_type_builtin)
                    : resources.getString(R.string.plugin_detail_type_community);
            meta.setText(resources.getString(R.string.explore_installed_meta,
                    status, type, record.getVersion()));
            itemView.setOnClickListener(v -> listener.onInstalledPluginSelected(record));
        }
    }

    private final class BannerHolder extends RecyclerView.ViewHolder {

        BannerHolder(@NonNull View itemView) {
            super(itemView);
            itemView.findViewById(R.id.explore_banner_install)
                    .setOnClickListener(v -> listener.onInstallFromFile());
            itemView.findViewById(R.id.explore_banner_manage)
                    .setOnClickListener(v -> listener.onManagePlugins());
        }
    }

    private final class MessageHolder extends RecyclerView.ViewHolder {

        private final TextView text;
        private final MaterialButton action;

        MessageHolder(@NonNull View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.explore_message_text);
            action = itemView.findViewById(R.id.explore_message_action);
        }

        void bind(@NonNull Row row) {
            Resources resources = itemView.getResources();
            text.setText(row.text);
            if (row.messageAction == ACTION_CLEAR_SEARCH) {
                action.setVisibility(View.VISIBLE);
                action.setText(R.string.explore_clear_search);
                action.setOnClickListener(v -> listener.onClearSearch());
            } else {
                action.setVisibility(View.GONE);
                action.setOnClickListener(null);
            }
        }
    }

    private final class CardHolder extends RecyclerView.ViewHolder {

        private final TextView title;
        private final TextView type;
        private final TextView summary;
        private final TextView status;
        private final MaterialButton action;

        CardHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.explore_card_title);
            type = itemView.findViewById(R.id.explore_card_type);
            summary = itemView.findViewById(R.id.explore_card_summary);
            status = itemView.findViewById(R.id.explore_card_status);
            action = itemView.findViewById(R.id.explore_card_action);
        }

        void bind(@NonNull Row row) {
            ExploreEntry entry = row.entry;
            if (entry == null) {
                return;
            }
            ExploreItem item = entry.getItem();
            Resources resources = itemView.getResources();
            title.setText(item.getTitle());
            type.setText(typeLabel(item, resources));
            summary.setText(item.getSummary());
            bindStatus(entry.getState(), resources);
            action.setText(actionLabel(entry));
            itemView.setOnClickListener(v -> listener.onEntrySelected(entry));
            action.setOnClickListener(v -> listener.onEntryAction(entry));
        }

        private void bindStatus(@NonNull ExploreItemState state, @NonNull Resources resources) {
            int label;
            int color;
            switch (state) {
                case AVAILABLE:
                    label = R.string.explore_state_available;
                    color = R.color.nx_success;
                    break;
                case UNAVAILABLE:
                    label = R.string.explore_state_unavailable;
                    color = R.color.nx_warning;
                    break;
                case INSTALLED:
                    label = R.string.explore_state_installed;
                    color = R.color.nx_success;
                    break;
                case NOT_INSTALLED:
                default:
                    label = R.string.explore_state_not_installed;
                    color = R.color.nx_on_surface_secondary;
                    break;
            }
            status.setText(resources.getString(label));
            status.setTextColor(ContextCompat.getColor(itemView.getContext(), color));
        }

        private int actionLabel(@NonNull ExploreEntry entry) {
            ExploreItem item = entry.getItem();
            if (item.isPlugin()) {
                return R.string.explore_install_action;
            }
            if (item.isProjectTemplate() && entry.getState() == ExploreItemState.AVAILABLE) {
                return R.string.explore_card_action_new_project;
            }
            return R.string.explore_card_action_details;
        }
    }

    private static int typeLabel(@NonNull ExploreItem item, @NonNull Resources resources) {
        switch (item.getType()) {
            case PLUGIN:
                return R.string.explore_type_plugin;
            case WEBSITE_SCRIPT:
                return R.string.explore_type_website;
            case APP:
                return R.string.explore_type_app;
            case RESOURCE:
            default:
                return item.isProjectTemplate()
                        ? R.string.explore_type_template
                        : R.string.explore_type_resource;
        }
    }

    private static final class Row {

        final int type;
        final String key;
        final String text;
        final ExploreEntry entry;
        final PluginRecord record;
        final int messageAction;

        private Row(int type, @NonNull String key, @NonNull String text,
                    ExploreEntry entry, PluginRecord record, int messageAction) {
            this.type = type;
            this.key = key;
            this.text = text;
            this.entry = entry;
            this.record = record;
            this.messageAction = messageAction;
        }

        @NonNull
        static Row section(@NonNull String key, @NonNull String text) {
            return new Row(TYPE_SECTION, key, text, null, null, ACTION_NONE);
        }

        @NonNull
        static Row installed(@NonNull PluginRecord record) {
            return new Row(TYPE_INSTALLED, "installed:" + record.getId(), "", null, record,
                    ACTION_NONE);
        }

        @NonNull
        static Row banner() {
            return new Row(TYPE_BANNER, "banner", "", null, null, ACTION_NONE);
        }

        @NonNull
        static Row card(@NonNull ExploreEntry entry) {
            return new Row(TYPE_CARD, "card:" + entry.getItem().getId(), "",
                    entry, null, ACTION_NONE);
        }

        @NonNull
        static Row message(@NonNull String key, @NonNull String text, int action) {
            return new Row(TYPE_MESSAGE, key, text, null, null, action);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Row)) {
                return false;
            }
            Row that = (Row) other;
            return type == that.type
                    && messageAction == that.messageAction
                    && key.equals(that.key)
                    && text.equals(that.text)
                    && Objects.equals(entry, that.entry)
                    && Objects.equals(record, that.record);
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, key, text, entry, record, messageAction);
        }
    }
}
