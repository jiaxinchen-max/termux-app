package com.termux.ui.diagnostics;

import android.app.Application;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import java.io.*;
import java.util.concurrent.*;

/** Application-context worker survives rotation during document copying, never retains an Activity. */
public final class DiagnosticExportModel extends AndroidViewModel {
    public enum Phase { IDLE, PREPARING, READY, CHOOSING, SAVING, DONE, FAILED }
    public final MutableLiveData<Phase> phase = new MutableLiveData<>(Phase.IDLE);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "DiagnosticExport"));
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private Future<?> work;
    private volatile int generation;
    private String snapshot;
    private boolean partial;
    private String failure = "";

    public DiagnosticExportModel(@NonNull Application app) { super(app); }
    public boolean busy() { Phase value = phase.getValue(); return value != Phase.IDLE && value != Phase.DONE && value != Phase.FAILED; }
    public boolean partial() { return partial; }
    public String failure() { return failure; }

    public void prepare() {
        if (busy()) return;
        clearSnapshot(); partial = false; failure = "";
        int ticket = ++generation;
        phase.setValue(Phase.PREPARING);
        work = worker.submit(() -> {
            try {
                DiagnosticLog.event(getApplication().getFilesDir(), "settings", "export-diagnostics", "", "preparing", "", null);
                DiagnosticBundle.Result result = DiagnosticBundle.forApp(getApplication()).create();
                main.post(() -> {
                    if (ticket != generation) { result.file.delete(); return; }
                    snapshot = result.file.getName(); partial = result.partial; phase.setValue(Phase.READY);
                });
            } catch (Exception error) { main.post(() -> { if (ticket == generation) fail(error); }); }
        });
    }
    public void choosing() { if (phase.getValue() == Phase.READY) phase.setValue(Phase.CHOOSING); }
    public void save(Uri destination) {
        if (phase.getValue() != Phase.CHOOSING) return;
        if (destination == null || !"content".equals(destination.getScheme())) { fail(new IOException("diagnostic_destination_invalid")); return; }
        String selected = snapshot; int ticket = generation;
        phase.setValue(Phase.SAVING);
        work = worker.submit(() -> {
            Exception failure = null;
            try {
                File source = DiagnosticBundle.snapshot(getApplication().getCacheDir(), selected);
                try (InputStream input = new FileInputStream(source);
                     OutputStream output = getApplication().getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new IOException("diagnostic_destination_unavailable");
                    byte[] buffer = new byte[16384]; long bytes = 0; int n;
                    while ((n = input.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        bytes += n;
                        if (bytes > DiagnosticBundle.BYTE_LIMIT + 1024 * 1024) throw new IOException("diagnostic_snapshot_oversized");
                        output.write(buffer, 0, n);
                    }
                }
            } catch (Exception error) { failure = error; }
            finally { remove(selected); }
            Exception result = failure;
            main.post(() -> {
                if (ticket != generation) return;
                snapshot = null;
                if (result == null) phase.setValue(Phase.DONE); else fail(result);
            });
        });
    }
    public void fail(Exception error) {
        failure = DiagnosticLog.clean(error.toString()); clearSnapshot(); phase.setValue(Phase.FAILED);
    }
    public void acknowledge() { if (!busy()) phase.setValue(Phase.IDLE); }
    public void cancel() {
        if (phase.getValue() == Phase.SAVING) return;
        generation++; if (work != null) work.cancel(true);
        clearSnapshot(); phase.setValue(Phase.IDLE);
    }
    public void detach() { if (phase.getValue() == Phase.PREPARING) cancel(); }
    public void store(Bundle out) {
        if (phase.getValue() == Phase.CHOOSING || phase.getValue() == Phase.READY) {
            out.putString("diagnostics.snapshot", snapshot); out.putBoolean("diagnostics.partial", partial);
        }
    }
    public void restore(Bundle saved) {
        if (saved == null || busy()) return;
        String name = saved.getString("diagnostics.snapshot");
        if (name == null) return;
        try {
            DiagnosticBundle.snapshot(getApplication().getCacheDir(), name);
            snapshot = name; partial = saved.getBoolean("diagnostics.partial"); phase.setValue(Phase.CHOOSING);
        } catch (IOException error) { fail(error); }
    }
    private void clearSnapshot() { remove(snapshot); snapshot = null; }
    private void remove(String name) {
        if (name == null) return;
        try { DiagnosticBundle.snapshot(getApplication().getCacheDir(), name).delete(); } catch (IOException ignored) { }
    }
    @Override protected void onCleared() {
        // A submitted document copy can finish using only the application context.
        if (phase.getValue() != Phase.SAVING) cancel();
        worker.shutdown();
    }
}
