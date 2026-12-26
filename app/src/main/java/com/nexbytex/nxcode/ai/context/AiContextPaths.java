package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Derives workspace-relative paths for context labels. Inputs are the
 * human-readable labels returned by the storage abstraction
 * ({@code WorkspaceStorage.describeTree}), never raw URIs, so the result is
 * stable and log-safe.
 */
public final class AiContextPaths {

    private AiContextPaths() {
    }

    /**
     * Returns the path of {@code fileName} inside {@code parentLabel} relative
     * to {@code rootLabel}, for example {@code app/src/Main.java}.
     *
     * <p>Falls back to the bare file name whenever the labels are missing, do
     * not nest, or would produce a traversing path — a slightly less precise
     * label is always preferable to a wrong or unsafe one.</p>
     */
    @NonNull
    public static String relativize(@Nullable String rootLabel,
                                    @Nullable String parentLabel,
                                    @NonNull String fileName) {
        String name = fileName.trim();
        String root = normalize(rootLabel);
        String parent = normalize(parentLabel);
        if (root.isEmpty() || parent.isEmpty() || name.isEmpty()) {
            return name;
        }
        String relativeDir;
        if (parent.equals(root)) {
            relativeDir = "";
        } else if (parent.startsWith(root + "/")) {
            relativeDir = parent.substring(root.length() + 1);
        } else {
            return name;
        }
        if (relativeDir.contains("..")) {
            return name;
        }
        String combined = relativeDir.isEmpty() ? name : relativeDir + "/" + name;
        return combined.contains("..") ? name : combined;
    }

    @NonNull
    private static String normalize(@Nullable String label) {
        if (label == null) {
            return "";
        }
        String value = label.trim().replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
