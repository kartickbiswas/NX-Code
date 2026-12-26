package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Covers the undo/redo model: delta application, typing-run coalescing, grouping
 * boundaries, selection snapshots and the bounded history. The buffer harness mirrors
 * what the editor surface does with each returned step.
 */
public class EditHistoryTest {

    /** Applies recorded edits to a plain string the same way the surface applies them. */
    private static final class Buffer {
        final EditHistory history = new EditHistory();
        String text;

        Buffer(String initial) {
            text = initial;
        }

        void insert(int at, String inserted, int selectionBefore, int selectionAfter,
                    long timestamp) {
            history.record(at, "", inserted, selectionBefore, selectionBefore,
                    selectionAfter, selectionAfter, timestamp);
            text = text.substring(0, at) + inserted + text.substring(at);
        }

        void delete(int at, String removed, int selectionBefore, int selectionAfter,
                    long timestamp) {
            history.record(at, removed, "", selectionBefore, selectionBefore,
                    selectionAfter, selectionAfter, timestamp);
            text = text.substring(0, at) + text.substring(at + removed.length());
        }

        void replace(int at, String removed, String inserted,
                     int beforeStart, int beforeEnd, int afterStart, int afterEnd,
                     long timestamp) {
            history.record(at, removed, inserted, beforeStart, beforeEnd,
                    afterStart, afterEnd, timestamp);
            text = text.substring(0, at) + inserted + text.substring(at + removed.length());
        }

        EditHistory.Entry undoEntry() {
            EditHistory.Entry entry = history.undo();
            if (entry == null) {
                return null;
            }
            text = text.substring(0, entry.getStart()) + entry.getRemoved()
                    + text.substring(entry.getStart() + entry.getInserted().length());
            return entry;
        }

        EditHistory.Entry redoEntry() {
            EditHistory.Entry entry = history.redo();
            if (entry == null) {
                return null;
            }
            text = text.substring(0, entry.getStart()) + entry.getInserted()
                    + text.substring(entry.getStart() + entry.getRemoved().length());
            return entry;
        }

        boolean undo() {
            return undoEntry() != null;
        }

        boolean redo() {
            return redoEntry() != null;
        }
    }

    @Test
    public void newHistoryCannotUndoOrRedo() {
        EditHistory history = new EditHistory();
        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
        assertNull(history.undo());
        assertNull(history.redo());
    }

    @Test
    public void continuousTypingCoalescesIntoOneUndoStep() {
        Buffer buffer = new Buffer("");
        buffer.insert(0, "a", 0, 1, 1_000L);
        buffer.insert(1, "b", 1, 2, 1_100L);
        buffer.insert(2, "c", 2, 3, 1_200L);

        assertTrue(buffer.history.canUndo());
        assertFalse(buffer.history.canRedo());

        EditHistory.Entry entry = buffer.undoEntry();
        assertNotNull(entry);
        assertEquals(0, entry.getStart());
        assertEquals("abc", entry.getInserted());
        assertEquals("", entry.getRemoved());
        assertEquals("", buffer.text);
        assertFalse(buffer.history.canUndo());

        assertTrue(buffer.redo());
        assertEquals("abc", buffer.text);
        assertFalse(buffer.history.canRedo());
    }

    @Test
    public void typingAfterAPauseStartsANewStep() {
        Buffer buffer = new Buffer("");
        buffer.insert(0, "a", 0, 1, 1_000L);
        buffer.insert(1, "b", 1, 2, 2_500L);

        assertTrue(buffer.undo());
        assertEquals("a", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("", buffer.text);
        assertFalse(buffer.history.canUndo());
    }

    @Test
    public void newlineEndsTheTypingRun() {
        Buffer buffer = new Buffer("");
        buffer.insert(0, "a", 0, 1, 1_000L);
        buffer.insert(1, "\n", 1, 2, 1_050L);
        buffer.insert(2, "b", 2, 3, 1_100L);

        assertTrue(buffer.undo());
        assertEquals("a\n", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("a", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("", buffer.text);
    }

    @Test
    public void backspacesGroupAndUndoRestoresTheFullRun() {
        Buffer buffer = new Buffer("abcd");
        buffer.delete(3, "d", 4, 3, 1_000L);
        buffer.delete(2, "c", 3, 2, 1_100L);
        assertEquals("ab", buffer.text);

        EditHistory.Entry entry = buffer.undoEntry();
        assertNotNull(entry);
        assertEquals(2, entry.getStart());
        assertEquals("cd", entry.getRemoved());
        assertEquals("", entry.getInserted());
        assertEquals(4, entry.getSelectionBeforeStart());
        assertEquals(4, entry.getSelectionBeforeEnd());
        assertEquals(2, entry.getSelectionAfterStart());
        assertEquals(2, entry.getSelectionAfterEnd());
        assertEquals("abcd", buffer.text);
    }

    @Test
    public void forwardDeletesGroupAtTheSameOffset() {
        Buffer buffer = new Buffer("abcd");
        buffer.delete(0, "a", 0, 0, 1_000L);
        buffer.delete(0, "b", 0, 0, 1_100L);
        assertEquals("cd", buffer.text);

        EditHistory.Entry entry = buffer.undoEntry();
        assertNotNull(entry);
        assertEquals(0, entry.getStart());
        assertEquals("ab", entry.getRemoved());
        assertEquals("abcd", buffer.text);
    }

    @Test
    public void deletingThenTypingAtTheSameSpotAreSeparateSteps() {
        Buffer buffer = new Buffer("x");
        buffer.delete(0, "x", 1, 0, 1_000L);
        buffer.insert(0, "y", 0, 1, 1_050L);

        assertEquals("y", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("x", buffer.text);
    }

    @Test
    public void pasteIsOneStepAndDoesNotJoinTyping() {
        Buffer buffer = new Buffer("");
        buffer.insert(0, "hello", 0, 5, 1_000L);
        buffer.insert(5, "!", 5, 6, 1_050L);

        assertTrue(buffer.undo());
        assertEquals("hello", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("", buffer.text);
    }

    @Test
    public void replacementIsOneUndoableStep() {
        Buffer buffer = new Buffer("one two");
        buffer.replace(0, "one", "1", 0, 3, 1, 1, 1_000L);
        assertEquals("1 two", buffer.text);

        assertTrue(buffer.undo());
        assertEquals("one two", buffer.text);
        assertTrue(buffer.redo());
        assertEquals("1 two", buffer.text);
    }

    @Test
    public void sequentialFindReplacementsStaySeparateSteps() {
        Buffer buffer = new Buffer("cat cat");
        buffer.replace(0, "cat", "dog", 0, 3, 3, 3, 1_000L);
        buffer.replace(4, "cat", "dog", 4, 7, 7, 7, 1_010L);
        assertEquals("dog dog", buffer.text);

        assertTrue(buffer.undo());
        assertEquals("dog cat", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("cat cat", buffer.text);
    }

    @Test
    public void undoThenTypingDiscardsRedo() {
        Buffer buffer = new Buffer("");
        buffer.insert(0, "a", 0, 1, 1_000L);
        buffer.insert(1, "b", 1, 2, 2_500L);
        assertTrue(buffer.undo());
        assertEquals("a", buffer.text);
        assertTrue(buffer.history.canRedo());

        buffer.insert(1, "c", 1, 2, 2_600L);

        assertEquals("ac", buffer.text);
        assertFalse("a new edit clears the redo branch", buffer.history.canRedo());
        assertTrue(buffer.undo());
        assertEquals("a", buffer.text);
        assertTrue(buffer.undo());
        assertEquals("", buffer.text);
    }

    @Test
    public void selectionSnapshotsSurviveMerging() {
        EditHistory history = new EditHistory();
        history.record(0, "", "a", 0, 0, 1, 1, 1_000L);
        history.record(1, "", "b", 1, 1, 2, 2, 1_100L);

        EditHistory.Entry entry = history.undo();
        assertNotNull(entry);
        assertEquals(0, entry.getSelectionBeforeStart());
        assertEquals(0, entry.getSelectionBeforeEnd());
        assertEquals(2, entry.getSelectionAfterStart());
        assertEquals(2, entry.getSelectionAfterEnd());
    }

    @Test
    public void breakGroupStartsANewTypingRun() {
        EditHistory history = new EditHistory();
        history.record(0, "", "a", 0, 0, 1, 1, 1_000L);
        history.breakGroup();
        history.record(1, "", "b", 1, 1, 2, 2, 1_100L);

        EditHistory.Entry last = history.undo();
        assertNotNull(last);
        assertEquals("b", last.getInserted());
        EditHistory.Entry first = history.undo();
        assertNotNull(first);
        assertEquals("a", first.getInserted());
    }

    @Test
    public void updatedAfterSelectionIsWhatRedoRestores() {
        EditHistory history = new EditHistory();
        history.record(0, "cat", "fox", 0, 3, 3, 3, 1_000L);

        // Find & Replace sets its final caret after the watcher recorded the step.
        history.updateLastAfterSelection(4, 4);

        EditHistory.Entry undone = history.undo();
        assertNotNull(undone);
        assertEquals("undo still restores the selection the edit started from",
                0, undone.getSelectionBeforeStart());
        assertEquals(3, undone.getSelectionBeforeEnd());

        EditHistory.Entry redone = history.redo();
        assertNotNull(redone);
        assertEquals(4, redone.getSelectionAfterStart());
        assertEquals(4, redone.getSelectionAfterEnd());
    }

    @Test
    public void updatingAfterSelectionWithoutAStepIsSafe() {
        EditHistory history = new EditHistory();
        history.updateLastAfterSelection(5, 5);
        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    public void historyDropsOldestStepsBeyondTheCap() {
        EditHistory history = new EditHistory();
        for (int i = 0; i < EditHistory.MAX_STEPS + 5; i++) {
            history.record(i, "", "xx", i, i, i + 2, i + 2, 1_000L + i);
        }

        int undone = 0;
        while (history.undo() != null) {
            undone++;
        }
        assertEquals(EditHistory.MAX_STEPS, undone);
        assertFalse(history.canUndo());
        assertTrue(history.canRedo());
    }

    @Test
    public void noOpEditsAreNotRecorded() {
        EditHistory history = new EditHistory();
        history.record(0, "", "", 0, 0, 0, 0, 1_000L);
        history.record(0, "a", "a", 0, 1, 1, 1, 1_050L);
        history.record(-1, "", "x", 0, 0, 1, 1, 1_100L);

        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    public void clearDropsUndoAndRedo() {
        EditHistory history = new EditHistory();
        history.record(0, "", "a", 0, 0, 1, 1, 1_000L);
        history.undo();
        assertTrue(history.canRedo());

        history.clear();

        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }
}
