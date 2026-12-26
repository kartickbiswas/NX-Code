package com.nexbytex.nxcode.ui.explore;

import android.content.Context;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.explore.ExploreItem;
import com.nexbytex.nxcode.data.explore.ExploreItemType;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * The bundled, local-first Store catalogue. Everything listed here is either a real bundled
 * capability (project templates and guides) or an honest not-installed community listing.
 * No entry downloads content or claims installation.
 */
public final class ExploreCatalogSource {

    private ExploreCatalogSource() {
    }

    @NonNull
    public static List<ExploreItem> load(@NonNull Context context) {
        List<ExploreItem> items = new ArrayList<>();

        items.add(plugin(context, "catalog.plugin.markdown", "community.markdown",
                R.string.explore_catalog_markdown_title,
                R.string.explore_catalog_markdown_summary,
                "markdown md preview docs editor"));
        items.add(plugin(context, "catalog.plugin.git", "community.git",
                R.string.explore_catalog_git_title,
                R.string.explore_catalog_git_summary,
                "git version control history status"));
        items.add(plugin(context, "catalog.plugin.rest", "community.rest",
                R.string.explore_catalog_rest_title,
                R.string.explore_catalog_rest_summary,
                "rest http api client request"));

        items.add(new ExploreItem.Builder("catalog.website.starter",
                ExploreItemType.WEBSITE_SCRIPT)
                .title(context.getString(R.string.explore_catalog_website_title))
                .summary(context.getString(R.string.explore_catalog_website_summary))
                .details(context.getString(R.string.explore_catalog_website_details))
                .keywords("website", "html", "css", "javascript", "js", "web", "site",
                        "template", "landing")
                .projectType(WorkspaceRecord.TYPE_WEBSITE)
                .build());

        items.add(template(context, ExploreItemType.APP, "catalog.app.android",
                WorkspaceRecord.TYPE_ANDROID,
                R.string.explore_catalog_android_title,
                R.string.explore_catalog_android_summary,
                R.string.explore_catalog_android_details,
                "android", "app", "java", "sdk", "apk", "mobile", "template"));
        items.add(template(context, ExploreItemType.APP, "catalog.app.node",
                WorkspaceRecord.TYPE_NODEJS,
                R.string.explore_catalog_node_title,
                R.string.explore_catalog_node_summary,
                R.string.explore_catalog_node_details,
                "node", "nodejs", "javascript", "typescript", "js", "backend", "template"));
        items.add(template(context, ExploreItemType.APP, "catalog.app.python",
                WorkspaceRecord.TYPE_PYTHON,
                R.string.explore_catalog_python_title,
                R.string.explore_catalog_python_summary,
                R.string.explore_catalog_python_details,
                "python", "py", "script", "template"));

        items.add(template(context, ExploreItemType.RESOURCE, "catalog.resource.blank",
                WorkspaceRecord.TYPE_BLANK,
                R.string.explore_catalog_blank_title,
                R.string.explore_catalog_blank_summary,
                R.string.explore_catalog_blank_details,
                "blank", "empty", "workspace", "template"));
        items.add(new ExploreItem.Builder("catalog.resource.packages",
                ExploreItemType.RESOURCE)
                .title(context.getString(R.string.explore_catalog_packages_title))
                .summary(context.getString(R.string.explore_catalog_packages_summary))
                .details(context.getString(R.string.explore_catalog_packages_details))
                .keywords("nxplugin", "package", "plugin", "manifest", "install", "local")
                .build());
        items.add(new ExploreItem.Builder("catalog.resource.permissions",
                ExploreItemType.RESOURCE)
                .title(context.getString(R.string.explore_catalog_permissions_title))
                .summary(context.getString(R.string.explore_catalog_permissions_summary))
                .details(context.getString(R.string.explore_catalog_permissions_details))
                .keywords("permission", "grant", "workspace", "read", "write", "terminal",
                        "network")
                .build());
        return items;
    }

    @NonNull
    private static ExploreItem plugin(@NonNull Context context, @NonNull String id,
                                      @NonNull String pluginId, int titleRes, int summaryRes,
                                      @NonNull String... keywords) {
        String title = context.getString(titleRes);
        String summary = context.getString(summaryRes);
        return new ExploreItem.Builder(id, ExploreItemType.PLUGIN)
                .title(title)
                .summary(summary)
                .details(context.getString(R.string.explore_catalog_plugin_details,
                        title, summary))
                .keywords(keywords)
                .pluginId(pluginId)
                .build();
    }

    @NonNull
    private static ExploreItem template(@NonNull Context context,
                                        @NonNull ExploreItemType type, @NonNull String id,
                                        @NonNull String projectType, int titleRes,
                                        int summaryRes, int detailsRes,
                                        @NonNull String... keywords) {
        return new ExploreItem.Builder(id, type)
                .title(context.getString(titleRes))
                .summary(context.getString(summaryRes))
                .details(context.getString(detailsRes))
                .keywords(keywords)
                .projectType(projectType)
                .build();
    }
}
