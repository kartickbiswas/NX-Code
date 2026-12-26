package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

/**
 * Selected-code context: capture-at-construction semantics and honest
 * reporting when the editor exposes no selection (today's production state).
 */
public class SelectedCodeContextSourceTest {

    @Test
    public void capturesSelectionAtConstructionTime() {
        ContextTestFakes.FakeSelection selection =
                new ContextTestFakes.FakeSelection("int sum = a + b;");
        SelectedCodeContextSource source =
                new SelectedCodeContextSource("ws-1", selection, "Math.java");

        // The user changes the selection after choosing to share it.
        selection.selection = "something else entirely";

        ContextReadResult result = source.readContent();
        assertTrue(result.isOk());
        assertEquals("int sum = a + b;", result.getContent());
        assertEquals(AiContextKind.EDITOR, source.getKind());
        assertEquals("editor.selection:Math.java", source.getId());
        assertEquals("ws-1", source.getWorkspaceId());
    }

    @Test
    public void emptySelectionIsUnavailable() {
        SelectedCodeContextSource source = new SelectedCodeContextSource(
                "ws-1", new ContextTestFakes.FakeSelection(""), "Math.java");

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
        assertNull(source.getContent());
    }

    @Test
    public void missingSelectionViewIsUnavailable() {
        SelectedCodeContextSource source =
                new SelectedCodeContextSource("ws-1", null, "Math.java");

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
    }

    @Test
    public void descriptionIsLogSafe() {
        String secretSelection = "apiToken = \"ghp_secretsecretsecretsecretsecret12\"";
        SelectedCodeContextSource source = new SelectedCodeContextSource(
                "ws-1", new ContextTestFakes.FakeSelection(secretSelection), "Net.java");

        assertEquals("Selection in Net.java", source.getDescription());
        assertFalse(source.getDescription().contains(secretSelection));
        assertFalse(source.getId().contains(secretSelection));
    }

    @Test
    public void unscopedSelectionReportsNullWorkspace() {
        SelectedCodeContextSource source = new SelectedCodeContextSource(
                null, new ContextTestFakes.FakeSelection("x = 1;"), "Scratch.java");

        assertNull(source.getWorkspaceId());
        assertTrue(source.readContent().isOk());
    }

    @Test
    public void relativePathAndLanguageAppearInTheLabel() {
        SelectedCodeContextSource source = new SelectedCodeContextSource(
                "ws-1", new ContextTestFakes.FakeSelection("void run() {}"),
                "Main.java", "app/src/Main.java", "Java");

        assertEquals("Selection in app/src/Main.java (Java)", source.getDescription());
        assertEquals("editor.selection:app/src/Main.java", source.getId());
        assertEquals("void run() {}", source.getContent());
    }

    @Test
    public void whitespaceOnlySelectionIsUnavailableNotEmpty() {
        SelectedCodeContextSource source = new SelectedCodeContextSource(
                "ws-1", new ContextTestFakes.FakeSelection("   "), "Main.java");

        assertEquals(ContextReadResult.Status.UNAVAILABLE,
                source.readContent().getStatus());
        assertNull(source.getContent());
    }
}
