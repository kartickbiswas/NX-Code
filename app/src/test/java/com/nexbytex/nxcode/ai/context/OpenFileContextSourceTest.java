package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

/**
 * Open-file context: snapshot identity, stale-document rejection, honest
 * unavailability, log-safe descriptions.
 */
public class OpenFileContextSourceTest {

    @Test
    public void readsSnapshotContentWhenDocumentUnchanged() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("Main.java", "class Main {}");
        OpenFileContextSource source = new OpenFileContextSource("ws-1", document);

        ContextReadResult result = source.readContent();

        assertTrue(result.isOk());
        assertEquals("class Main {}", result.getContent());
        assertEquals(AiContextKind.EDITOR, source.getKind());
        assertEquals("editor.open-file:Main.java", source.getId());
        assertEquals("ws-1", source.getWorkspaceId());
    }

    @Test
    public void changedDocumentAfterSnapshotIsRejectedAsStale() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("Main.java", "original");
        OpenFileContextSource source = new OpenFileContextSource("ws-1", document);

        document.content = "user kept typing";

        ContextReadResult result = source.readContent();
        assertEquals(ContextReadResult.Status.CHANGED, result.getStatus());
        assertNull("stale content must not be shared", result.getContent());
        assertNull(source.getContent());
    }

    @Test
    public void missingDocumentIsUnavailable() {
        OpenFileContextSource source = new OpenFileContextSource("ws-1", null);

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
        assertEquals("Open file (none)", source.getDescription());
        assertEquals("editor.open-file", source.getId());
    }

    @Test
    public void dirtyFlagIsReflectedInDescriptionOnly() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("Notes.md", "private note text");
        document.dirty = true;
        OpenFileContextSource source = new OpenFileContextSource(null, document);

        assertTrue(source.getDescription().contains("(edited)"));
        assertFalse("description must never carry content",
                source.getDescription().contains("private note text"));
        assertNull("unscoped source reports no workspace", source.getWorkspaceId());
    }

    @Test
    public void descriptionNeverContainsContent() {
        String secret = "AWS_SECRET_PLACEHOLDER_VALUE";
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("config.java", secret);
        OpenFileContextSource source = new OpenFileContextSource("ws-1", document);

        assertFalse(source.getDescription().contains(secret));
        assertFalse(source.toString().contains(secret));
    }

    @Test
    public void emptyFileContentIsStillOkForAssemblerToJudge() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("empty.txt", "");
        OpenFileContextSource source = new OpenFileContextSource("ws-1", document);

        ContextReadResult result = source.readContent();
        assertTrue(result.isOk());
        assertEquals("", result.getContent());
    }

    // ------------------------------------------------- live (assistant) mode

    @Test
    public void liveModeSendsUnsavedBufferStateAtAssemblyTime() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("Main.java", "original");
        document.dirty = true;
        OpenFileContextSource source = new OpenFileContextSource(
                "ws-1", document, "app/src/Main.java", "Java", true);

        document.content = "edited but unsaved";

        ContextReadResult result = source.readContent();

        assertTrue(result.isOk());
        assertEquals("edited but unsaved", result.getContent());
        assertEquals("editor.open-file:app/src/Main.java", source.getId());
        assertEquals("Open file app/src/Main.java (Java) (edited)",
                source.getDescription());
    }

    @Test
    public void liveModeStillReportsUnavailableWithoutADocument() {
        OpenFileContextSource source = new OpenFileContextSource(
                "ws-1", null, null, null, true);

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
        assertEquals("Open file (none)", source.getDescription());
    }

    @Test
    public void languageAndPathLabelsAreLogSafe() {
        ContextTestFakes.FakeDocument document =
                new ContextTestFakes.FakeDocument("Main.java", "TOP_SECRET_CODE");
        OpenFileContextSource source = new OpenFileContextSource(
                "ws-1", document, "app/src/Main.java", "Java", true);

        assertEquals("Open file app/src/Main.java (Java)", source.getDescription());
        assertFalse(source.getDescription().contains("TOP_SECRET_CODE"));
        assertFalse(source.getDescription().contains(ContextTestFakes.TREE));
    }
}
