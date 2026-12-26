package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.Objects;

/** A catalogue item paired with its resolved status. */
public final class ExploreEntry {

    private final ExploreItem item;
    private final ExploreItemState state;
    private final PluginRecord plugin;

    public ExploreEntry(@NonNull ExploreItem item, @NonNull ExploreItemState state,
                        @Nullable PluginRecord plugin) {
        this.item = item;
        this.state = state;
        this.plugin = plugin;
    }

    @NonNull
    public ExploreItem getItem() {
        return item;
    }

    @NonNull
    public ExploreItemState getState() {
        return state;
    }

    /** The verified registry record, or null when the entry is not installed. */
    @Nullable
    public PluginRecord getPlugin() {
        return plugin;
    }

    /** True only when a registry record backs the entry. */
    public boolean isInstalledVerified() {
        return state == ExploreItemState.INSTALLED && plugin != null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ExploreEntry)) {
            return false;
        }
        ExploreEntry that = (ExploreEntry) other;
        return item.getId().equals(that.item.getId())
                && state == that.state
                && Objects.equals(plugin == null ? null : plugin.getId(),
                that.plugin == null ? null : that.plugin.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hash(item.getId(), state,
                plugin == null ? null : plugin.getId());
    }
}
