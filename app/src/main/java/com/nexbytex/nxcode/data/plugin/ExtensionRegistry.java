package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Central store of extension contributions. Contributions are grouped by owning plugin;
 * cleanup is keyed by plugin id so disable/uninstall removes everything a plugin
 * registered — reliably, in one call.
 *
 * <p>{@link #getEnabled(ExtensionPoint)} filters contributions by the current enabled
 * state of their owning plugin, so a disabled plugin's extensions disappear without
 * losing its registration.
 */
public final class ExtensionRegistry {

    /** Answers whether a plugin is currently enabled (backed by {@link PluginRegistry}). */
    public interface EnabledCheck {
        boolean isEnabled(@Nullable String pluginId);
    }

    private final EnabledCheck enabledCheck;
    private final Map<String, List<ExtensionContribution>> byPlugin = new LinkedHashMap<>();

    public ExtensionRegistry(@NonNull EnabledCheck enabledCheck) {
        this.enabledCheck = enabledCheck;
    }

    /**
     * Registers a contribution, replacing any previous contribution with the same
     * extension id at the same point from the same plugin.
     */
    public void register(@NonNull ExtensionContribution contribution) {
        List<ExtensionContribution> contributions =
                byPlugin.computeIfAbsent(contribution.getPluginId(), key -> new ArrayList<>());
        contributions.removeIf(existing -> existing.getPoint() == contribution.getPoint()
                && existing.getExtensionId().equals(contribution.getExtensionId()));
        contributions.add(contribution);
    }

    public void registerAll(@Nullable List<ExtensionContribution> contributions) {
        if (contributions == null) {
            return;
        }
        for (ExtensionContribution contribution : contributions) {
            register(contribution);
        }
    }

    /** Removes every contribution owned by the plugin (disable/uninstall cleanup). */
    public void unregisterPlugin(@Nullable String pluginId) {
        if (pluginId != null) {
            byPlugin.remove(pluginId);
        }
    }

    /** All contributions at a point, regardless of owner state. */
    @NonNull
    public List<ExtensionContribution> getAll(@NonNull ExtensionPoint point) {
        List<ExtensionContribution> result = new ArrayList<>();
        for (List<ExtensionContribution> contributions : byPlugin.values()) {
            for (ExtensionContribution contribution : contributions) {
                if (contribution.getPoint() == point) {
                    result.add(contribution);
                }
            }
        }
        return result;
    }

    /** Contributions at a point whose owning plugin is currently enabled. */
    @NonNull
    public List<ExtensionContribution> getEnabled(@NonNull ExtensionPoint point) {
        List<ExtensionContribution> result = new ArrayList<>();
        for (Map.Entry<String, List<ExtensionContribution>> entry : byPlugin.entrySet()) {
            if (!enabledCheck.isEnabled(entry.getKey())) {
                continue;
            }
            for (ExtensionContribution contribution : entry.getValue()) {
                if (contribution.getPoint() == point) {
                    result.add(contribution);
                }
            }
        }
        return result;
    }

    /** Number of contributions registered for a plugin (0 when unknown). */
    public int count(@Nullable String pluginId) {
        List<ExtensionContribution> contributions =
                pluginId == null ? null : byPlugin.get(pluginId);
        return contributions == null ? 0 : contributions.size();
    }

    public int totalCount() {
        int total = 0;
        for (List<ExtensionContribution> contributions : byPlugin.values()) {
            total += contributions.size();
        }
        return total;
    }

    @NonNull
    public List<String> pluginIds() {
        return Collections.unmodifiableList(new ArrayList<>(byPlugin.keySet()));
    }
}
