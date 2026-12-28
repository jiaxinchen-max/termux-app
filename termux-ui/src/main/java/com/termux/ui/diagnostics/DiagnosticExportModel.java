package com.termux.ui.diagnostics;

import android.app.Application;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import java.io.*;
import java.util.concurrent.*;

/** Choose a destination first; an application-only worker then collects, copies and cleans up. */
public final class DiagnosticExportModel extends AndroidViewModel {
    public enum Phase { IDLE, PICKER_REQUIRED, CHOOSING, PREPARING, SAVING, DONE, FAILED }
    public final MutableLiveData<Phase> phase = new MutableLiveData<>(Phase.IDLE);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "DiagnosticExport"));
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean partial;
    private String failure = "";

    public DiagnosticExportModel(@NonNull Application app) { super(app); }
    public boolean busy() { Phase value = phase.getValue(); return value != Phase.IDLE && value != Phase.DONE && value != Phase.FAILED; }
    public boolean blocksInteraction() { Phase value = phase.getValue(); return value == Phase.PREPARING || value == Phase.SAVING; }
    public boolean partial() { return partial; }
    public String failure() { return failure; }

    public void request() {
        if (busy()) return;
        partial = false;
        failure = "";
        phase.setValue(Phase.PICKER_REQUIRED);
    }
    public void choosing() { if (phase.getValue() == Phase.PICKER_REQUIRED) phase.setValue(Phase.CHOOSING); }

    public void save(Uri destination) {
        if (phase.getValue() != Phase.CHOOSING) return;
        if (destination == null || !"content".equals(destination.getScheme())) { fail(new IOException("diagnostic_destination_invalid")); return; }
        phase.setValue(Phase.PREPARING);
        // Capture the selected level once so changing another window cannot mix thresholds.
        DiagnosticLevel level = DiagnosticLevel.load(getApplication());
        worker.submit(() -> {
            File snapshot = null;
            Exception failure = null;
            boolean incomplete = false;
            try {
                DiagnosticLog.event(getApplication().getFilesDir(), "settings", "export-diagnostics", "", "preparing", "level=" + level.name(), null);
                DiagnosticBundle.Result result = DiagnosticBundle.forApp(getApplication(), level).create();
                snapshot = result.file;
                incomplete = result.partial;
                main.post(() -> phase.setValue(Phase.SAVING));
                try (InputStream input = new FileInputStream(snapshot);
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
            finally { if (snapshot != null) snapshot.delete(); }
            Exception result = failure;
            boolean wasPartial = incomplete;
            main.post(() -> {
                partial = wasPartial;
                if (result == null) phase.setValue(Phase.DONE); else fail(result);
            });
        });
    }
    public void fail(Exception error) {
        failure = DiagnosticLog.clean(error.toString()); phase.setValue(Phase.FAILED);
    }
    public void acknowledge() { if (!busy()) phase.setValue(Phase.IDLE); }
    public void cancel() {
        // Once collection starts the operation is non-cancellable, including during recreation.
        if (!blocksInteraction()) phase.setValue(Phase.IDLE);
    }
    public void store(Bundle out) {
        out.putBoolean("diagnostics.choosing", phase.getValue() == Phase.CHOOSING);
    }
    public void restore(Bundle saved) {
        if (saved != null && !busy() && saved.getBoolean("diagnostics.choosing", false)) phase.setValue(Phase.CHOOSING);
    }
    @Override protected void onCleared() {
        // Finish any active copy with Application context, including its finally cleanup.
        worker.shutdown();
    }
}
