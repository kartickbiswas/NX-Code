package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure rules for the two automatic AI context preferences
 * ({@code ai_include_open_file}, {@code ai_include_project_files}).
 *
 * <p>Nothing here reads a file: the caller builds the candidate sources from
 * the existing context classes, and these helpers decide which of them may be
 * added and in what order. Keeping the rules free of Android types makes the
 * duplicate-suppression and path validation directly testable on the JVM.</p>
 */
public final class AiAutoContext {

    /** Upper bound on remembered project files, independent of the pref contents. */
    public static final int MAX_PROJECT_FILES = 8;
    private static final int MAX_PATH_CHARS = 200;

    private AiAutoContext() {
    }

    /**
     * Explicitly attached items stay first and in their own order. An automatic
     * item is appended only when no attachment with the same id exists yet, so
     * a file the user already attached is never sent twice.
     */
    @NonNull
    public static List<AiContextAttachment> combine(
            @NonNull List<AiContextAttachment> explicit,
            @NonNull List<AiContextAttachment> automatic) {
        if (automatic.isEmpty()) {
            return explicit;
        }
        List<AiContextAttachment> merged = new ArrayList<>(explicit.size() + automatic.size());
        Set<String> ids = new HashSet<>();
        for (AiContextAttachment attachment : explicit) {
            ids.add(attachment.getId());
            merged.add(attachment);
        }
        for (AiContextAttachment attachment : automatic) {
            if (ids.add(attachment.getId())) {
                merged.add(attachment);
            }
        }
        return merged;
    }

    /**
     * Normalizes stored project-file paths: trims, drops unsafe or unsupported
     * entries, de-duplicates and caps the count. A damaged preference therefore
     * silently contributes less context instead of an invalid read.
     */
    @NonNull
    public static List<String> sanitizePaths(@Nullable List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String candidate : raw) {
            String path = sanitizePath(candidate);
            if (!path.isEmpty()) {
                unique.add(path);
                if (unique.size() == MAX_PROJECT_FILES) {
                    break;
                }
            }
        }
        return unique.isEmpty()
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(unique));
    }

    /**
     * Returns the safe, normalized form of a workspace-relative path, or the
     * empty string when it must not be used: absolute paths, traversal, empty
     * segments, over-long values, sensitive names and non-text formats are all
     * refused.
     */
    @NonNull
    public static String sanitizePath(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().replace('\\', '/');
        while (value.startsWith("./")) {
            value = value.substring(2);
        }
        if (value.isEmpty() || value.length() > MAX_PATH_CHARS || value.startsWith("/")) {
            return "";
        }
        String[] segments = value.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return "";
            }
        }
        String fileName = segments[segments.length - 1];
        if (SensitiveFileNames.isSensitive(fileName)
                || !AiContextFileTypes.isSupported(fileName)) {
            return "";
        }
        return value;
    }
}
