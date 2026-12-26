package com.nexbytex.nxcode.data.explore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One local Store entry. Entries are plain data: no network, no plugin code and no
 * installation state. Installation state is resolved against the plugin registry by
 * {@link ExploreRepository}.
 */
public final class ExploreItem {

    private final String id;
    private final ExploreItemType type;
    private final String title;
    private final String summary;
    private final String details;
    private final List<String> keywords;
    private final String pluginId;
    private final String projectType;

    private ExploreItem(@NonNull Builder builder) {
        this.id = builder.id;
        this.type = builder.type;
        this.title = builder.title;
        this.summary = builder.summary;
        this.details = builder.details;
        this.keywords = Collections.unmodifiableList(new ArrayList<>(builder.keywords));
        this.pluginId = builder.pluginId;
        this.projectType = builder.projectType;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public ExploreItemType getType() {
        return type;
    }

    @NonNull
    public String getTitle() {
        return title;
    }

    @NonNull
    public String getSummary() {
        return summary;
    }

    @NonNull
    public String getDetails() {
        return details;
    }

    @NonNull
    public List<String> getKeywords() {
        return keywords;
    }

    /** Registry id for plugin entries; null for templates and guides. */
    @Nullable
    public String getPluginId() {
        return pluginId;
    }

    /** Workspace type for project templates; null for plugins and guides. */
    @Nullable
    public String getProjectType() {
        return projectType;
    }

    public boolean isPlugin() {
        return type == ExploreItemType.PLUGIN;
    }

    public boolean isProjectTemplate() {
        return projectType != null && !projectType.isEmpty();
    }

    public boolean isGuide() {
        return type == ExploreItemType.RESOURCE && !isProjectTemplate();
    }

    /** Case-insensitive match over the visible and searchable fields. */
    public boolean matchesQuery(@NonNull String normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            return true;
        }
        if (contains(title, normalizedQuery)
                || contains(summary, normalizedQuery)
                || contains(details, normalizedQuery)
                || contains(id, normalizedQuery)
                || contains(pluginId, normalizedQuery)
                || contains(projectType, normalizedQuery)) {
            return true;
        }
        for (String keyword : keywords) {
            if (contains(keyword, normalizedQuery)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(@Nullable String value, @NonNull String query) {
        return value != null && value.toLowerCase(Locale.US).contains(query);
    }

    public static final class Builder {

        private final String id;
        private final ExploreItemType type;
        private String title = "";
        private String summary = "";
        private String details = "";
        private List<String> keywords = Collections.emptyList();
        private String pluginId;
        private String projectType;

        public Builder(@NonNull String id, @NonNull ExploreItemType type) {
            this.id = id;
            this.type = type;
        }

        @NonNull
        public Builder title(@NonNull String value) {
            title = value;
            return this;
        }

        @NonNull
        public Builder summary(@NonNull String value) {
            summary = value;
            return this;
        }

        @NonNull
        public Builder details(@NonNull String value) {
            details = value;
            return this;
        }

        @NonNull
        public Builder keywords(@NonNull String... values) {
            List<String> list = new ArrayList<>();
            Collections.addAll(list, values);
            keywords = list;
            return this;
        }

        @NonNull
        public Builder pluginId(@Nullable String value) {
            pluginId = value;
            return this;
        }

        @NonNull
        public Builder projectType(@Nullable String value) {
            projectType = value;
            return this;
        }

        @NonNull
        public ExploreItem build() {
            return new ExploreItem(this);
        }
    }
}
