package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Literal (non-regex) text search behind the editor's find/replace bar.
 *
 * <p>Deliberately free of Android types: match ordering, wrap-around navigation,
 * replacement and caret mapping are unit-tested on the JVM. Matching is plain text, so
 * regex metacharacters are searched as characters. Case-insensitive matching uses
 * {@link String#regionMatches(boolean, int, String, int, int)}, which folds per character
 * and keeps offsets aligned (lowercasing a whole document can change its length).
 */
public final class FindReplaceEngine {

    private FindReplaceEngine() {
    }

    /** A half-open [start, end) range in the searched text. */
    public static final class Match {
        private final int start;
        private final int end;

        public Match(int start, int end) {
            this.start = start;
            this.end = end;
        }

        public int getStart() {
            return start;
        }

        public int getEnd() {
            return end;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Match)) {
                return false;
            }
            Match match = (Match) other;
            return start == match.start && end == match.end;
        }

        @Override
        public int hashCode() {
            return Objects.hash(start, end);
        }

        @NonNull
        @Override
        public String toString() {
            return "Match{" + start + ".." + end + "}";
        }
    }

    /** Result of a Replace All pass: the new text, how many matches changed, and which. */
    public static final class ReplaceAllResult {
        private final String text;
        private final int count;
        private final List<Match> matches;

        private ReplaceAllResult(@NonNull String text, int count, @NonNull List<Match> matches) {
            this.text = text;
            this.count = count;
            this.matches = matches;
        }

        @NonNull
        public String getText() {
            return text;
        }

        public int getCount() {
            return count;
        }

        /** The original ranges that were replaced, left to right. */
        @NonNull
        public List<Match> getMatches() {
            return matches;
        }
    }

    /**
     * All non-overlapping occurrences of {@code query}, left to right. An empty query has
     * no matches; overlapping occurrences are not reported, which is what Replace All
     * must iterate.
     */
    @NonNull
    public static List<Match> findAll(@NonNull String text, @NonNull String query,
                                      boolean caseSensitive) {
        if (query.isEmpty() || text.isEmpty() || query.length() > text.length()) {
            return Collections.emptyList();
        }
        List<Match> matches = new ArrayList<>();
        int index = 0;
        while (index <= text.length() - query.length()) {
            if (matchesAt(text, query, index, caseSensitive)) {
                matches.add(new Match(index, index + query.length()));
                index += query.length();
            } else {
                index++;
            }
        }
        return matches;
    }

    private static boolean matchesAt(@NonNull String text, @NonNull String query, int offset,
                                     boolean caseSensitive) {
        if (caseSensitive) {
            return text.startsWith(query, offset);
        }
        return text.regionMatches(true, offset, query, 0, query.length());
    }

    /**
     * First match starting at or after {@code anchor}, wrapping to the first match when
     * none follows. Returns -1 only for an empty list.
     */
    public static int nextIndex(@NonNull List<Match> matches, int anchor) {
        if (matches.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < matches.size(); i++) {
            if (matches.get(i).getStart() >= anchor) {
                return i;
            }
        }
        return 0;
    }

    /**
     * Last match ending at or before {@code anchor}, wrapping to the last match when none
     * precedes. Returns -1 only for an empty list.
     */
    public static int previousIndex(@NonNull List<Match> matches, int anchor) {
        if (matches.isEmpty()) {
            return -1;
        }
        for (int i = matches.size() - 1; i >= 0; i--) {
            if (matches.get(i).getEnd() <= anchor) {
                return i;
            }
        }
        return matches.size() - 1;
    }

    /** Index of a match exactly equal to the selection, or -1 when the selection is not one. */
    public static int exactIndex(@NonNull List<Match> matches, int selectionStart,
                                 int selectionEnd) {
        int start = Math.min(selectionStart, selectionEnd);
        int end = Math.max(selectionStart, selectionEnd);
        for (int i = 0; i < matches.size(); i++) {
            Match match = matches.get(i);
            if (match.getStart() == start && match.getEnd() == end) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The match the bar should highlight for a caret/selection. An exact selection match
     * wins; otherwise the first match at or after the selection's end (or the caret),
     * wrapping. This never reports a match before the caret unless nothing follows it.
     */
    public static int candidateIndex(@NonNull List<Match> matches, int selectionStart,
                                     int selectionEnd) {
        if (matches.isEmpty()) {
            return -1;
        }
        int exact = exactIndex(matches, selectionStart, selectionEnd);
        if (exact >= 0) {
            return exact;
        }
        int anchor = selectionStart == selectionEnd
                ? selectionStart : Math.max(selectionStart, selectionEnd);
        return nextIndex(matches, anchor);
    }

    /**
     * Replaces every match in one pass over a snapshot of the original text. Replacement
     * text is literal: {@code $} and {@code \} are ordinary characters.
     */
    @NonNull
    public static ReplaceAllResult replaceAll(@NonNull String text, @NonNull String query,
                                              @NonNull String replacement,
                                              boolean caseSensitive) {
        List<Match> matches = findAll(text, query, caseSensitive);
        if (matches.isEmpty()) {
            return new ReplaceAllResult(text, 0, Collections.emptyList());
        }
        StringBuilder output = new StringBuilder(
                text.length() + matches.size() * replacement.length());
        int cursor = 0;
        for (Match match : matches) {
            output.append(text, cursor, match.getStart()).append(replacement);
            cursor = match.getEnd();
        }
        output.append(text, cursor, text.length());
        return new ReplaceAllResult(output.toString(), matches.size(), matches);
    }

    /**
     * Maps a caret offset from the pre-replace text to the post-replace text. Offsets
     * before a replaced range keep their relative position, offsets inside or exactly at
     * a replaced range land after its replacement, and later offsets shift by the
     * accumulated length delta.
     */
    public static int mapOffset(int offset, @NonNull List<Match> matches,
                                int replacementLength) {
        int safeOffset = Math.max(0, offset);
        int delta = 0;
        for (Match match : matches) {
            if (safeOffset < match.getStart()) {
                break;
            }
            if (safeOffset <= match.getEnd()) {
                return match.getStart() + delta + replacementLength;
            }
            delta += replacementLength - (match.getEnd() - match.getStart());
        }
        return Math.max(0, safeOffset + delta);
    }
}
