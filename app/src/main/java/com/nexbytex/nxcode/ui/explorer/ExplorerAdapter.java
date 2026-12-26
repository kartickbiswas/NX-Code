package com.nexbytex.nxcode.ui.explorer;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

/** Lists the direct children of the current folder (folders first, then files). */
public final class ExplorerAdapter
        extends ListAdapter<WorkspaceStorage.Child, ExplorerAdapter.Row> {

    public interface Listener {

        void onItemClicked(@NonNull WorkspaceStorage.Child child);

        void onItemMenuClicked(@NonNull WorkspaceStorage.Child child, @NonNull View anchor);
    }

    private final Listener listener;

    public ExplorerAdapter(@NonNull Listener listener) {
        super(DIFF);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<WorkspaceStorage.Child> DIFF =
            new DiffUtil.ItemCallback<WorkspaceStorage.Child>() {
                @Override
                public boolean areItemsTheSame(@NonNull WorkspaceStorage.Child oldItem,
                                               @NonNull WorkspaceStorage.Child newItem) {
                    return oldItem.getName().equals(newItem.getName());
                }

                @Override
                public boolean areContentsTheSame(@NonNull WorkspaceStorage.Child oldItem,
                                                  @NonNull WorkspaceStorage.Child newItem) {
                    return oldItem.isDirectory() == newItem.isDirectory()
                            && oldItem.getName().equals(newItem.getName());
                }
            };

    @NonNull
    @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_explorer_file, parent, false);
        return new Row(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Row holder, int position) {
        holder.bind(getItem(position), listener);
    }

    static final class Row extends RecyclerView.ViewHolder {

        private final ImageView icon;
        private final TextView name;
        private final View more;

        Row(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.explorer_row_icon);
            name = itemView.findViewById(R.id.explorer_row_name);
            more = itemView.findViewById(R.id.explorer_row_more);
        }

        void bind(@NonNull WorkspaceStorage.Child child, @NonNull Listener listener) {
            name.setText(child.getName());
            icon.setImageResource(child.isDirectory()
                    ? R.drawable.ic_folder : R.drawable.ic_description);
            icon.setContentDescription(itemView.getResources().getString(
                    child.isDirectory() ? R.string.explorer_row_folder_cd
                            : R.string.explorer_row_file_cd));
            itemView.setOnClickListener(v -> listener.onItemClicked(child));
            more.setOnClickListener(v -> listener.onItemMenuClicked(child, v));
        }
    }
}
