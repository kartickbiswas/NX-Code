package com.nexbytex.nxcode.ui.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 * Search, wrap-around navigation, literal replacement and caret mapping for the find bar.
 * The engine has no Android dependencies, so every edge case can run on the JVM.
 */
public class FindReplaceEngineTest {

    private static List<FindReplaceEngine.Match> matches(String text, String query,
                                                         boolean caseSensitive) {
        return FindReplaceEngine.findAll(text, query, caseSensitive);
    }

    @Test
    public void findsEveryCaseSensitiveOccurrenceInOrder() {
        List<FindReplaceEngine.Match> found = matches("alpha beta alpha gamma alpha",
                "alpha", true);
        assertEquals(Arrays.asList(
                new FindReplaceEngine.Match(0, 5),
                new FindReplaceEngine.Match(11, 16),
                new FindReplaceEngine.Match(23, 28)), found);
    }

    @Test
    public void caseSensitiveSearchSkipsOtherCasing() {
        assertTrue(matches("Alpha alpha ALPHA", "alpha", true).size() == 1);
        assertEquals(new FindReplaceEngine.Match(6, 11),
                matches("Alpha alpha ALPHA", "alpha", true).get(0));
    }

    @Test
    public void caseInsensitiveSearchFindsEveryCasing() {
        List<FindReplaceEngine.Match> found = matches("Alpha alpha ALPHA", "aLpHa", false);
        assertEquals(3, found.size());
        assertEquals(new FindReplaceEngine.Match(0, 5), found.get(0));
        assertEquals(new FindReplaceEngine.Match(6, 11), found.get(1));
        assertEquals(new FindReplaceEngine.Match(12, 17), found.get(2));
    }

    @Test
    public void emptyQueryHasNoMatches() {
        assertTrue(matches("alpha", "", false).isEmpty());
        assertTrue(matches("", "alpha", false).isEmpty());
        assertTrue(matches("", "", false).isEmpty());
    }

    @Test
    public void queryLongerThanTextHasNoMatches() {
        assertTrue(matches("ab", "abc", false).isEmpty());
    }

    @Test
    public void overlappingOccurrencesAreNotReported() {
        // Replace All iterates these ranges, so they must never overlap.
        List<FindReplaceEngine.Match> found = matches("aaaa", "aa", true);
        assertEquals(Arrays.asList(
                new FindReplaceEngine.Match(0, 2),
                new FindReplaceEngine.Match(2, 4)), found);
    }

    @Test
    public void regexCharactersAreSearchedLiterally() {
        List<FindReplaceEngine.Match> found = matches("a.b axb a.b", "a.b", true);
        assertEquals(2, found.size());
        assertEquals(new FindReplaceEngine.Match(0, 3), found.get(0));
        assertEquals(new FindReplaceEngine.Match(8, 11), found.get(1));
    }

    @Test
    public void emptyReplacementDeletesMatches() {
        FindReplaceEngine.ReplaceAllResult result =
                FindReplaceEngine.replaceAll("a--b--c", "--", "", true);
        assertEquals("abc", result.getText());
        assertEquals(2, result.getCount());
    }

    @Test
    public void nextIndexMovesForwardAndWraps() {
        List<FindReplaceEngine.Match> found = matches("one two one two one", "one", true);
        assertEquals(0, FindReplaceEngine.nextIndex(found, 0));
        assertEquals(1, FindReplaceEngine.nextIndex(found, 3));   // just after the first
        assertEquals(2, FindReplaceEngine.nextIndex(found, 14));
        assertEquals(0, FindReplaceEngine.nextIndex(found, 100)); // wrap
        assertEquals(-1, FindReplaceEngine.nextIndex(
                java.util.Collections.emptyList(), 0));
    }

    @Test
    public void previousIndexMovesBackwardAndWraps() {
        List<FindReplaceEngine.Match> found = matches("one two one two one", "one", true);
        assertEquals(2, FindReplaceEngine.previousIndex(found, 100));
        assertEquals(1, FindReplaceEngine.previousIndex(found, 14)); // ends before 14
        assertEquals(1, FindReplaceEngine.previousIndex(found, 11)); // ends at 11
        assertEquals(0, FindReplaceEngine.previousIndex(found, 8));  // ends at 8
        assertEquals(2, FindReplaceEngine.previousIndex(found, 0)); // wrap
        assertEquals(-1, FindReplaceEngine.previousIndex(
                java.util.Collections.emptyList(), 0));
    }

    @Test
    public void candidatePrefersTheExactSelection() {
        List<FindReplaceEngine.Match> found = matches("one two one", "one", true);
        assertEquals(0, FindReplaceEngine.candidateIndex(found, 0, 3));
        assertEquals(0, FindReplaceEngine.candidateIndex(found, 3, 0)); // reversed selection
        assertEquals(1, FindReplaceEngine.candidateIndex(found, 4, 4));
        assertEquals(0, FindReplaceEngine.candidateIndex(found, 100, 100)); // wrap
    }

    @Test
    public void replaceAllReplacesEveryMatchAndCountsThem() {
        FindReplaceEngine.ReplaceAllResult result =
                FindReplaceEngine.replaceAll("cat dog cat cat", "cat", "puppy", true);
        assertEquals("puppy dog puppy puppy", result.getText());
        assertEquals(3, result.getCount());
        assertEquals(new FindReplaceEngine.Match(0, 3), result.getMatches().get(0));
    }

    @Test
    public void replaceAllHonoursCaseSensitivity() {
        FindReplaceEngine.ReplaceAllResult sensitive =
                FindReplaceEngine.replaceAll("Cat cat CAT", "cat", "dog", true);
        assertEquals("Cat dog CAT", sensitive.getText());
        assertEquals(1, sensitive.getCount());

        FindReplaceEngine.ReplaceAllResult insensitive =
                FindReplaceEngine.replaceAll("Cat cat CAT", "cat", "dog", false);
        assertEquals("dog dog dog", insensitive.getText());
        assertEquals(3, insensitive.getCount());
    }

    @Test
    public void replacementTextIsLiteral() {
        FindReplaceEngine.ReplaceAllResult result =
                FindReplaceEngine.replaceAll("x x", "x", "$1\\n", true);
        assertEquals("$1\\n $1\\n", result.getText());
    }

    @Test
    public void replaceAllWithoutMatchesReturnsTheOriginalText() {
        FindReplaceEngine.ReplaceAllResult result =
                FindReplaceEngine.replaceAll("abc", "z", "y", false);
        assertEquals("abc", result.getText());
        assertEquals(0, result.getCount());
        assertTrue(result.getMatches().isEmpty());
    }

    @Test
    public void mapOffsetKeepsTextBeforeTheFirstMatchStable() {
        List<FindReplaceEngine.Match> found = matches("dog cat dog", "cat", true);
        assertEquals(1, FindReplaceEngine.mapOffset(1, found, 5));
    }

    @Test
    public void mapOffsetShiftsTextAfterEarlierReplacements() {
        List<FindReplaceEngine.Match> found = matches("cat dog cat end", "cat", true);
        // Both cats grow from 3 to 5 characters, so text after them shifts by four.
        assertEquals(19, FindReplaceEngine.mapOffset(15, found, 5));
        assertEquals(16, FindReplaceEngine.mapOffset(12, found, 5));
    }

    @Test
    public void mapOffsetPutsCaretsInsideAReplacedRangeAfterIt() {
        List<FindReplaceEngine.Match> found = matches("cat dog cat", "cat", true);
        assertEquals(5, FindReplaceEngine.mapOffset(0, found, 5));
        assertEquals(5, FindReplaceEngine.mapOffset(1, found, 5));
        assertEquals(5, FindReplaceEngine.mapOffset(3, found, 5));
    }

    @Test
    public void mapOffsetHandlesShrinkingReplacements() {
        List<FindReplaceEngine.Match> found = matches("aaa---aaa", "aaa", true);
        assertEquals(0, FindReplaceEngine.mapOffset(0, found, 0));
        assertEquals(3, FindReplaceEngine.mapOffset(9, found, 0));
    }
}
