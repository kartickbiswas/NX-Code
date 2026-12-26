package com.nexbytex.nxcode.ui.home;

import android.content.res.Resources;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.ui.common.RowText;
import com.nexbytex.nxcode.ui.common.WorkspaceStatusInfo;

public final class WorkspaceAdapter extends ListAdapter<WorkspaceRecord, WorkspaceAdapter.Row> {

    public interface Listener {

        void onRowClicked(@NonNull WorkspaceRecord record);

        void onRowLongClicked(@NonNull WorkspaceRecord record, @NonNull View anchor);

        void onOverflowClicked(@NonNull WorkspaceRecord record, @NonNull View anchor);
    }

    private final Listener listener;

    public WorkspaceAdapter(@NonNull Listener listener) {
        super(DIFF);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<WorkspaceRecord> DIFF =
            new DiffUtil.ItemCallback<WorkspaceRecord>() {
                @Override
                public boolean areItemsTheSame(@NonNull WorkspaceRecord oldItem,
                                               @NonNull WorkspaceRecord newItem) {
                    return oldItem.getId().equals(newItem.getId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull WorkspaceRecord oldItem,
                                                  @NonNull WorkspaceRecord newItem) {
                    return oldItem.equals(newItem);
                }
            };

    @NonNull
    @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_workspace, parent, false);
        return new Row(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Row holder, int position) {
        holder.bind(getItem(position), listener);
    }

    static final class Row extends RecyclerView.ViewHolder {

        private final TextView number;
        private final TextView name;
        private final TextView description;
        private final TextView meta;
        private final TextView statusHint;
        private final ImageView icon;
        private final TextView glyph;
        private final ImageButton menu;

        Row(@NonNull View itemView) {
            super(itemView);
            number = itemView.findViewById(R.id.row_number);
            name = itemView.findViewById(R.id.row_name);
            description = itemView.findViewById(R.id.row_description);
            meta = itemView.findViewById(R.id.row_meta);
            statusHint = itemView.findViewById(R.id.row_status_hint);
            icon = itemView.findViewById(R.id.row_icon);
            glyph = itemView.findViewById(R.id.row_glyph);
            menu = itemView.findViewById(R.id.row_menu);
        }

        void bind(@NonNull WorkspaceRecord record, @NonNull Listener listener) {
            Resources res = itemView.getResources();
            number.setText(record.getNumberLabel());
            name.setText(record.getName());

            String descriptionValue = record.getDescription();
            if (descriptionValue == null || descriptionValue.trim().isEmpty()) {
                description.setVisibility(View.GONE);
            } else {
                description.setVisibility(View.VISIBLE);
                description.setText(descriptionValue);
            }

            meta.setText(buildMeta(record, res));

            WorkspaceStatus status = record.getStatus();
            int hintRes = WorkspaceStatusInfo.hintRes(status);
            if (hintRes == 0) {
                statusHint.setVisibility(View.GONE);
            } else {
                statusHint.setVisibility(View.VISIBLE);
                statusHint.setText(hintRes);
                statusHint.setTextColor(ContextCompat.getColor(itemView.getContext(),
                        WorkspaceStatusInfo.colorRes(status)));
            }

            if (WorkspaceRecord.TYPE_ANDROID.equals(record.getType())) {
                glyph.setVisibility(View.GONE);
                icon.setVisibility(View.VISIBLE);
                icon.setImageResource(R.drawable.ic_android);
            } else {
                icon.setVisibility(View.GONE);
                glyph.setVisibility(View.VISIBLE);
                glyph.setText(R.string.visual_symbol_code);
            }

            menu.setContentDescription(res.getString(R.string.row_actions_cd, record.getName()));

            itemView.setOnClickListener(v -> listener.onRowClicked(record));
            itemView.setOnLongClickListener(v -> {
                listener.onRowLongClicked(record, v);
                return true;
            });
            menu.setOnClickListener(v -> listener.onOverflowClicked(record, v));
        }

        @NonNull
        private CharSequence buildMeta(@NonNull WorkspaceRecord record,
                                       @NonNull Resources res) {
            String status = RowText.statusLabel(record.getStatus(), res);
            String modified = RowText.relativeTime(record.getModifiedAt(),
                    System.currentTimeMillis(), res);
            String type = record.getType();
            String composed;
            if (type == null || type.trim().isEmpty()) {
                composed = res.getString(R.string.row_meta_format_no_type, status, modified);
            } else {
                composed = res.getString(R.string.row_meta_format, type, status, modified);
            }
            SpannableStringBuilder builder = new SpannableStringBuilder(composed);
            int start = composed.indexOf(status);
            if (start >= 0) {
                int color = ContextCompat.getColor(itemView.getContext(),
                        WorkspaceStatusInfo.colorRes(record.getStatus()));
                builder.setSpan(new ForegroundColorSpan(color), start, start + status.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return builder;
        }
    }
}
