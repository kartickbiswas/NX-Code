package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Undo/redo history for one editor document.
 *
 * <p>Each step stores only the changed range — the text it removed and the text it inserted —
 * plus the selection on either side of that edit. Undo replaces the inserted text with the
 * removed text at the same offset; redo does the reverse. Deltas keep the history small even
 * for large files, and the stored selections let the caret or selection jump back to where
 * the user made the change.
 *
 * <p>Continuous single-character typing and deletion coalesce into one step so Undo doesn't
 * walk back one letter at a time. A pause, a newline, a multi-character insert (paste or
 * IME commit), a replacement, or an explicit {@link #breakGroup()} boundary ends the run
 * and starts a new step. This class is pure Java: the surface applies the returned steps
 * to its live Editable, which is what keeps selection, spans and syntax highlighting on
 * the normal edit path.
 */
public final class EditHistory {

    /** Edits closer than this merge into the same typing run. */
    static final long COALESCE_WINDOW_MS = 1000L;

    /** Oldest steps are dropped past this depth; a step is a whole typing run, not a key. */
    static final int MAX_STEPS = 200;

    /** One reversible change: replace {@link #removed} with {@link #inserted} at {@link #start}. */
    public static final class Entry {
        private final int start;
        private final String removed;
        private final String inserted;
        private final int selectionBeforeStart;
        private final int selectionBeforeEnd;
        private final int selectionAfterStart;
        private final int selectionAfterEnd;
        private final boolean mergeable;
        private final long timestampMillis;

        private Entry(int start, @NonNull String removed, @NonNull String inserted,
                      int selectionBeforeStart, int selectionBeforeEnd,
                      int selectionAfterStart, int selectionAfterEnd,
                      boolean mergeable, long timestampMillis) {
            this.start = start;
            this.removed = removed;
            this.inserted = inserted;
            this.selectionBeforeStart = selectionBeforeStart;
            this.selectionBeforeEnd = selectionBeforeEnd;
            this.selectionAfterStart = selectionAfterStart;
            this.selectionAfterEnd = selectionAfterEnd;
            this.mergeable = mergeable;
            this.timestampMillis = timestampMillis;
        }

        /** Offset in the pre-edit text where this step begins. */
        public int getStart() {
            return start;
        }

        /** Text this step removed; what Undo must put back. */
        @NonNull
        public String getRemoved() {
            return removed;
        }

        /** Text this step inserted; what Redo must put back. */
        @NonNull
        public String getInserted() {
            return inserted;
        }

        /** Selection to restore when the edit is undone. */
        public int getSelectionBeforeStart() {
            return selectionBeforeStart;
        }

        public int getSelectionBeforeEnd() {
            return selectionBeforeEnd;
        }

        /** Selection to restore when the edit is redone. */
        public int getSelectionAfterStart() {
            return selectionAfterStart;
        }

        public int getSelectionAfterEnd() {
            return selectionAfterEnd;
        }
    }

    /** Steps oldest-first; everything before {@link #cursor} is applied to the document. */
    private final List<Entry> entries = new ArrayList<>();
    private int cursor;

    /**
     * Records one edit made to the live buffer. {@code selectionBefore} is the selection the
     * edit started from and {@code selectionAfter} the one it left behind, both in the
     * document's own offsets. A no-op (nothing removed and nothing inserted, or identical
     * replacement text) is ignored.
     */
    public void record(int start, @NonNull String removed, @NonNull String inserted,
                       int selectionBeforeStart, int selectionBeforeEnd,
                       int selectionAfterStart, int selectionAfterEnd,
                       long timestampMillis) {
        if (start < 0 || (removed.isEmpty() && inserted.isEmpty())
                || removed.equals(inserted)) {
            return;
        }
        int[] before = normalize(selectionBeforeStart, selectionBeforeEnd);
        int[] after = normalize(selectionAfterStart, selectionAfterEnd);
        long timestamp = Math.max(0L, timestampMillis);

        boolean droppedRedo = cursor < entries.size();
        if (droppedRedo) {
            // A fresh edit after Undo invalidates everything that was redoable.
            entries.subList(cursor, entries.size()).clear();
        }

        boolean mergeable = isMergeable(removed, inserted);
        if (!droppedRedo && mergeable && !entries.isEmpty()) {
            Entry merged = mergeLast(entries.get(entries.size() - 1), start, removed,
                    inserted, after, timestamp);
            if (merged != null) {
                entries.set(entries.size() - 1, merged);
                cursor = entries.size();
                return;
            }
        }

        entries.add(new Entry(start, removed, inserted,
                before[0], before[1], after[0], after[1], mergeable, timestamp));
        if (entries.size() > MAX_STEPS) {
            entries.remove(0);
        }
        cursor = entries.size();
    }

    public boolean canUndo() {
        return cursor > 0;
    }

    public boolean canRedo() {
        return cursor < entries.size();
    }

    /**
     * Moves one step back and returns it, or null at the oldest step. The caller applies
     * {@code removed} over {@code inserted} and restores the entry's before-selection.
     */
    @Nullable
    public Entry undo() {
        if (cursor <= 0) {
            return null;
        }
        cursor--;
        return entries.get(cursor);
    }

    /**
     * Moves one step forward and returns it, or null when nothing was undone. The caller
     * applies {@code inserted} over {@code removed} and restores the after-selection.
     */
    @Nullable
    public Entry redo() {
        if (cursor >= entries.size()) {
            return null;
        }
        Entry entry = entries.get(cursor);
        cursor++;
        return entry;
    }

    /**
     * Ends the current typing run without adding a step, so the next single-character edit
     * starts a fresh undo group. Called on document switches and other boundaries.
     */
    public void breakGroup() {
        if (cursor <= 0 || cursor > entries.size()) {
            return;
        }
        int index = cursor - 1;
        Entry last = entries.get(index);
        if (!last.mergeable) {
            return;
        }
        entries.set(index, new Entry(last.start, last.removed, last.inserted,
                last.selectionBeforeStart, last.selectionBeforeEnd,
                last.selectionAfterStart, last.selectionAfterEnd, false,
                last.timestampMillis));
    }

    /**
     * Rewrites the selection stored on the most recent applied step. Find &amp; Replace
     * records its edit through the normal text watcher and only then moves the caret past
     * the inserted text, so Redo needs this correction to restore the real post-edit caret.
     * No-op when nothing has been applied.
     */
    public void updateLastAfterSelection(int selectionStart, int selectionEnd) {
        if (cursor <= 0) {
            return;
        }
        Entry last = entries.get(cursor - 1);
        int[] selection = normalize(selectionStart, selectionEnd);
        entries.set(cursor - 1, new Entry(last.start, last.removed, last.inserted,
                last.selectionBeforeStart, last.selectionBeforeEnd,
                selection[0], selection[1], last.mergeable, last.timestampMillis));
    }

    /** Drops every step in both directions. */
    public void clear() {
        entries.clear();
        cursor = 0;
    }

    /**
     * Only a lone character without a line break can extend a run. Newlines split steps so
     * Enter is undoable on its own, and multi-character inserts stay single paste steps.
     */
    private static boolean isMergeable(@NonNull String removed, @NonNull String inserted) {
        if (!removed.isEmpty() && !inserted.isEmpty()) {
            return false;
        }
        String text = removed.isEmpty() ? inserted : removed;
        return text.length() == 1 && text.indexOf('\n') < 0 && text.indexOf('\r') < 0;
    }

    @Nullable
    private static Entry mergeLast(@NonNull Entry last, int start, @NonNull String removed,
                                   @NonNull String inserted, int[] after, long timestamp) {
        if (!last.mergeable || timestamp < last.timestampMillis
                || timestamp - last.timestampMillis > COALESCE_WINDOW_MS) {
            return null;
        }

        boolean lastInsert = last.removed.isEmpty() && !last.inserted.isEmpty();
        boolean newInsert = removed.isEmpty() && !inserted.isEmpty();
        if (lastInsert && newInsert && start == last.start + last.inserted.length()) {
            return new Entry(last.start, "", last.inserted + inserted,
                    last.selectionBeforeStart, last.selectionBeforeEnd,
                    after[0], after[1], true, timestamp);
        }

        boolean lastDelete = last.inserted.isEmpty() && !last.removed.isEmpty();
        boolean newDelete = inserted.isEmpty() && !removed.isEmpty();
        if (lastDelete && newDelete) {
            if (start + removed.length() == last.start) {
                // Backspace: each deletion sits immediately before the previous run.
                return new Entry(start, removed + last.removed, "",
                        last.selectionBeforeStart, last.selectionBeforeEnd,
                        after[0], after[1], true, timestamp);
            }
            if (start == last.start) {
                // Forward delete: each deletion removes the character now at the same offset.
                return new Entry(last.start, last.removed + removed, "",
                        last.selectionBeforeStart, last.selectionBeforeEnd,
                        after[0], after[1], true, timestamp);
            }
        }
        return null;
    }

    private static int[] normalize(int selectionStart, int selectionEnd) {
        int start = Math.max(0, Math.min(selectionStart, selectionEnd));
        int end = Math.max(0, Math.max(selectionStart, selectionEnd));
        return new int[]{start, end};
    }
}
