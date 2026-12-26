package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.model.PluginRecord;
import com.nexbytex.nxcode.data.model.PluginType;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The plugins that genuinely exist in this build, registered as built-ins.
 *
 * <p>Everything listed here is a real, working capability of the current app:
 * the five project types (workspace creation + starter files through
 * {@code WorkspaceScaffold}) and the built-in NX Code themes. Ids and version match the
 * {@code pluginId}/{@code pluginVersion} already written into workspace manifests by
 * {@code WorkspaceManager}, so workspaces and the plugin registry reference the same
 * identity. No build/run tooling is claimed for any project type.
 *
 * <p>Placeholder catalogue entries (Java/Web language support, Markdown, Git, REST) are
 * deliberately absent: they are not implemented, so they are not registered.
 */
public final class BuiltinPluginCatalog {

    public static final String ID_BLANK = "builtin.blank";
    public static final String ID_WEBSITE = "builtin.website";
    public static final String ID_ANDROID = "builtin.android";
    public static final String ID_NODEJS = "builtin.nodejs";
    public static final String ID_PYTHON = "builtin.python";
    public static final String ID_THEMES = "builtin.themes";

    /** Same version WorkspaceManager stamps into .nxworkspace.json manifests. */
    public static final String BUILTIN_VERSION = "1.0.0";

    private static final String DATA_TYPE = "type";

    /** Display text provider so the catalog stays free of Android resources. */
    public interface Text {
        @NonNull
        String name(@NonNull String pluginId);

        @NonNull
        String description(@NonNull String pluginId);
    }

    private BuiltinPluginCatalog() {
    }

    /** Built-in records in catalog order (stable UI order). */
    @NonNull
    public static List<PluginRecord> records(@NonNull Text text, long now) {
        List<PluginRecord> records = new ArrayList<>();
        for (String id : orderedIds()) {
            records.add(new PluginRecord.Builder()
                    .id(id)
                    .name(text.name(id))
                    .description(text.description(id))
                    .version(BUILTIN_VERSION)
                    .apiVersion(PluginApiVersion.CURRENT)
                    .type(PluginType.BUILT_IN)
                    .entryPoint("")
                    .declaredPermissions(Collections.emptyList())
                    .grantedPermissions(Collections.emptyList())
                    .enabled(true)
                    .essential(true)
                    .installedAt(now)
                    .updatedAt(now)
                    .build());
        }
        return records;
    }

    /** Data-only contributions declared by the built-in plugins. */
    @NonNull
    public static Map<String, List<ExtensionContribution>> contributions() {
        Map<String, List<ExtensionContribution>> byPlugin = new LinkedHashMap<>();
        byPlugin.put(ID_BLANK, contributionsFor(ID_BLANK, WorkspaceRecord.TYPE_BLANK));
        byPlugin.put(ID_WEBSITE, contributionsFor(ID_WEBSITE, WorkspaceRecord.TYPE_WEBSITE));
        byPlugin.put(ID_ANDROID, contributionsFor(ID_ANDROID, WorkspaceRecord.TYPE_ANDROID));
        byPlugin.put(ID_NODEJS, contributionsFor(ID_NODEJS, WorkspaceRecord.TYPE_NODEJS));
        byPlugin.put(ID_PYTHON, contributionsFor(ID_PYTHON, WorkspaceRecord.TYPE_PYTHON));
        // NX Code themes are core capabilities: the plugin records their identity,
        // but themes are applied by ThemePrefs, not by a contribution.
        return byPlugin;
    }

    @NonNull
    private static List<ExtensionContribution> contributionsFor(@NonNull String pluginId,
                                                                @NonNull String type) {
        Map<String, String> data = new HashMap<>();
        data.put(DATA_TYPE, type);
        List<ExtensionContribution> contributions = new ArrayList<>();
        contributions.add(new ExtensionContribution(
                pluginId, ExtensionPoint.PROJECT_TYPE, "projectType." + type, data));
        return contributions;
    }

    @NonNull
    private static List<String> orderedIds() {
        List<String> ids = new ArrayList<>();
        ids.add(ID_BLANK);
        ids.add(ID_WEBSITE);
        ids.add(ID_ANDROID);
        ids.add(ID_NODEJS);
        ids.add(ID_PYTHON);
        ids.add(ID_THEMES);
        return ids;
    }
}
