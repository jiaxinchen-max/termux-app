package com.termux.ui.ide;

import java.io.InterruptedIOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeLanguageRequestSlotTest {
    @Test public void cancelledWaitingClientDoesNotLaunchOrReleaseAnotherRequestsSlot() throws Exception {
        java.lang.reflect.Field field = IdeNativeLanguageClient.class.getDeclaredField("REQUESTS"); field.setAccessible(true);
        Semaphore slot = (Semaphore)field.get(null); slot.acquire();
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(); AtomicReference<Exception> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try { client.request(null, null, null, "", 0, 0, null, "diagnostics"); }
            catch (Exception error) { failure.set(error); }
        });
        try {
            worker.start(); client.cancel(); worker.join(2000);
            assertFalse(worker.isAlive()); assertTrue(String.valueOf(failure.get()), failure.get() instanceof InterruptedIOException);
            assertEquals(0, slot.availablePermits());
        } finally { client.cancel(); slot.release(); worker.join(2000); }
        assertEquals(1, slot.availablePermits());
    }
    @Test public void supersededQueuedClientLeavesWithoutWaitingForTheOccupiedSlot() throws Exception {
        java.lang.reflect.Field field = IdeNativeLanguageClient.class.getDeclaredField("REQUESTS"); field.setAccessible(true);
        Semaphore slot = (Semaphore) field.get(null); slot.acquire();
        IdeNativeLanguageClient client = new IdeNativeLanguageClient();
        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread pending = new Thread(() -> {
            try { client.request(null, null, null, "", 0, 0, null, "complete"); }
            catch (Exception error) { failure.set(error); }
        });
        try {
            pending.start();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (pending.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < until) Thread.yield();
            client.supersede(); pending.join(2000);
            assertFalse("Discarded work must not occupy the scheduler until another request finishes", pending.isAlive());
            assertTrue(String.valueOf(failure.get()), failure.get() instanceof InterruptedIOException);
            assertFalse("Superseding a receipt must not hard-cancel a healthy process", client.isCancelled());
            assertEquals(0, slot.availablePermits());
        } finally { client.cancel(); slot.release(); pending.join(2000); }
        assertEquals(1, slot.availablePermits());
    }

}
