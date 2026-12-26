package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory index of installed plugins, persisted through {@link PluginStorage} after
 * every mutation. Insertion order is preserved so the UI renders a stable list.
 *
 * <p>Threading: single-threaded by contract — {@link PluginManager} owns all access,
 * which matches the synchronous SharedPreferences/package metadata it persists.
 */
public final class PluginRegistry {

    private final PluginStorage storage;
    private final Map<String, PluginRecord> records = new LinkedHashMap<>();

    public PluginRegistry(@NonNull PluginStorage storage) {
        this.storage = storage;
    }

    /** Replaces in-memory state with the persisted document. */
    public void load() {
        records.clear();
        for (PluginRecord record : storage.loadRecords()) {
            records.put(record.getId(), record);
        }
    }

    @NonNull
    public List<PluginRecord> getAll() {
        return Collections.unmodifiableList(new ArrayList<>(records.values()));
    }

    @Nullable
    public PluginRecord find(@Nullable String id) {
        return id == null ? null : records.get(id);
    }

    /** Inserts or replaces the record and persists the registry. */
    public void put(@NonNull PluginRecord record) {
        records.put(record.getId(), record);
        persist();
    }

    /** Removes the record and persists the registry. */
    public boolean remove(@NonNull String id) {
        boolean removed = records.remove(id) != null;
        if (removed) {
            persist();
        }
        return removed;
    }

    public int size() {
        return records.size();
    }

    private void persist() {
        storage.saveRecords(new ArrayList<>(records.values()));
    }
}
