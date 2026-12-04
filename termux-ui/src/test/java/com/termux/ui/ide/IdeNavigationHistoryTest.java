package com.termux.ui.ide;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeNavigationHistoryTest {
    private IdeNavigationHistory.Location at(String path, int cursor, int scroll) {
        return new IdeNavigationHistory.Location(path, cursor, scroll);
    }
    @Test public void backAndForwardRestoreSameFileAndCrossFilePositionsIncludingScroll() {
        IdeNavigationHistory h = new IdeNavigationHistory();
        IdeNavigationHistory.Location a = at("A.java", 10, 120), b = at("A.java", 80, 400), c = at("B.java", 30, 240);
        h.recordJump(a, b); h.recordJump(b, c);
        assertSame(b, h.peekBack()); assertTrue(h.commitBack(b, c));
        assertSame(a, h.peekBack()); assertSame(c, h.peekForward());
        assertTrue(h.commitBack(a, b)); assertEquals(120, a.scroll);
        assertTrue(h.commitForward(b, a)); assertTrue(h.commitForward(c, b));
        assertNull(h.peekForward()); assertSame(b, h.peekBack());
    }
    @Test public void newSymbolJumpAfterBackDiscardsForwardBranchWithoutDuplicatingCurrentPosition() {
        IdeNavigationHistory h = new IdeNavigationHistory();
        IdeNavigationHistory.Location a = at("A.java", 10, 0), b = at("B.java", 20, 0), c = at("C.java", 30, 0);
        h.recordJump(a, b); h.commitBack(a, b);
        h.recordJump(a, at("A.java", 10, 100));
        assertSame(b, h.peekForward()); // Merely revealing the same cursor is not a jump.
        h.recordJump(a, c); assertNull(h.peekForward()); assertSame(a, h.peekBack());
        h.recordJump(a, c); h.commitBack(a, c); assertNull(h.peekBack());
    }
    @Test public void staleAsynchronousOpenCannotConsumeAChangedHistoryStack() {
        IdeNavigationHistory h = new IdeNavigationHistory();
        IdeNavigationHistory.Location a = at("A.java", 1, 0), b = at("B.java", 2, 0), c = at("C.java", 3, 0);
        h.recordJump(a, b); IdeNavigationHistory.Location pending = h.peekBack();
        h.recordJump(b, c);
        assertFalse(h.commitBack(pending, c)); assertSame(b, h.peekBack()); assertNull(h.peekForward());
        assertTrue(h.commitBack(b, c)); assertSame(pending, h.peekBack());
    }
    @Test public void historyIsBoundedAndClearedWhenLeavingTheProject() {
        IdeNavigationHistory h = new IdeNavigationHistory();
        for (int i = 0; i < 100; i++) h.recordJump(at("A.java", i, i * 10), at("A.java", i + 1, 0));
        int count = 0;
        while (h.peekBack() != null) { h.commitBack(h.peekBack(), at("B.java", count++, 0)); }
        assertEquals(IdeNavigationHistory.LIMIT, count);
        h.clear(); assertNull(h.peekBack()); assertNull(h.peekForward());
    }
}
