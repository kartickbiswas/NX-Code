package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pending-attachment list semantics: stable order, replace-in-place dedupe,
 * individual removal, and content-free summary strings.
 */
public class AiContextAttachmentsTest {

    private static AiContextAttachment attachment(String id, String label,
                                                  AiContextAttachment.Kind kind) {
        return new AiContextAttachment(kind, label,
                new ContextTestFakes.CountingSource(id, ContextReadResult.ok("body")));
    }

    @Test
    public void addAppendsInSelectionOrder() {
        List<AiContextAttachment> list = Collections.emptyList();
        list = AiContextAttachments.add(list,
                attachment("a", "A.java", AiContextAttachment.Kind.OPEN_FILE));
        list = AiContextAttachments.add(list,
                attachment("b", "B.java", AiContextAttachment.Kind.SELECTION));

        assertEquals(2, list.size());
        assertEquals("a", list.get(0).getId());
        assertEquals("b", list.get(1).getId());
    }

    @Test
    public void duplicateIdReplacesInPlaceWithoutStacking() {
        List<AiContextAttachment> list = Collections.emptyList();
        list = AiContextAttachments.add(list,
                attachment("file:Main.java", "old label",
                        AiContextAttachment.Kind.OPEN_FILE));
        list = AiContextAttachments.add(list,
                attachment("file:Other.java", "Other.java",
                        AiContextAttachment.Kind.PROJECT_FILES));
        list = AiContextAttachments.add(list,
                attachment("file:Main.java", "refreshed label",
                        AiContextAttachment.Kind.OPEN_FILE));

        assertEquals(2, list.size());
        assertEquals("refreshed label", list.get(0).getLabel());
        assertEquals("file:Other.java", list.get(1).getId());
    }

    @Test
    public void removeDropsOnlyTheRequestedItem() {
        List<AiContextAttachment> list = new ArrayList<>();
        list.add(attachment("a", "A", AiContextAttachment.Kind.OPEN_FILE));
        list.add(attachment("b", "B", AiContextAttachment.Kind.TERMINAL));

        List<AiContextAttachment> remaining =
                AiContextAttachments.remove(list, "a");

        assertEquals(1, remaining.size());
        assertEquals("b", remaining.get(0).getId());
        assertFalse(AiContextAttachments.contains(remaining, "a"));
        assertTrue(AiContextAttachments.contains(remaining, "b"));
    }

    @Test
    public void removingAnUnknownIdIsANoOp() {
        List<AiContextAttachment> list = Collections.singletonList(
                attachment("a", "A", AiContextAttachment.Kind.OPEN_FILE));

        List<AiContextAttachment> remaining =
                AiContextAttachments.remove(list, "missing");

        assertEquals(1, remaining.size());
        assertEquals("a", remaining.get(0).getId());
    }

    @Test
    public void sourcesPreserveAttachmentOrderAndIdentity() {
        AiContextAttachment first =
                attachment("a", "A", AiContextAttachment.Kind.OPEN_FILE);
        AiContextAttachment second =
                attachment("b", "B", AiContextAttachment.Kind.SELECTION);
        List<AiContextAttachment> list = new ArrayList<>();
        list.add(first);
        list.add(second);

        List<AssemblableContextSource> sources = AiContextAttachments.sourcesOf(list);

        assertEquals(2, sources.size());
        assertSame(first.getSource(), sources.get(0));
        assertSame(second.getSource(), sources.get(1));
    }

    @Test
    public void findReturnsNullWhenAbsent() {
        List<AiContextAttachment> list = Collections.singletonList(
                attachment("a", "A", AiContextAttachment.Kind.OPEN_FILE));

        assertSame(list.get(0), AiContextAttachments.find(list, "a"));
        assertNull(AiContextAttachments.find(list, "b"));
    }

    @Test
    public void listsAreUnmodifiableSnapshots() {
        List<AiContextAttachment> added = AiContextAttachments.add(
                Collections.emptyList(),
                attachment("a", "A", AiContextAttachment.Kind.OPEN_FILE));
        try {
            added.clear();
            throw new AssertionError("add must return an unmodifiable list");
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
    }

    @Test
    public void toStringCarriesIdentityAndLabelButNeverContent() {
        AiContextAttachment attachment = new AiContextAttachment(
                AiContextAttachment.Kind.SELECTION, "app/src/Main.java",
                new ContextTestFakes.CountingSource("editor.selection:Main.java",
                        ContextReadResult.ok("TOP_SECRET_SELECTED_CODE")));

        String summary = attachment.toString();

        assertTrue(summary.contains("app/src/Main.java"));
        assertFalse("attachment logs must never carry code",
                summary.contains("TOP_SECRET_SELECTED_CODE"));
    }
}
