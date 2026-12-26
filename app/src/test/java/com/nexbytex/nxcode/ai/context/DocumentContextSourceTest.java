package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiContextKind;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

/** Snapshot behavior, log safety and dedupe for picked documents. */
public class DocumentContextSourceTest {

    private static final String URI = "content://picked/notes";

    @Test
    public void snapshotBecomesIncludedContextEvenInAWorkspaceScopedAssembly() {
        DocumentContextSource source = document(URI, "notes.md", "# Title\nbody text");

        assertEquals(AiContextKind.DOCUMENT, source.getKind());
        assertNull("picked documents are not workspace-bound", source.getWorkspaceId());
        assertEquals(ContextReadResult.Status.OK, source.readContent().getStatus());
        assertEquals("# Title\nbody text", source.readContent().getContent());

        AssembledAiContext assembled = new AiContextAssembler().assemble(
                Collections.singletonList(source), "ws-1", null);

        assertEquals(1, assembled.getSegments().size());
        ContextSegment segment = assembled.getSegments().get(0);
        assertEquals(ContextOutcome.INCLUDED, segment.getOutcome());
        assertTrue(segment.getContent().contains("body text"));
        assertTrue(segment.getDescription().contains("notes.md"));
    }

    @Test
    public void descriptionAndIdsCarryNoUriOrContent() {
        DocumentContextSource source = document(URI, "notes.md", "# Title\nbody text");

        assertFalse(source.getId().contains("content://"));
        assertFalse(source.getDescription().contains("content://"));
        assertFalse(source.getDescription().contains("body text"));
        assertFalse(source.toString().contains("body text"));
        assertFalse(source.toString().contains("content://"));
        assertTrue(source.getDescription().contains("text/markdown"));
        assertTrue(source.getDescription().contains("1.2 KB"));
    }

    @Test
    public void sameUriReplacesAndDifferentUriWithSameNameStays() {
        DocumentContextSource first = document(URI, "notes.md", "one");
        DocumentContextSource sameUri = document(URI, "notes.md", "two");
        DocumentContextSource otherUri =
                document("content://picked/other-notes", "notes.md", "three");

        List<AiContextAttachment> attachments = Collections.emptyList();
        attachments = AiContextAttachments.add(attachments,
                attachment(first));
        assertEquals(1, attachments.size());

        List<AiContextAttachment> replaced = AiContextAttachments.add(attachments,
                attachment(sameUri));
        assertEquals("re-picking the same document must not stack chips",
                1, replaced.size());
        assertEquals("two", replaced.get(0).getSource().readContent().getContent());

        List<AiContextAttachment> distinct = AiContextAttachments.add(replaced,
                attachment(otherUri));
        assertEquals("different documents with the same name stay separate",
                2, distinct.size());
    }

    private static AiContextAttachment attachment(DocumentContextSource source) {
        return new AiContextAttachment(
                AiContextAttachment.Kind.DOCUMENT, source.getDescription(), source);
    }

    private static DocumentContextSource document(String uri, String name, String text) {
        return new DocumentContextSource(uri, name, "text/markdown, 1.2 KB", text);
    }
}
