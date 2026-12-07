package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeProjectCloseTest {
    private void finish(IdeProjectClose close) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (close.state == IdeProjectClose.State.CLOSING && System.nanoTime() < until) Thread.sleep(5);
        assertNotEquals(IdeProjectClose.State.CLOSING, close.state);
    }
    @Test public void duplicateStartsKeepOneOwnerAndCompletionCanBeConsumedOnce() throws Exception {
        IdeProjectClose close = new IdeProjectClose(new File("a"), new File("b"), 0);
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        close.start(deadline -> { calls.incrementAndGet(); started.countDown(); release.await(2, TimeUnit.SECONDS); });
        assertTrue(started.await(1, TimeUnit.SECONDS));
        close.start(deadline -> fail("second owner")); assertFalse(close.consume());
        release.countDown(); finish(close);
        assertEquals(1, calls.get()); assertTrue(close.consume()); assertFalse(close.consume());
    }
    @Test public void failurePreservesTargetAndRetriesTheOwnedCleanup() throws Exception {
        IdeProjectClose close = new IdeProjectClose(new File("a"), new File("b"), 123);
        AtomicInteger attempts = new AtomicInteger();
        close.start(deadline -> { if (attempts.incrementAndGet() == 1) throw new IOException("pending"); });
        finish(close); assertEquals(IdeProjectClose.State.FAILED, close.state);
        assertEquals("pending", close.failure.getMessage()); assertFalse(close.consume());
        close.retry(); finish(close);
        assertEquals(IdeProjectClose.State.COMPLETE, close.state); assertEquals(new File("b"), close.directory);
        assertEquals(123, close.destination); assertEquals(2, attempts.get());
    }
    @Test public void failedResourceDoesNotSkipOtherOwnersAndDeadlinesFailExplicitly() throws Exception {
        AtomicInteger completed = new AtomicInteger();
        try {
            IdeProjectClose.awaitAll(Arrays.asList(deadline -> { throw new IOException("first"); },
                deadline -> completed.incrementAndGet()), System.nanoTime() + TimeUnit.SECONDS.toNanos(1));
            fail();
        } catch (IOException expected) { assertEquals("first", expected.getMessage()); }
        assertEquals(1, completed.get());
        try { IdeProjectClose.remaining(System.nanoTime() - 1); fail(); }
        catch (TimeoutException expected) { assertTrue(expected.getMessage().contains("Retry")); }
    }
}
