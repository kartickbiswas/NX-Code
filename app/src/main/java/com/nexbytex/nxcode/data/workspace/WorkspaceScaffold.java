package com.nexbytex.nxcode.data.workspace;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.storage.WorkspaceStorage;

import java.util.Locale;
import java.util.Map;

/**
 * Writes the initial project structure for a freshly created workspace, per project type:
 *
 * <ul>
 *   <li>Blank — no files (empty workspace)</li>
 *   <li>Website — index.html, style.css, script.js</li>
 *   <li>Android — no files (the build tooling owns the skeleton)</li>
 *   <li>Node.js — package.json plus index.js, or tsconfig.json + src/index.ts for TypeScript</li>
 *   <li>Python — main.py</li>
 * </ul>
 *
 * <p>Any failed write aborts the whole scaffold so the caller can clean the folder up.
 * Pure JVM logic: only {@link WorkspaceStorage} I/O is involved, so it is unit-testable
 * against the fake storage.
 */
public final class WorkspaceScaffold {

    /** Configuration key carrying the selected Technology for the workspace type. */
    public static final String KEY_TECHNOLOGY = "technology";

    private static final String TECHNOLOGY_TYPESCRIPT = "TypeScript";

    private WorkspaceScaffold() {
    }

    /** Writes the initial files. Returns false as soon as any write fails. */
    public static boolean write(@NonNull WorkspaceStorage storage, @NonNull String directory,
                                @NonNull String type, @NonNull String name,
                                @NonNull Map<String, String> configuration) {
        if (WorkspaceRecord.TYPE_WEBSITE.equals(type)) {
            return website(storage, directory, name);
        }
        if (WorkspaceRecord.TYPE_NODEJS.equals(type)) {
            return nodejs(storage, directory, name,
                    configuration.get(KEY_TECHNOLOGY));
        }
        if (WorkspaceRecord.TYPE_PYTHON.equals(type)) {
            return python(storage, directory, name);
        }
        // Blank and Android start without files.
        return true;
    }

    private static boolean website(@NonNull WorkspaceStorage storage, @NonNull String directory,
                                   @NonNull String name) {
        String title = htmlEscape(name);
        String index = "<!DOCTYPE html>\n"
                + "<html lang=\"en\">\n"
                + "<head>\n"
                + "  <meta charset=\"UTF-8\">\n"
                + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n"
                + "  <title>" + title + "</title>\n"
                + "  <link rel=\"stylesheet\" href=\"style.css\">\n"
                + "</head>\n"
                + "<body>\n"
                + "  <h1>" + title + "</h1>\n"
                + "  <script src=\"script.js\"></script>\n"
                + "</body>\n"
                + "</html>\n";
        String css = "* {\n"
                + "  box-sizing: border-box;\n"
                + "}\n"
                + "body {\n"
                + "  font-family: sans-serif;\n"
                + "  margin: 0;\n"
                + "  padding: 1rem;\n"
                + "}\n";
        String js = "console.log(\"Hello from " + jsEscape(name) + "\");\n";
        return storage.writeFileAtomic(directory, "index.html", index)
                && storage.writeFileAtomic(directory, "style.css", css)
                && storage.writeFileAtomic(directory, "script.js", js);
    }

    private static boolean nodejs(@NonNull WorkspaceStorage storage, @NonNull String directory,
                                  @NonNull String name, @Nullable String technology) {
        boolean typescript = TECHNOLOGY_TYPESCRIPT.equalsIgnoreCase(
                technology == null ? "" : technology.trim());
        String slug = slug(name);
        if (typescript) {
            String packageJson = "{\n"
                    + "  \"name\": \"" + slug + "\",\n"
                    + "  \"version\": \"1.0.0\",\n"
                    + "  \"private\": true,\n"
                    + "  \"scripts\": {\n"
                    + "    \"build\": \"tsc\",\n"
                    + "    \"start\": \"node dist/index.js\"\n"
                    + "  },\n"
                    + "  \"devDependencies\": {\n"
                    + "    \"typescript\": \"^5.0.0\"\n"
                    + "  }\n"
                    + "}\n";
            String tsconfig = "{\n"
                    + "  \"compilerOptions\": {\n"
                    + "    \"target\": \"ES2020\",\n"
                    + "    \"module\": \"commonjs\",\n"
                    + "    \"outDir\": \"dist\",\n"
                    + "    \"strict\": true\n"
                    + "  },\n"
                    + "  \"include\": [\"src\"]\n"
                    + "}\n";
            String entry = "const message: string = \"Hello from " + jsEscape(name) + "\";\n"
                    + "console.log(message);\n";
            String src = storage.getOrCreateDirectory(directory, "src");
            if (src == null) {
                return false;
            }
            return storage.writeFileAtomic(directory, "package.json", packageJson)
                    && storage.writeFileAtomic(directory, "tsconfig.json", tsconfig)
                    && storage.writeFileAtomic(src, "index.ts", entry);
        }
        String packageJson = "{\n"
                + "  \"name\": \"" + slug + "\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"private\": true,\n"
                + "  \"main\": \"index.js\",\n"
                + "  \"scripts\": {\n"
                + "    \"start\": \"node index.js\"\n"
                + "  }\n"
                + "}\n";
        String entry = "console.log(\"Hello from " + jsEscape(name) + "\");\n";
        return storage.writeFileAtomic(directory, "package.json", packageJson)
                && storage.writeFileAtomic(directory, "index.js", entry);
    }

    private static boolean python(@NonNull WorkspaceStorage storage, @NonNull String directory,
                                  @NonNull String name) {
        String main = "def main():\n"
                + "    print(\"Hello from " + jsEscape(name) + "\")\n"
                + "\n"
                + "\n"
                + "if __name__ == \"__main__\":\n"
                + "    main()\n";
        return storage.writeFileAtomic(directory, "main.py", main);
    }

    /** Lowercase, ASCII-safe npm package name derived from the workspace name. */
    @NonNull
    static String slug(@NonNull String name) {
        String slug = name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        return slug.isEmpty() ? "workspace" : slug;
    }

    @NonNull
    private static String htmlEscape(@NonNull String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Message content shared by the JS/Python starters; kept free of quotes/backslashes. */
    @NonNull
    private static String jsEscape(@NonNull String value) {
        return value.replace("\\", "").replace("\"", "").replace("\n", " ");
    }
}
