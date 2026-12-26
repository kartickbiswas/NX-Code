package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe in-memory index of tools, mirroring {@link AiProviderRegistry}:
 * explicit registration, duplicate ids rejected (first wins), insertion order
 * preserved for stable UI listings.
 */
public final class AiToolRegistry {

    private final Map<String, AiTool> tools = new LinkedHashMap<>();

    /** Returns {@code false} for a null tool, blank id, or duplicate id. */
    public synchronized boolean register(@NonNull AiTool tool) {
        if (tool == null) {
            return false;
        }
        String id = tool.getId();
        if (id == null || id.trim().isEmpty() || tools.containsKey(id)) {
            return false;
        }
        tools.put(id, tool);
        return true;
    }

    /** Removes a tool; returns {@code false} when the id was unknown. */
    public synchronized boolean unregister(@Nullable String toolId) {
        return toolId != null && tools.remove(toolId) != null;
    }

    /** The tool with this id, or {@code null} when unknown. */
    @Nullable
    public synchronized AiTool find(@Nullable String toolId) {
        return toolId == null ? null : tools.get(toolId);
    }

    /** Unmodifiable snapshot in registration order. */
    @NonNull
    public synchronized List<AiTool> getTools() {
        return Collections.unmodifiableList(new ArrayList<>(tools.values()));
    }

    public synchronized int size() {
        return tools.size();
    }
}
