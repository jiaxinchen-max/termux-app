package com.termux.ui.ide;

import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** UI-thread state machine. Worker receipts never retain callbacks, editors or activities. */
public final class IdeAutoDiagnostics<S, R> implements AutoCloseable {
    public static final long IDLE_MILLIS = 2000;
    public enum State { DISABLED, PAUSED, WAITING, WORKING, READY, FAILED }
    public interface Task<R> {
        R run() throws Exception;
        void cancel();
        default void supersede() { cancel(); }
    }
    public interface View<S, R> {
        S capture() throws Exception;
        Task<R> task(S snapshot);
        boolean current(S snapshot);
        void complete(S snapshot, R result, Exception error);
        void state(State state);
    }
    private static final ThreadPoolExecutor LANE = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
        new LinkedBlockingQueue<>(), run -> { Thread thread = new Thread(run, "ide-auto-diagnostics"); thread.setDaemon(true); return thread; });
    private final Executor executor;
    private final LongSupplier clock;
    private View<S, R> view;
    private Job<S, R> job;
    private Job<S, R> stopping;
    private boolean enabled, paused = true, wanted, closed;
    private long generation, due;
    private long idleMillis = IDLE_MILLIS;
    private State state = State.DISABLED;
    private final ReadySignal ready = new ReadySignal();

    public IdeAutoDiagnostics(LongSupplier clock, View<S, R> view) { this(clock, view, LANE); }
    public IdeAutoDiagnostics(LongSupplier clock, View<S, R> view, Executor executor) {
        this.clock = clock; this.view = view; this.executor = executor;
    }
    /** The host posts to its UI scheduler; close severs the callback even for a draining job. */
    public void onReady(Runnable callback) { if (!closed) ready.set(callback); }
    private static final class ReadySignal {
        private Runnable callback;
        synchronized void set(Runnable value) { callback = value; }
        synchronized void send() { if (callback != null) callback.run(); }
        synchronized void clear() { callback = null; }
    }
    public void enabled(boolean value) {
        if (closed) return;
        if (enabled == value) {
            if (!value && job != null) job.cancel(false);
            return;
        }
        enabled = value; invalidate(value);
    }
    public void paused(boolean value) {
        if (closed || paused == value) return;
        paused = value; invalidate(!value);
    }
    /** New typing discards the receipt while allowing a reusable worker to finish warming. */
    public void supersede() {
        if (closed) return;
        enabled = false; invalidate(true);
    }
    /** Instance-specific debounce; diagnostics and signature help keep the default. */
    public void idleMillis(long value) {
        if (value <= 0) throw new IllegalArgumentException("Idle delay must be positive");
        if (closed || idleMillis == value) return;
        idleMillis = value; changed();
    }
    /** Deadline for one wakeup; busy capture/worker draining can retry on the normal poll. */
    public long wakeupAt() {
        return !closed && enabled && !paused && wanted && job == null ? due : -1;
    }
    public void changed() {
        invalidate(false);
    }
    private void invalidate(boolean superseded) {
        if (closed) return;
        generation++; wanted = enabled; due = clock.getAsLong() + idleMillis;
        if (job != null) job.cancel(superseded);
        status(!enabled ? State.DISABLED : paused ? State.PAUSED : State.WAITING);
    }
    public State state() { return state; }
    public void tick() {
        if (closed) return;
        if (job != null && job.finished) {
            Job<S, R> done = job; job = null;
            if (enabled && !paused && !done.cancelled.get() && done.generation == generation) {
                if (view.current(done.snapshot)) {
                    view.complete(done.snapshot, done.result, done.error);
                    status(done.error == null ? State.READY : State.FAILED);
                } else changed();
            }
        }
        if (job != null || !enabled || paused || !wanted || clock.getAsLong() < due) return;
        try {
            S snapshot = view.capture();
            if (snapshot == null) return; // Busy view retries on the next tick, without a queued worker.
            Job<S, R> next = new Job<>(generation, snapshot, view.task(snapshot), executor, ready);
            job = next; wanted = false; status(State.WORKING); executor.execute(next);
        } catch (Exception error) {
            job = null; wanted = false; view.complete(null, null, error); status(State.FAILED);
        }
    }
    private void status(State next) {
        if (state != next) { state = next; view.state(next); }
    }
    @Override public void close() {
        if (closed) return;
        closed = true; generation++;
        ready.clear();
        stopping = job;
        if (job != null) job.cancel(false);
        job = null; view = null;
    }
    public void awaitClosed(long deadline) throws Exception {
        Job<S, R> pending = stopping;
        while (pending != null && !pending.finished)
            TimeUnit.NANOSECONDS.sleep(Math.min(TimeUnit.MILLISECONDS.toNanos(20), IdeProjectClose.remaining(deadline)));
    }
    private static final class Job<S, R> implements Runnable {
        final long generation;
        final S snapshot;
        final Task<R> task;
        final Executor executor;
        final ReadySignal ready;
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicBoolean hardCancelled = new AtomicBoolean();
        volatile boolean finished;
        R result;
        Exception error;
        Job(long generation, S snapshot, Task<R> task, Executor executor, ReadySignal ready) {
            this.generation = generation; this.snapshot = snapshot; this.task = task; this.executor = executor;
            this.ready = ready;
        }
        void cancel(boolean superseded) {
            boolean first = cancelled.compareAndSet(false, true);
            if (!superseded && hardCancelled.compareAndSet(false, true)) task.cancel();
            else if (superseded && first) task.supersede();
            if (!first) return;
            if (executor instanceof ThreadPoolExecutor && ((ThreadPoolExecutor)executor).remove(this)) {
                finished = true; ready.send();
            }
        }
        @Override public void run() {
            try {
                if (!cancelled.get()) {
                    result = task.run();
                    if (result == null) error = new IOException("Empty automatic diagnostics response");
                }
            } catch (Exception failure) { error = failure; }
            finally { finished = true; ready.send(); }
        }
    }
}
