package com.termux.x11.input;

import java.util.ArrayDeque;

/** Serializes recognized taps without blocking the UI or collapsing button states. */
public final class MouseClickScheduler {
    static final long MIN_PRESS_MS = 60;
    static final long RELEASE_GAP_MS = 40;

    public interface Scheduler {
        void postDelayed(Runnable task, long delayMs);
        void removeCallbacks(Runnable task);
    }

    public interface Sink {
        void send(float x, float y, int button, boolean down, boolean relative);
    }

    private static final class Click {
        final float x, y;
        final int button;
        final boolean relative;
        final long durationMs;

        Click(float x, float y, int button, boolean relative, long durationMs) {
            this.x = x; this.y = y; this.button = button; this.relative = relative;
            this.durationMs = Math.max(MIN_PRESS_MS, durationMs);
        }
    }

    private final Scheduler scheduler;
    private final Sink sink;
    private final ArrayDeque<Click> queue = new ArrayDeque<>();
    private Click active;
    private ScheduledTask pending;

    public MouseClickScheduler(Scheduler scheduler, Sink sink) {
        this.scheduler = scheduler;
        this.sink = sink;
    }

    public void click(float x, float y, int button, boolean relative, long durationMs) {
        queue.addLast(new Click(x, y, button, relative, durationMs));
        if (active == null && pending == null) startNext();
    }

    private void startNext() {
        active = queue.pollFirst();
        if (active == null) return;
        Click started = active;
        // Publish each pending transition before invoking the sink: native input may
        // synchronously change focus and cancel this sequence from inside the callback.
        schedule(() -> {
            Click finished = active;
            active = null;
            // Also retain the gap when the next tap arrives just after this release.
            schedule(this::startNext, RELEASE_GAP_MS);
            sink.send(finished.x, finished.y, finished.button, false, finished.relative);
        }, active.durationMs);
        sink.send(started.x, started.y, started.button, true, started.relative);
    }

    public void cancel() {
        if (pending != null) {
            scheduler.removeCallbacks(pending);
            pending = null;
        }
        queue.clear();
        Click interrupted = active;
        active = null;
        if (interrupted != null)
            sink.send(interrupted.x, interrupted.y, interrupted.button, false, interrupted.relative);
    }

    private void schedule(Runnable action, long delayMs) {
        pending = new ScheduledTask(action);
        scheduler.postDelayed(pending, delayMs);
    }

    private final class ScheduledTask implements Runnable {
        private final Runnable action;

        ScheduledTask(Runnable action) { this.action = action; }

        @Override public void run() {
            // Removal alone is insufficient if a callback was already taken from the queue.
            if (pending != this) return;
            pending = null;
            action.run();
        }
    }
}
