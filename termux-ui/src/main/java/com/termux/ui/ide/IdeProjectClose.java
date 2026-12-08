package com.termux.ui.ide;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Retained close receipt. It never owns an Activity, dialog or navigation callback. */
public final class IdeProjectClose {
    public static final long TIMEOUT_MS = 45000;
    public enum Purpose { NAVIGATE, DELETE_PROJECT, EXIT_APP }
    public enum State { CONFIRM, SAVING, CLOSING, FAILED, COMPLETE }
    public interface Cleanup { void run(long deadlineNanos) throws Exception; }
    public final File project, directory;
    public final int destination;
    public final boolean deleteProject;
    public final Purpose purpose;
    public volatile State state = State.CONFIRM;
    public volatile Exception failure;
    private boolean consumed;
    private Cleanup cleanup;

    public IdeProjectClose(File project, File directory, int destination) {
        this(project, directory, destination, false);
    }
    public IdeProjectClose(File project, File directory, int destination, boolean deleteProject) {
        this(project, directory, destination, deleteProject ? Purpose.DELETE_PROJECT : Purpose.NAVIGATE);
    }
    public IdeProjectClose(File project, File directory, int destination, Purpose purpose) {
        this.project = project; this.directory = directory; this.destination = destination;
        this.purpose = purpose;
        this.deleteProject = purpose == Purpose.DELETE_PROJECT;
    }
    public synchronized void start(Cleanup cleanup) {
        if (state == State.CLOSING || state == State.COMPLETE) return;
        this.cleanup = cleanup;
        failure = null; state = State.CLOSING;
        new Thread(() -> {
            try {
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
                cleanup.run(deadline);
                remaining(deadline);
                state = State.COMPLETE;
            } catch (Exception error) { failure = error; state = State.FAILED; }
        }, "ide-project-close").start();
    }
    public void retry() { start(cleanup); }
    public synchronized boolean hasCleanup() { return cleanup != null; }
    public synchronized Cleanup cleanup() { return cleanup; }
    public static void awaitAll(List<Cleanup> waits, long deadline) throws Exception {
        Exception failure = null;
        for (Cleanup wait : waits) try { wait.run(deadline); }
        catch (Exception error) { if (failure == null) failure = error; else failure.addSuppressed(error); }
        if (failure != null) throw failure;
    }
    public synchronized boolean consume() {
        if (state != State.COMPLETE || consumed) return false;
        consumed = true; return true;
    }
    public static long remaining(long deadlineNanos) throws TimeoutException {
        long left = deadlineNanos - System.nanoTime();
        if (left <= 0) throw new TimeoutException("Project cleanup timed out. Retry before switching projects.");
        return left;
    }
}
