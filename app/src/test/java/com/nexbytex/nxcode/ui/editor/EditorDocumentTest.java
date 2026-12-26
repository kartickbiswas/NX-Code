package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Covers the editor's open-file model: identity in storage, content updates, and the dirty
 * flag that gates unsaved-change prompts.
 */
public class EditorDocumentTest {

    private static EditorDocument document() {
        return new EditorDocument("ws-1", "content://nx.test/root", "app.js", "const a = 1;");
    }

    @Test
    public void newDocumentIsNotDirtyAndKeepsIdentity() {
        EditorDocument document = document();
        assertEquals("ws-1", document.getWorkspaceId());
        assertEquals("content://nx.test/root", document.getParentTreeUri());
        assertEquals("app.js", document.getFileName());
        assertEquals("const a = 1;", document.getContent());
        assertFalse(document.isDirty());
    }

    @Test
    public void updatingContentMarksDirtyAndReplacesText() {
        EditorDocument document = document();
        document.updateContent("const a = 2;");
        assertEquals("const a = 2;", document.getContent());
        assertTrue(document.isDirty());
    }

    @Test
    public void markSavedClearsDirtyButKeepsContent() {
        EditorDocument document = document();
        document.updateContent("const a = 2;");
        document.markSaved();
        assertFalse(document.isDirty());
        assertEquals("const a = 2;", document.getContent());
    }

    @Test
    public void repeatedEditsStayDirtyUntilSaved() {
        EditorDocument document = document();
        document.updateContent("a");
        document.updateContent("ab");
        assertTrue(document.isDirty());
        document.markSaved();
        assertFalse(document.isDirty());
        document.updateContent("abc");
        assertTrue(document.isDirty());
    }

    @Test
    public void identicalContentDoesNotMarkDirty() {
        // Dirty is a diff against the saved baseline: recording an echo of the text
        // that is already on disk is not an edit.
        EditorDocument document = document();
        document.updateContent("const a = 1;");
        assertFalse(document.isDirty());
    }

    @Test
    public void revertingToSavedContentClearsDirtyAgain() {
        EditorDocument document = document();
        document.updateContent("const a = 2;");
        assertTrue(document.isDirty());
        document.updateContent("const a = 1;");
        assertFalse(document.isDirty());
    }

    @Test
    public void markSavedWithWrittenTextKeepsDirtyWhenEditedDuringSave() {
        EditorDocument document = document();
        document.updateContent("const a = 2;");
        document.updateContent("const a = 3;");
        // Storage confirmed only the "2" text; the "3" edit arrived mid-write.
        document.markSaved("const a = 2;");
        assertTrue(document.isDirty());
        assertEquals("const a = 3;", document.getContent());
        document.markSaved("const a = 3;");
        assertFalse(document.isDirty());
    }

    @Test
    public void identityIsIndependentAcrossDocuments() {
        EditorDocument first = document();
        EditorDocument second =
                new EditorDocument("ws-2", "content://nx.test/other", "app.js", "");
        first.updateContent("changed");
        assertFalse(second.isDirty());
        assertEquals("", second.getContent());
        assertEquals("const a = 1;", document().getContent());
    }

    @Test
    public void handlesEmptyContent() {
        EditorDocument document = new EditorDocument("ws-1", "content://nx.test/root",
                "empty.js", "");
        assertEquals("", document.getContent());
        assertFalse(document.isDirty());
        document.updateContent(""); // same text → still not dirty
        assertFalse(document.isDirty());
        document.updateContent("x");
        assertTrue(document.isDirty());
    }
}
