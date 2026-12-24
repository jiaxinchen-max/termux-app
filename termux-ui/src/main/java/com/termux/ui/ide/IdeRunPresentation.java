package com.termux.ui.ide;

import java.util.Properties;
import java.util.function.Predicate;

/** Consumes a run's presentation only after the current foreground workspace accepts it. */
public final class IdeRunPresentation {
    public enum Destination { PROGRAM, FAILURE, TARGETS }
    private final String project, request;
    private String job;
    private boolean consumed;
    public IdeRunPresentation(String project, String request, String job, boolean consumed) {
        this.project = project; this.request = request; this.job = job; this.consumed = consumed;
    }
    public void abandon() { consumed = true; }
    public boolean consumed() { return consumed; }
    public String job() { return job; }
    public void observe(Properties state, boolean windowReady, Predicate<Destination> present) {
        if (consumed || !project.equals(state.getProperty("project")) || !request.equals(state.getProperty("linuxRequest"))
                || !"linux".equals(state.getProperty("operation")) || state.getProperty("id") == null) return;
        String action = state.getProperty("linuxAction");
        if (!"run".equals(action) && !"debug".equals(action)) return;
        if (job == null) job = state.getProperty("id");
        if (!job.equals(state.getProperty("id"))) return;
        boolean started = windowReady || "true".equals(state.getProperty("linuxProgramStarted"));
        Destination target = started ? Destination.PROGRAM : "needs-target".equals(state.getProperty("state"))
            ? Destination.TARGETS : !IdeJobStore.active(state) ? Destination.FAILURE : null;
        if (target != null && present.test(target)) consumed = true;
    }
}
