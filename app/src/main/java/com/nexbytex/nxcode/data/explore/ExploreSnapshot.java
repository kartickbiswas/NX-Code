package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.PluginRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable render model: verified installed plugins and discovery entries for one query
 * and category, plus enough counts for the UI to distinguish an empty category from a
 * search with no matches.
 */
public final class ExploreSnapshot {

    private final String query;
    private final ExploreCategory category;
    private final List<PluginRecord> installedPlugins;
    private final List<ExploreEntry> entries;
    private final int categoryItemCount;
    private final int catalogItemCount;

    public ExploreSnapshot(@NonNull String query, @NonNull ExploreCategory category,
                           @NonNull List<PluginRecord> installedPlugins,
                           @NonNull List<ExploreEntry> entries,
                           int categoryItemCount, int catalogItemCount) {
        this.query = query;
        this.category = category;
        this.installedPlugins = Collections.unmodifiableList(
                new ArrayList<>(installedPlugins));
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.categoryItemCount = categoryItemCount;
        this.catalogItemCount = catalogItemCount;
    }

    @NonNull
    public String getQuery() {
        return query;
    }

    @NonNull
    public ExploreCategory getCategory() {
        return category;
    }

    @NonNull
    public List<PluginRecord> getInstalledPlugins() {
        return installedPlugins;
    }

    @NonNull
    public List<ExploreEntry> getEntries() {
        return entries;
    }

    /** Catalogue items matching the category before the search query is applied. */
    public int getCategoryItemCount() {
        return categoryItemCount;
    }

    /** Total catalogue entries (independent of query and category). */
    public int getCatalogItemCount() {
        return catalogItemCount;
    }

    public boolean hasQuery() {
        return !query.isEmpty();
    }

    public boolean hasInstalledSection() {
        return category.showsInstalledPlugins();
    }

    public boolean isInstalledEmpty() {
        return installedPlugins.isEmpty();
    }

    public boolean isDiscoveryEmpty() {
        return entries.isEmpty();
    }

    /** Everything the current filter would show is empty. */
    public boolean isEmpty() {
        return installedPlugins.isEmpty() && entries.isEmpty();
    }

    /** No item exists in the chosen category at all (search excluded). */
    public boolean isCategoryEmpty() {
        return categoryItemCount == 0;
    }

    public boolean isCatalogEmpty() {
        return catalogItemCount == 0;
    }
}
