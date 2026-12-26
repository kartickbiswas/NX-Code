package com.nexbytex.nxcode.ui.ai;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.nexbytex.nxcode.R;

/** Renders agent progress rows: status glyph, title and optional detail. */
final class AgentActivityAdapter
        extends ListAdapter<AgentActivity, AgentActivityAdapter.Holder> {

    private static final DiffUtil.ItemCallback<AgentActivity> DIFF =
            new DiffUtil.ItemCallback<AgentActivity>() {
                @Override
                public boolean areItemsTheSame(@NonNull AgentActivity oldItem,
                                               @NonNull AgentActivity newItem) {
                    return oldItem.equals(newItem);
                }

                @Override
                public boolean areContentsTheSame(@NonNull AgentActivity oldItem,
                                                  @NonNull AgentActivity newItem) {
                    return oldItem.equals(newItem);
                }
            };

    AgentActivityAdapter() {
        super(DIFF);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_agent_activity, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AgentActivity activity = getItem(position);

        holder.glyph.setText(glyphRes(activity.getStatus()));
        holder.glyph.setTextColor(color(holder.glyph, activity.getStatus()));
        holder.title.setText(activity.getTitle());

        String detail = activity.getDetail();
        if (detail == null || detail.isEmpty()) {
            holder.detail.setVisibility(View.GONE);
        } else {
            holder.detail.setVisibility(View.VISIBLE);
            holder.detail.setText(detail);
        }
    }

    private static int glyphRes(@NonNull AgentActivity.Status status) {
        switch (status) {
            case DONE:
                return R.string.ai_step_done;
            case RUNNING:
                return R.string.ai_step_running;
            case FAILED:
                return R.string.ai_step_failed;
            case PENDING:
            default:
                return R.string.ai_step_pending;
        }
    }

    private static int color(@NonNull View view, @NonNull AgentActivity.Status status) {
        switch (status) {
            case DONE:
                return view.getContext().getColor(R.color.nx_success);
            case RUNNING:
                return MaterialColors.getColor(view,
                        androidx.appcompat.R.attr.colorPrimary);
            case FAILED:
                return view.getContext().getColor(R.color.nx_error);
            case PENDING:
            default:
                return view.getContext().getColor(R.color.nx_on_surface_secondary);
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView glyph;
        final TextView title;
        final TextView detail;

        Holder(@NonNull View itemView) {
            super(itemView);
            glyph = itemView.findViewById(R.id.agent_step_glyph);
            title = itemView.findViewById(R.id.agent_step_title);
            detail = itemView.findViewById(R.id.agent_step_detail);
        }
    }
}
