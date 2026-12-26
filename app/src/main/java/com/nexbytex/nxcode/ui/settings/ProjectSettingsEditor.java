package com.nexbytex.nxcode.ui.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.preview.PreviewAssetResolver;
import com.nexbytex.nxcode.ui.run.RunTargetResolver;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Project Settings rules: validation and safe merging of the only configuration
 * value the app actually honours at runtime (the website entry file).
 *
 * <p>Merging always starts from the stored map, so keys this screen does not understand
 * — plugin or future configuration — are preserved untouched. Blank input clears the
 * entry so Run falls back to index.html discovery.
 */
public final class ProjectSettingsEditor {

    /** Result of validating an entry file before it is persisted. */
    public enum EntryOutcome {
        /** Blank input: no entry configured, Run discovers index.html. */
        DEFAULT,
        /** Safe, project-relative HTML path. */
        OK,
        /** Absolute, traversal, encoded or otherwise unsafe path. */
        INVALID_PATH,
        /** Safe path, but not an HTML document the preview can serve. */
        NOT_HTML
    }

    private ProjectSettingsEditor() {
    }

    @NonNull
    public static EntryOutcome validateEntry(@Nullable String rawEntry) {
        if (rawEntry == null) {
            return EntryOutcome.DEFAULT;
        }
        String trimmed = rawEntry.trim();
        if (trimmed.isEmpty()) {
            return EntryOutcome.DEFAULT;
        }
        if (!PreviewAssetResolver.isSafeRelativePath(trimmed)) {
            return EntryOutcome.INVALID_PATH;
        }
        String lower = trimmed.toLowerCase(Locale.US);
        if (!lower.endsWith(".html") && !lower.endsWith(".htm")) {
            return EntryOutcome.NOT_HTML;
        }
        return EntryOutcome.OK;
    }

    /**
     * Returns {@code configuration} with the entry file set to {@code rawEntry} (trimmed)
     * or removed when blank. Every other key is carried over unchanged.
     */
    @NonNull
    public static Map<String, String> applyEntry(@Nullable Map<String, String> configuration,
                                                 @Nullable String rawEntry) {
        Map<String, String> merged = new LinkedHashMap<>(configuration == null
                ? Collections.<String, String>emptyMap() : configuration);
        String trimmed = rawEntry == null ? "" : rawEntry.trim();
        if (trimmed.isEmpty()) {
            merged.remove(RunTargetResolver.KEY_ENTRY);
        } else {
            merged.put(RunTargetResolver.KEY_ENTRY, trimmed);
        }
        return merged;
    }

    /**
     * True when the type-specific section owns this configuration key, so the read-only
     * raw list does not show it twice.
     */
    public static boolean isManagedKey(@Nullable String type, @NonNull String key) {
        return WorkspaceRecord.TYPE_WEBSITE.equals(type) && RunTargetResolver.KEY_ENTRY.equals(key);
    }

    /** True when this project type has settings the app can actually act on today. */
    public static boolean hasTypeSpecificSettings(@Nullable String type) {
        return WorkspaceRecord.TYPE_WEBSITE.equals(type);
    }
}
