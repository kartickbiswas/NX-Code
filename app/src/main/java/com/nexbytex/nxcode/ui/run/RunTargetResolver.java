package com.nexbytex.nxcode.ui.run;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.ui.preview.PreviewAssetResolver;

import java.util.Locale;
import java.util.Map;

/**
 * Decides what Run can do from the active project type, its configuration, and the
 * active file. Pure logic with no I/O, so target selection is fully JVM-testable.
 *
 * <p>Honest by construction: only project types with a real, shipped capability
 * (website preview, single-file HTML preview) resolve to a runnable target. Node.js,
 * Python and Android resolve to explicit unsupported outcomes — no runtime or build
 * pipeline exists in the app — and blank/unknown contexts resolve to no target unless
 * the active file itself is a preview-able HTML document.
 */
public final class RunTargetResolver {

    /** Configuration key holding a website's entry file (set by project creation). */
    public static final String KEY_ENTRY = "entry";

    private RunTargetResolver() {
    }

    @NonNull
    public static RunTarget resolve(@Nullable String workspaceType,
                                    @Nullable Map<String, String> configuration,
                                    @Nullable String activeFileName) {
        if (WorkspaceRecord.TYPE_WEBSITE.equals(workspaceType)) {
            return RunTarget.runnable(RunTarget.Kind.WEBSITE,
                    configuredEntry(configuration));
        }
        if (WorkspaceRecord.TYPE_NODEJS.equals(workspaceType)) {
            return RunTarget.unrunnable(RunTarget.Kind.UNSUPPORTED_NODEJS,
                    R.string.run_unsupported_nodejs);
        }
        if (WorkspaceRecord.TYPE_PYTHON.equals(workspaceType)) {
            return RunTarget.unrunnable(RunTarget.Kind.UNSUPPORTED_PYTHON,
                    R.string.run_unsupported_python);
        }
        if (WorkspaceRecord.TYPE_ANDROID.equals(workspaceType)) {
            return RunTarget.unrunnable(RunTarget.Kind.UNSUPPORTED_ANDROID,
                    R.string.run_unsupported_android);
        }
        // Blank or unknown: a single local HTML file can be previewed in place; anything
        // else has no supported execution path.
        if (isHtmlFileName(activeFileName)) {
            return RunTarget.runnable(RunTarget.Kind.HTML_FILE, activeFileName);
        }
        return RunTarget.unrunnable(RunTarget.Kind.NO_TARGET, R.string.run_no_target);
    }

    /** The configured entry file, or null when unset/unsafe (defaults to discovery). */
    @Nullable
    static String configuredEntry(@Nullable Map<String, String> configuration) {
        if (configuration == null) {
            return null;
        }
        String entry = configuration.get(KEY_ENTRY);
        if (entry == null) {
            return null;
        }
        String trimmed = entry.trim();
        // An entry file must stay a safe workspace-relative path; anything else falls
        // back to index.html discovery rather than being honored.
        if (trimmed.isEmpty() || !PreviewAssetResolver.isSafeRelativePath(trimmed)) {
            return null;
        }
        return trimmed;
    }

    static boolean isHtmlFileName(@Nullable String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.US);
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }
}
