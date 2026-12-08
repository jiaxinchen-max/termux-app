package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeAutoDiagnosticsTest {
    private static final class Queue implements Executor {
        final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        public void execute(Runnable task) { tasks.add(task); }
        void run() { tasks.remove().run(); }
    }
    private static final class Fixture implements IdeAutoDiagnostics.View<Integer, String> {
        final Queue queue = new Queue();
        long now; int version, captures, calls, cancellations;
        boolean ready = true, failCapture, failTask;
        CountDownLatch started, release;
        final List<String> published = new ArrayList<>();
        final IdeAutoDiagnostics<Integer, String> engine = new IdeAutoDiagnostics<>(() -> now, this, queue);
        public Integer capture() throws Exception {
            captures++; if (failCapture) throw new IOException("missing model"); return ready ? version : null;
        }
        public IdeAutoDiagnostics.Task<String> task(Integer snapshot) {
            return new IdeAutoDiagnostics.Task<String>() {
                public String run() throws Exception {
                    calls++; if (started != null) started.countDown(); if (release != null) release.await();
                    if (failTask) throw new IOException("native failure"); return "v" + snapshot;
                }
                public void cancel() { cancellations++; }
            };
        }
        public boolean current(Integer snapshot) { return snapshot == version; }
        public void complete(Integer snapshot, String result, Exception error) { published.add(error == null ? result : error.getMessage()); }
        public void state(IdeAutoDiagnostics.State state) { }
        void enable() { engine.enabled(true); engine.paused(false); }
        void idle() { now += IdeAutoDiagnostics.IDLE_MILLIS; engine.tick(); }
    }
    @Test public void disabledAndDebouncedEditsDoNotStartAWorkerUntilIdle() {
        Fixture f = new Fixture(); f.idle(); assertEquals(0, f.captures);
        f.enable(); f.now += 1999; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
        f.version++; f.engine.changed(); f.now += 1999; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
        f.now++; f.engine.tick(); assertEquals(1, f.queue.tasks.size()); f.queue.run(); f.engine.tick();
        assertEquals(Collections.singletonList("v1"), f.published);
    }
    @Test public void unchangedDocumentPublishesOnceWithoutRepeatedCompilerLaunches() {
        Fixture f = new Fixture(); f.enable(); f.idle(); f.queue.run(); f.engine.tick();
        assertEquals(IdeAutoDiagnostics.State.READY, f.engine.state());
        for (int i = 0; i < 20; i++) f.idle();
        assertEquals(1, f.calls); assertEquals(Collections.singletonList("v0"), f.published);
    }
    @Test public void changedInputWithoutNotificationStillRejectsOldResultAndReschedules() {
        Fixture f = new Fixture(); f.enable(); f.idle(); f.queue.run(); f.version++;
        f.engine.tick(); assertTrue(f.published.isEmpty()); f.idle(); f.queue.run(); f.engine.tick();
        assertEquals(Collections.singletonList("v1"), f.published);
    }
    @Test public void cancelledSlowWorkerDrainsBeforeStartingLatestInputAndNeverPublishesOldResult() throws Exception {
        Fixture f = new Fixture(); f.started = new CountDownLatch(1); f.release = new CountDownLatch(1);
        f.enable(); f.idle(); Thread worker = new Thread(f.queue.tasks.remove()); worker.start();
        assertTrue(f.started.await(2, TimeUnit.SECONDS));
        try {
            for (int i = 0; i < 100; i++) { f.version++; f.engine.changed(); f.now += 100; f.engine.tick(); }
            assertEquals(1, f.calls); assertEquals(1, f.cancellations); assertTrue(f.queue.tasks.isEmpty());
        } finally { f.release.countDown(); worker.join(2000); }
        assertFalse(worker.isAlive()); f.idle(); assertTrue(f.published.isEmpty());
        assertEquals(1, f.queue.tasks.size()); f.queue.run(); f.engine.tick();
        assertEquals(Collections.singletonList("v100"), f.published);
    }
    @Test public void pauseDisableAndCloseCancelQueuedTasksAndPreventCallbacks() {
        Fixture f = new Fixture(); f.enable(); f.idle(); f.engine.paused(true); f.queue.run(); f.engine.tick();
        assertEquals(0, f.calls); assertTrue(f.published.isEmpty());
        f.engine.paused(false); f.idle(); f.engine.enabled(false); f.queue.run(); f.engine.tick(); assertEquals(0, f.calls);
        f.engine.enabled(true); f.idle(); f.engine.close(); f.queue.run(); f.engine.tick(); f.idle();
        assertEquals(0, f.calls); assertTrue(f.published.isEmpty()); assertEquals(3, f.cancellations);
    }
    @Test public void busyCaptureRetriesWithoutEnqueuingMultipleJobs() {
        Fixture f = new Fixture(); f.enable(); f.ready = false;
        for (int i = 0; i < 5; i++) f.idle();
        assertTrue(f.queue.tasks.isEmpty()); f.ready = true; f.engine.tick(); assertEquals(1, f.queue.tasks.size());
        f.engine.tick(); assertEquals(1, f.queue.tasks.size());
    }
    @Test public void workerFailureDoesNotRetryUntilInputChanges() {
        Fixture f = new Fixture(); f.failTask = true; f.enable(); f.idle(); f.queue.run(); f.engine.tick();
        assertEquals(IdeAutoDiagnostics.State.FAILED, f.engine.state()); assertEquals(Collections.singletonList("native failure"), f.published);
        f.idle(); f.idle(); assertTrue(f.queue.tasks.isEmpty());
        f.failTask = false; f.version++; f.engine.changed(); f.idle(); f.queue.run(); f.engine.tick();
        assertEquals(Arrays.asList("native failure", "v1"), f.published);
    }
    @Test public void captureFailureIsVisibleAndDoesNotCreateAWorker() {
        Fixture f = new Fixture(); f.failCapture = true; f.enable(); f.idle();
        assertEquals(IdeAutoDiagnostics.State.FAILED, f.engine.state()); assertEquals(Collections.singletonList("missing model"), f.published);
        f.idle(); assertEquals(1, f.captures); assertTrue(f.queue.tasks.isEmpty());
    }
    @Test public void configuredBoundariesDebounceFromTheLatestEditWithoutRepeatedWakeups() {
        for (long delay : new long[]{200, 5000}) {
            Fixture f = new Fixture(); f.engine.idleMillis(delay); f.enable();
            assertEquals(delay, f.engine.wakeupAt());
            f.now = delay - 1; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
            f.version++; f.engine.changed(); assertEquals(f.now + delay, f.engine.wakeupAt());
            f.now += delay - 1; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
            // Reapplying an unchanged setting must not restart the timer on each poll.
            f.engine.idleMillis(delay); f.now++; f.engine.tick();
            assertEquals(1, f.queue.tasks.size()); assertEquals(-1, f.engine.wakeupAt());
            f.queue.run(); f.engine.tick(); assertEquals(Collections.singletonList("v1"), f.published);
            assertEquals(-1, f.engine.wakeupAt()); f.idle(); assertTrue(f.queue.tasks.isEmpty());
        }
    }
    @Test public void configuringCompletionLeavesDiagnosticsAndSignatureAtTwoSeconds() {
        Fixture completion = new Fixture(), diagnostics = new Fixture(), signature = new Fixture();
        completion.engine.idleMillis(200);
        for (Fixture f : Arrays.asList(completion, diagnostics, signature)) f.enable();
        assertEquals(200, completion.engine.wakeupAt());
        for (Fixture f : Arrays.asList(diagnostics, signature)) {
            assertEquals(2000, f.engine.wakeupAt()); f.now = 1999; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
            f.now++; f.engine.tick(); assertEquals(1, f.queue.tasks.size());
        }
    }
    @Test public void changingDelayCancelsOldWorkAndRejectsItsResultBeforeUsingNewDeadline() {
        Fixture f = new Fixture(); f.enable(); f.idle();
        f.engine.idleMillis(200); assertEquals(1, f.cancellations);
        assertEquals(-1, f.engine.wakeupAt()); // Must drain ownership before another task.
        f.queue.run(); f.engine.tick(); assertTrue(f.published.isEmpty());
        assertEquals(f.now + 200, f.engine.wakeupAt());
        f.now += 199; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
        f.now++; f.engine.tick(); f.queue.run(); f.engine.tick();
        assertEquals(Collections.singletonList("v0"), f.published); assertEquals(1, f.calls);
    }
    @Test public void pauseDisableAndCloseRemoveDeadlinesAndPreventDelayedWork() {
        Fixture f = new Fixture(); f.engine.idleMillis(200); f.enable();
        f.engine.paused(true); assertEquals(-1, f.engine.wakeupAt());
        f.now += 500; f.engine.tick(); assertTrue(f.queue.tasks.isEmpty());
        f.engine.paused(false); assertEquals(700, f.engine.wakeupAt());
        f.engine.enabled(false); assertEquals(-1, f.engine.wakeupAt());
        f.engine.enabled(true); f.engine.close(); assertEquals(-1, f.engine.wakeupAt());
        f.idle(); assertEquals(0, f.captures);
    }
}
