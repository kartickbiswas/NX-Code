package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Which workspace files may be shared as text context. The list is deliberately
 * an allow-list: an unknown extension is not assumed to be text, because
 * decoding arbitrary bytes as UTF-8 would silently corrupt the prompt.
 *
 * <p>{@link #looksBinary(byte[])} is a second, content-based check: a file with
 * a supported extension can still be binary (a mislabelled asset), so callers
 * that validate types sniff the first bytes before decoding.</p>
 */
public final class AiContextFileTypes {

    private static final Set<String> EXTENSIONS = new HashSet<>(Arrays.asList(
            "java", "kt", "kts", "gradle", "xml", "json", "md", "markdown", "txt",
            "html", "htm", "css", "scss", "less", "js", "mjs", "cjs", "jsx",
            "ts", "tsx", "vue", "svelte", "py", "sh", "bash", "zsh", "bat",
            "ps1", "sql", "yml", "yaml", "properties", "c", "h", "cc", "cpp",
            "hpp", "cs", "go", "rs", "rb", "php", "swift", "dart", "lua", "ini",
            "toml", "cfg", "conf", "log", "csv", "tsv", "pro", "gitignore"));

    /**
     * Extension-less text files, lowercased. Hidden config files are listed
     * explicitly: their dotted name is not an extension.
     */
    private static final Set<String> NAMES = new HashSet<>(Arrays.asList(
            "readme", "license", "licence", "notice", "changelog", "dockerfile",
            "makefile", "gradlew", "procfile", "cmakelists.txt",
            ".gitignore", ".gitattributes", ".dockerignore", ".editorconfig",
            ".prettierrc", ".eslintrc", ".babelrc"));

    private static final int SNIFF_BYTES = 8000;
    private static final int BINARY_MIN_SAMPLES = 64;
    private static final int BINARY_CONTROL_PERCENT = 5;

    private AiContextFileTypes() {
    }

    /** True when this file name denotes a text format NX Code can share. */
    public static boolean isSupported(@Nullable String fileName) {
        if (fileName == null) {
            return false;
        }
        String name = fileName.trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty()) {
            return false;
        }
        if (NAMES.contains(name)) {
            return true;
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return false;
        }
        return EXTENSIONS.contains(name.substring(dot + 1));
    }

    /**
     * Heuristic binary sniff over the first bytes: a NUL byte or a meaningful
     * share of control characters marks the content as binary. Text with only
     * tabs and line breaks stays text.
     */
    public static boolean looksBinary(@Nullable byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return false;
        }
        int limit = Math.min(bytes.length, SNIFF_BYTES);
        int control = 0;
        for (int i = 0; i < limit; i++) {
            int octet = bytes[i] & 0xFF;
            if (octet == 0) {
                return true;
            }
            if (octet < 0x20 && octet != '\t' && octet != '\n' && octet != '\r'
                    && octet != '\f') {
                control++;
            }
        }
        return limit >= BINARY_MIN_SAMPLES
                && control * 100 / limit > BINARY_CONTROL_PERCENT;
    }

    /** The lowercased extension without the dot, or {@code null}. */
    @Nullable
    public static String extensionOf(@NonNull String fileName) {
        String name = fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return null;
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
