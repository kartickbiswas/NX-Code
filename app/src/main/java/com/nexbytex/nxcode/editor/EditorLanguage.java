package com.nexbytex.nxcode.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Languages the built-in editor can highlight. Detection is by file-name extension only;
 * there is no content sniffing. Files with no recognised extension are {@link #PLAIN_TEXT},
 * which still renders in the editor but carries no syntax spans.
 */
public enum EditorLanguage {
    JAVASCRIPT("JavaScript", "js", "mjs", "cjs", "jsx"),
    TYPESCRIPT("TypeScript", "ts", "tsx"),
    JAVA("Java", "java"),
    PYTHON("Python", "py"),
    HTML("HTML", "html", "htm"),
    CSS("CSS", "css"),
    JSON("JSON", "json"),
    MARKDOWN("Markdown", "md", "markdown"),
    SHELL("Shell", "sh", "bash", "zsh"),
    SQL("SQL", "sql"),
    XML("XML", "xml"),
    PLAIN_TEXT("Plain text");

    private final String displayName;
    private final String[] extensions;

    EditorLanguage(@NonNull String displayName, @NonNull String... extensions) {
        this.displayName = displayName;
        this.extensions = extensions;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Resolves the language for a file name. A null or empty name, or one with no matching
     * extension, falls back to {@link #PLAIN_TEXT}.
     */
    @NonNull
    public static EditorLanguage fromFileName(@Nullable String fileName) {
        if (fileName == null) {
            return PLAIN_TEXT;
        }
        String name = fileName.trim();
        if (name.isEmpty()) {
            return PLAIN_TEXT;
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return PLAIN_TEXT;
        }
        String extension = name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        for (EditorLanguage language : values()) {
            for (String candidate : language.extensions) {
                if (candidate.equals(extension)) {
                    return language;
                }
            }
        }
        return PLAIN_TEXT;
    }
}
