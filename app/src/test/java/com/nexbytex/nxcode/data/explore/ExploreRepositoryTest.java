package com.nexbytex.nxcode.data.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Store filtering, search and installed-state truthfulness. */
public class ExploreRepositoryTest {

    private final List<ExploreItem> catalog = new ArrayList<>();
    private final FakePlugins plugins = new FakePlugins();

    @Before
    public void setUp() {
        catalog.clear();
        plugins.records.clear();
        plugins.availableTypes.clear();
    }

    private ExploreSnapshot snapshotOf(@Nullable String query,
                                      @NonNull ExploreCategory category) {
        return new ExploreRepository(catalog, plugins).load(query, category);
    }

    @Test
    public void catalogPluginWithoutRecordIsNeverReportedInstalled() {
        catalog.add(plugin("catalog.md", "community.md", "Markdown Preview", "markdown"));
        plugins.records.add(record("builtin.website", "Website Project Type", PluginType.BUILT_IN));

        ExploreSnapshot snapshot = snapshotOf(null, ExploreCategory.ALL);

        assertEquals(1, snapshot.getInstalledPlugins().size());
        assertEquals("builtin.website", snapshot.getInstalledPlugins().get(0).getId());
        assertEquals(1, snapshot.getEntries().size());
        ExploreEntry entry = snapshot.getEntries().get(0);
        assertEquals(ExploreItemState.NOT_INSTALLED, entry.getState());
        assertNull(entry.getPlugin());
        assertFalse(entry.isInstalledVerified());
    }

    @Test
    public void verifiedRecordMovesCatalogPluginIntoInstalledSectionOnly() {
        catalog.add(plugin("catalog.md", "community.md", "Markdown Preview", "markdown"));
        plugins.records.add(record("community.md", "Markdown Preview", PluginType.COMMUNITY));

        ExploreSnapshot snapshot = snapshotOf(null, ExploreCategory.PLUGINS);

        assertEquals(1, snapshot.getInstalledPlugins().size());
        assertTrue(snapshot.isDiscoveryEmpty());
        assertFalse(snapshot.isEmpty());
        assertEquals(1, snapshot.getCatalogItemCount());
    }

    @Test
    public void installedSearchMatchesRecordFieldsAndCatalogMetadata() {
        catalog.add(plugin("catalog.web", "builtin.website", "Website Project Type", "website"));
        plugins.records.add(record("builtin.website", "Site Type", PluginType.BUILT_IN));

        assertEquals(1, snapshotOf("site", ExploreCategory.PLUGINS)
                .getInstalledPlugins().size());
        assertEquals(1, snapshotOf("website", ExploreCategory.PLUGINS)
                .getInstalledPlugins().size());
        assertEquals(1, snapshotOf("1.0.0", ExploreCategory.PLUGINS)
                .getInstalledPlugins().size());
        assertTrue(snapshotOf("nope", ExploreCategory.PLUGINS).isEmpty());
    }

    @Test
    public void categoryLimitsDiscoveryButCountsStayIndependent() {
        catalog.add(plugin("catalog.md", "community.md", "Markdown", "markdown"));
        catalog.add(template("catalog.web", ExploreItemType.WEBSITE_SCRIPT,
                "Website", "Website Starter"));
        catalog.add(template("catalog.android", ExploreItemType.APP, "Android", "Android App"));
        catalog.add(guide("catalog.guide", "Installing packages", "package"));

        ExploreSnapshot all = snapshotOf(null, ExploreCategory.ALL);
        assertEquals(4, all.getCategoryItemCount());
        assertEquals(4, all.getCatalogItemCount());
        assertEquals(4, all.getEntries().size());
        assertTrue(all.hasInstalledSection());

        ExploreSnapshot apps = snapshotOf(null, ExploreCategory.APPS);
        assertEquals(1, apps.getCategoryItemCount());
        assertEquals(4, apps.getCatalogItemCount());
        assertEquals(1, apps.getEntries().size());
        assertFalse(apps.hasInstalledSection());
        assertTrue(apps.getInstalledPlugins().isEmpty());
        assertEquals("Android App", apps.getEntries().get(0).getItem().getTitle());
    }

    @Test
    public void templateAvailabilityFollowsEnabledContributions() {
        catalog.add(template("catalog.web", ExploreItemType.WEBSITE_SCRIPT,
                "Website", "Website Starter"));
        catalog.add(template("catalog.android", ExploreItemType.APP, "Android", "Android App"));
        plugins.availableTypes.add("Website");

        ExploreSnapshot snapshot = snapshotOf(null, ExploreCategory.ALL);

        assertEquals(ExploreItemState.AVAILABLE, stateOf(snapshot, "catalog.web"));
        assertEquals(ExploreItemState.UNAVAILABLE, stateOf(snapshot, "catalog.android"));
    }

    @Test
    public void noResultsIsDistinctFromEmptyCategory() {
        catalog.add(guide("catalog.guide", "Installing packages", "package"));

        ExploreSnapshot noMatch = snapshotOf("zzz", ExploreCategory.RESOURCES);
        assertTrue(noMatch.isEmpty());
        assertTrue(noMatch.hasQuery());
        assertFalse(noMatch.isCategoryEmpty());
        assertEquals(1, noMatch.getCategoryItemCount());

        ExploreSnapshot emptyCategory = snapshotOf(null, ExploreCategory.APPS);
        assertTrue(emptyCategory.isEmpty());
        assertFalse(emptyCategory.hasQuery());
        assertTrue(emptyCategory.isCategoryEmpty());
    }

    @Test
    public void queryIsTrimmedAndCaseInsensitive() {
        catalog.add(plugin("catalog.md", "community.md", "Markdown Preview", "markdown"));

        ExploreSnapshot snapshot = snapshotOf("  MARKDOWN  ", ExploreCategory.PLUGINS);

        assertEquals("markdown", snapshot.getQuery());
        assertEquals(1, snapshot.getEntries().size());
    }

    @Test
    public void pluginEntryWithoutRegistryIdStaysNotInstalled() {
        catalog.add(new ExploreItem.Builder("catalog.detached", ExploreItemType.PLUGIN)
                .title("Detached")
                .summary("No registry id")
                .build());

        ExploreSnapshot snapshot = snapshotOf(null, ExploreCategory.PLUGINS);

        assertEquals(ExploreItemState.NOT_INSTALLED,
                snapshot.getEntries().get(0).getState());
        assertNull(snapshot.getEntries().get(0).getPlugin());
    }

    private static ExploreItemState stateOf(@NonNull ExploreSnapshot snapshot,
                                            @NonNull String itemId) {
        for (ExploreEntry entry : snapshot.getEntries()) {
            if (itemId.equals(entry.getItem().getId())) {
                return entry.getState();
            }
        }
        throw new AssertionError("missing entry " + itemId);
    }

    @NonNull
    private static PluginRecord record(@NonNull String id, @NonNull String name,
                                       @NonNull PluginType type) {
        return new PluginRecord.Builder()
                .id(id)
                .name(name)
                .description("Description")
                .version("1.0.0")
                .apiVersion(1)
                .type(type)
                .entryPoint("")
                .declaredPermissions(Collections.emptyList())
                .grantedPermissions(Collections.emptyList())
                .enabled(true)
                .essential(type == PluginType.BUILT_IN)
                .build();
    }

    @NonNull
    private static ExploreItem plugin(@NonNull String id, @NonNull String pluginId,
                                      @NonNull String title, @NonNull String... keywords) {
        return new ExploreItem.Builder(id, ExploreItemType.PLUGIN)
                .title(title)
                .summary(title + " summary")
                .keywords(keywords)
                .pluginId(pluginId)
                .build();
    }

    @NonNull
    private static ExploreItem template(@NonNull String id, @NonNull ExploreItemType type,
                                        @NonNull String projectType, @NonNull String title) {
        return new ExploreItem.Builder(id, type)
                .title(title)
                .summary(title + " summary")
                .projectType(projectType)
                .build();
    }

    @NonNull
    private static ExploreItem guide(@NonNull String id, @NonNull String title,
                                     @NonNull String... keywords) {
        return new ExploreItem.Builder(id, ExploreItemType.RESOURCE)
                .title(title)
                .summary(title + " summary")
                .keywords(keywords)
                .build();
    }

    private static final class FakePlugins implements ExplorePluginSource {

        final List<PluginRecord> records = new ArrayList<>();
        final Set<String> availableTypes = new HashSet<>();

        @NonNull
        @Override
        public List<PluginRecord> installedPlugins() {
            return new ArrayList<>(records);
        }

        @Nullable
        @Override
        public PluginRecord findPlugin(@NonNull String pluginId) {
            for (PluginRecord record : records) {
                if (record.getId().equals(pluginId)) {
                    return record;
                }
            }
            return null;
        }

        @Override
        public boolean isProjectTypeAvailable(@NonNull String projectType) {
            return availableTypes.contains(projectType);
        }
    }
}
