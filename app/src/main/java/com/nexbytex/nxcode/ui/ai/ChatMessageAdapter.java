package com.nexbytex.nxcode.ui.ai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.nexbytex.nxcode.R;

/**
 * Renders the chat conversation: role label, text, optional code block with
 * a copy action, and the trailing "generating" row.
 */
final class ChatMessageAdapter
        extends ListAdapter<ChatMessage, ChatMessageAdapter.Holder> {

    private static final DiffUtil.ItemCallback<ChatMessage> DIFF =
            new DiffUtil.ItemCallback<ChatMessage>() {
                @Override
                public boolean areItemsTheSame(@NonNull ChatMessage oldItem,
                                               @NonNull ChatMessage newItem) {
                    return oldItem.getId() == newItem.getId();
                }

                @Override
                public boolean areContentsTheSame(@NonNull ChatMessage oldItem,
                                                  @NonNull ChatMessage newItem) {
                    return oldItem.equals(newItem);
                }
            };

    ChatMessageAdapter() {
        super(DIFF);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_chat_message, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatMessage message = getItem(position);

        if (message.getRole() == ChatMessage.Role.GENERATING) {
            holder.content.setVisibility(View.GONE);
            holder.generating.setVisibility(View.VISIBLE);
            return;
        }

        holder.content.setVisibility(View.VISIBLE);
        holder.generating.setVisibility(View.GONE);

        int roleRes = message.getRole() == ChatMessage.Role.USER
                ? R.string.ai_role_you : R.string.ai_role_assistant;
        holder.role.setText(roleRes);
        holder.role.setTextColor(message.getRole() == ChatMessage.Role.USER
                ? MaterialColors.getColor(holder.role,
                        androidx.appcompat.R.attr.colorPrimary)
                : holder.role.getContext().getColor(R.color.nx_on_surface_secondary));

        holder.text.setText(message.getText());
        holder.text.setTextColor(holder.text.getContext().getColor(
                message.isError() ? R.color.nx_error : R.color.nx_on_surface));

        if (message.hasCode()) {
            holder.codeBlock.setVisibility(View.VISIBLE);
            holder.code.setText(message.getCode());
        } else {
            holder.codeBlock.setVisibility(View.GONE);
        }

        holder.copy.setOnClickListener(v -> copyCode(v, message));
    }

    private static void copyCode(@NonNull View view, @NonNull ChatMessage message) {
        Context context = view.getContext();
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(
                    context.getString(R.string.ai_role_assistant), message.getCode()));
        }
        Toast.makeText(context, R.string.ai_code_copied, Toast.LENGTH_SHORT).show();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final View content;
        final TextView generating;
        final TextView role;
        final TextView text;
        final View codeBlock;
        final TextView code;
        final TextView copy;

        Holder(@NonNull View itemView) {
            super(itemView);
            content = itemView.findViewById(R.id.chat_message_content);
            generating = itemView.findViewById(R.id.chat_msg_generating);
            role = itemView.findViewById(R.id.chat_msg_role);
            text = itemView.findViewById(R.id.chat_msg_text);
            codeBlock = itemView.findViewById(R.id.chat_msg_code_block);
            code = itemView.findViewById(R.id.chat_msg_code);
            copy = itemView.findViewById(R.id.chat_msg_copy);
        }
    }
}
