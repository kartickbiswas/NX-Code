package com.nexbytex.nxcode.ui.run;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Run target selection by project type and active file. Only website preview and a
 * single local HTML file may resolve to a runnable target; Node.js, Python and Android
 * must resolve to explicit unsupported outcomes with their honest messages.
 */
public class RunTargetResolverTest {

    @Test
    public void websiteRunsRegardlessOfActiveFileType() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_WEBSITE, Collections.emptyMap(), "style.css");

        assertEquals(RunTarget.Kind.WEBSITE, target.getKind());
        assertTrue(target.isRunnable());
        assertEquals(0, target.getMessageRes());
        assertNull(target.getEntryPath());
    }

    @Test
    public void websiteUsesSafeConfiguredEntry() {
        Map<String, String> config = new HashMap<>();
        config.put(RunTargetResolver.KEY_ENTRY, "site/main.html");

        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_WEBSITE, config, "index.html");

        assertTrue(target.isRunnable());
        assertEquals("site/main.html", target.getEntryPath());
    }

    @Test
    public void websiteIgnoresUnsafeConfiguredEntry() {
        Map<String, String> config = new HashMap<>();
        config.put(RunTargetResolver.KEY_ENTRY, "../outside.html");

        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_WEBSITE, config, "index.html");

        assertTrue(target.isRunnable());
        // Falls back to index.html discovery rather than honoring a traversal path.
        assertNull(target.getEntryPath());
    }

    @Test
    public void websiteIgnoresBlankConfiguredEntry() {
        Map<String, String> config = new HashMap<>();
        config.put(RunTargetResolver.KEY_ENTRY, "   ");

        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_WEBSITE, config, "index.html");

        assertTrue(target.isRunnable());
        assertNull(target.getEntryPath());
    }

    @Test
    public void nodeJsProjectIsExplicitlyUnsupported() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_NODEJS, Collections.emptyMap(), "index.js");

        assertEquals(RunTarget.Kind.UNSUPPORTED_NODEJS, target.getKind());
        assertFalse(target.isRunnable());
        assertEquals(R.string.run_unsupported_nodejs, target.getMessageRes());
        assertNull(target.getEntryPath());
    }

    @Test
    public void pythonProjectIsExplicitlyUnsupported() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_PYTHON, Collections.emptyMap(), "main.py");

        assertEquals(RunTarget.Kind.UNSUPPORTED_PYTHON, target.getKind());
        assertFalse(target.isRunnable());
        assertEquals(R.string.run_unsupported_python, target.getMessageRes());
    }

    @Test
    public void androidProjectIsExplicitlyUnsupported() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_ANDROID, Collections.emptyMap(), "MainActivity.java");

        assertEquals(RunTarget.Kind.UNSUPPORTED_ANDROID, target.getKind());
        assertFalse(target.isRunnable());
        assertEquals(R.string.run_unsupported_android, target.getMessageRes());
    }

    @Test
    public void blankWorkspaceWithHtmlFilePreviewable() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_BLANK, Collections.emptyMap(), "page.html");

        assertEquals(RunTarget.Kind.HTML_FILE, target.getKind());
        assertTrue(target.isRunnable());
        assertEquals(0, target.getMessageRes());
        assertEquals("page.html", target.getEntryPath());
    }

    @Test
    public void blankWorkspaceWithNonHtmlFileHasNoTarget() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_BLANK, Collections.emptyMap(), "notes.txt");

        assertEquals(RunTarget.Kind.NO_TARGET, target.getKind());
        assertFalse(target.isRunnable());
        assertEquals(R.string.run_no_target, target.getMessageRes());
    }

    @Test
    public void blankWorkspaceWithNoOpenFileHasNoTarget() {
        RunTarget target = RunTargetResolver.resolve(
                WorkspaceRecord.TYPE_BLANK, Collections.emptyMap(), null);

        assertEquals(RunTarget.Kind.NO_TARGET, target.getKind());
        assertFalse(target.isRunnable());
    }

    @Test
    public void unknownTypeWithHtmlFileStillPreviewable() {
        // Records created before type detection existed arrive with a null type.
        RunTarget target = RunTargetResolver.resolve(null, null, "site.htm");

        assertEquals(RunTarget.Kind.HTML_FILE, target.getKind());
        assertTrue(target.isRunnable());
        assertEquals("site.htm", target.getEntryPath());
    }

    @Test
    public void unknownTypeWithNonHtmlFileHasNoTarget() {
        RunTarget target = RunTargetResolver.resolve(null, null, "app.js");

        assertEquals(RunTarget.Kind.NO_TARGET, target.getKind());
        assertFalse(target.isRunnable());
        assertEquals(R.string.run_no_target, target.getMessageRes());
    }

    @Test
    public void htmlDetectionIsCaseInsensitive() {
        assertTrue(RunTargetResolver.isHtmlFileName("PAGE.HTML"));
        assertTrue(RunTargetResolver.isHtmlFileName("Page.HtM"));
        assertFalse(RunTargetResolver.isHtmlFileName("html"));
        assertFalse(RunTargetResolver.isHtmlFileName("page.html.txt"));
        assertFalse(RunTargetResolver.isHtmlFileName(null));
    }
}
