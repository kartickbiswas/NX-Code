package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Local-first Store repository. The catalogue is bundled with the app; the only live state
 * is the plugin registry, which is read through {@link ExplorePluginSource}.
 *
 * <p>Rules:
 * <ul>
 *   <li>Installed plugins appear only in the installed section and only when the plugin
 *       registry actually contains their id.</li>
 *   <li>A catalogue plugin with no registry record is {@code NOT_INSTALLED}; it never
 *       claims to be installed.</li>
 *   <li>Project templates are {@code AVAILABLE} only when an enabled plugin contributes
 *       their project type.</li>
 *   <li>There is no remote catalogue: nothing here downloads or installs anything.</li>
 * </ul>
 */
public final class ExploreRepository implements ExploreDataSource {

    private final List<ExploreItem> catalog;
    private final ExplorePluginSource plugins;

    public ExploreRepository(@NonNull List<ExploreItem> catalog,
                             @NonNull ExplorePluginSource plugins) {
        this.catalog = Collections.unmodifiableList(new ArrayList<>(catalog));
        this.plugins = plugins;
    }

    @NonNull
    @Override
    public ExploreSnapshot load(@Nullable String query,
                                @NonNull ExploreCategory category) {
        String normalized = normalize(query);
        Map<String, ExploreItem> catalogPlugins = new HashMap<>();
        for (ExploreItem item : catalog) {
            if (item.getPluginId() != null) {
                catalogPlugins.put(item.getPluginId(), item);
            }
        }

        List<PluginRecord> installed = category.showsInstalledPlugins()
                ? filterInstalled(normalized, catalogPlugins)
                : Collections.emptyList();

        List<ExploreEntry> entries = new ArrayList<>();
        int categoryItemCount = 0;
        for (ExploreItem item : catalog) {
            if (!category.matches(item)) {
                continue;
            }
            categoryItemCount++;
            if (!item.matchesQuery(normalized)) {
                continue;
            }
            if (item.isPlugin()) {
                PluginRecord record = item.getPluginId() == null
                        ? null : plugins.findPlugin(item.getPluginId());
                if (record != null) {
                    // Verified installed: it belongs to the installed section, never the
                    // discovery list. The installed filter above includes it when it
                    // matches the same query.
                    continue;
                }
                entries.add(new ExploreEntry(item, ExploreItemState.NOT_INSTALLED, null));
                continue;
            }
            if (item.isProjectTemplate()) {
                boolean available = plugins.isProjectTypeAvailable(
                        item.getProjectType() == null ? "" : item.getProjectType());
                entries.add(new ExploreEntry(item,
                        available ? ExploreItemState.AVAILABLE : ExploreItemState.UNAVAILABLE,
                        null));
                continue;
            }
            entries.add(new ExploreEntry(item, ExploreItemState.AVAILABLE, null));
        }

        return new ExploreSnapshot(normalized, category, installed, entries,
                categoryItemCount, catalog.size());
    }

    @NonNull
    private List<PluginRecord> filterInstalled(
            @NonNull String query, @NonNull Map<String, ExploreItem> catalogPlugins) {
        List<PluginRecord> installed = new ArrayList<>();
        for (PluginRecord record : plugins.installedPlugins()) {
            if (matchesInstalled(record, query, catalogPlugins.get(record.getId()))) {
                installed.add(record);
            }
        }
        return installed;
    }

    /** A record matches on its own fields or on its catalogue entry's fields. */
    private static boolean matchesInstalled(@NonNull PluginRecord record,
                                            @NonNull String query,
                                            @Nullable ExploreItem catalogItem) {
        if (contains(record.getName(), query)
                || contains(record.getDescription(), query)
                || contains(record.getId(), query)
                || contains(record.getVersion(), query)) {
            return true;
        }
        return catalogItem != null && catalogItem.matchesQuery(query);
    }

    @NonNull
    private static String normalize(@Nullable String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.US);
    }

    private static boolean contains(@Nullable String value, @NonNull String query) {
        return value != null && value.toLowerCase(Locale.US).contains(query);
    }
}
