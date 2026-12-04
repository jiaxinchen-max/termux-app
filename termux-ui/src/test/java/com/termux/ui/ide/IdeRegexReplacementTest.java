package com.termux.ui.ide;

import io.github.rosemoe.sora.util.IntPair;
import java.util.*;
import java.util.regex.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeRegexReplacementTest {
    private static long[] matches(String text, String query) {
        Matcher matcher = Pattern.compile(query, Pattern.MULTILINE).matcher(text);
        List<Long> ranges = new ArrayList<>(); int offset = 0;
        while (offset < text.length() && matcher.find(offset)) {
            int start = matcher.start(), end = matcher.end(); offset = start == end ? end + 1 : end;
            if (start != end) ranges.add(IntPair.pack(start, end));
        }
        long[] result = new long[ranges.size()]; for (int i = 0; i < result.length; i++) result[i] = ranges.get(i);
        return result;
    }
    private static IdeRegexReplacement run(String text, String query, String template, int selected) {
        IdeRegexReplacement operation = new IdeRegexReplacement(text, matches(text, query), query, true, template, selected, 0, 0);
        operation.run(); assertTrue(operation.done); return operation;
    }
    @Test public void groupsOptionalCapturesEscapesAndEmojiMatchPlatformReplacementSemantics() {
        String text = "😀foo12 bar3 foo", query = "(?<word>foo|bar)(?<number>[0-9]+)?";
        String template = "${number}:$1:$0:\\$1:\\\\";
        IdeRegexReplacement operation = run(text, query, template, -1);
        assertNull(operation.failure);
        assertEquals(Pattern.compile(query).matcher(text).replaceAll(template), operation.result.text);
    }
    @Test public void selectedMatchUsesFullLookaroundContextAndPlacesCursorAfterExpandedText() {
        IdeRegexReplacement selected = run("foo12 foo3", "foo([0-9]+)", "[$1]", 1);
        assertNull(selected.failure); assertEquals("foo12 [3]", selected.result.text); assertEquals(9, selected.result.cursor);
        IdeRegexReplacement around = run("prefoopost", "(?<=(pre))foo(?=(post))", "$1$2", 0);
        assertNull(around.failure); assertEquals("preprepostpost", around.result.text); assertEquals(10, around.result.cursor);
    }
    @Test public void numericReferencesUseLongestExistingGroupIncludingGroupZero() {
        IdeRegexReplacement fallback = run("abc", "(abc)", "$12-$0-\\$1", -1);
        assertNull(fallback.failure); assertEquals("abc2-abc-$1", fallback.result.text);
        IdeRegexReplacement twelve = run("abcdefghijkl", "(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)(k)(l)", "$12-$01-$0", -1);
        assertNull(twelve.failure); assertEquals("l-a-abcdefghijkl", twelve.result.text);
    }
    @Test public void invalidReferencesAndEscapingNeverPublishPartialOutput() {
        for (String template : new String[] {"$", "\\", "$x", "$9", "${unknown}", "${}", "${word", "${under_score}"}) {
            IdeRegexReplacement operation = run("a a", "(?<word>a)", template, -1);
            assertTrue(template, operation.failure instanceof IllegalArgumentException); assertNull(operation.result);
        }
    }
    @Test public void outputLimitIsCheckedDuringExpansionBeforeAllocatingAnOversizedResult() {
        int half = IdeEditorBuffer.MAX_LENGTH / 2;
        IdeRegexReplacement exact = run("a".repeat(half), "(a+)", "$1$1", -1);
        assertNull(exact.failure); assertEquals(IdeEditorBuffer.MAX_LENGTH, exact.result.text.length());
        IdeRegexReplacement overflow = run("a".repeat(half + 1), "(a+)", "$1$1", -1);
        assertTrue(overflow.failure instanceof IdeRegexReplacement.SizeLimitException); assertNull(overflow.result);
    }
    @Test public void mismatchedPublishedRangesAndCancelledRequestsNeverPublishAnEdit() {
        IdeRegexReplacement stale = new IdeRegexReplacement("ab", new long[] {IntPair.pack(0, 2)}, "(a)", true, "$1", -1, 0, 0);
        stale.run(); assertTrue(stale.failure instanceof IdeRegexReplacement.MatchChangedException); assertNull(stale.result);
        IdeRegexReplacement cancelled = new IdeRegexReplacement("a", new long[] {IntPair.pack(0, 1)}, "(a)", true, "$1", -1, 0, 0);
        cancelled.cancel(); cancelled.run(); assertTrue(cancelled.done); assertTrue(cancelled.cancelled);
        assertTrue(cancelled.failure instanceof java.io.InterruptedIOException); assertNull(cancelled.result);
        assertFalse(Thread.currentThread().isInterrupted());
    }
    @Test public void emptyReplacementAndSkippedZeroLengthAlternativesKeepSoraMatchSemantics() {
        IdeRegexReplacement empty = run("foo foo", "(foo)", "", -1);
        assertNull(empty.failure); assertEquals(" ", empty.result.text);
        IdeRegexReplacement skipped = run("foo foo", "^|foo", "[$0]", -1);
        assertNull(skipped.failure); assertEquals("foo [foo]", skipped.result.text);
    }
}
