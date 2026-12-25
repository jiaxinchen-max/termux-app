package com.termux.ui.api;

import android.content.*;
import android.os.Environment;
import androidx.core.content.ContextCompat;
import com.termux.ui.components.offline.*;
import com.termux.ui.service.ComponentTaskForegroundService;
import java.io.IOException;
import java.io.File;
import com.termux.ui.platform.ExternalStorageAccess;

/** Reads a borrowed shared-storage file; private storage only holds catalog and selected payloads. */
public final class OfflineComponentBundles {
    public static final String PREPARE = "com.termux.ui.offline.PREPARE";
    public static final String INSTALL = "com.termux.ui.offline.INSTALL";
    public static final String RETRY = "com.termux.ui.offline.RETRY";
    public static final String CANCEL = "com.termux.ui.offline.CANCEL";
    public static final String CLEAR = "com.termux.ui.offline.CLEAR";
    public static final String SELECTED = "offline_selected_components";
    public static final String ID = "offline_batch_id";
    public static final String SOURCE = "offline_source_path";
    private OfflineComponentBundles() { }
    public static boolean handles(String action) {
        return PREPARE.equals(action) || INSTALL.equals(action) || RETRY.equals(action) || CANCEL.equals(action) || CLEAR.equals(action);
    }
    public static Intent intent(Context context, String action, String id) {
        return new Intent(context, ComponentTaskForegroundService.class).setAction(action).putExtra(ID, id);
    }
    public static void prepare(Context context, File file) throws IOException {
        if (!ExternalStorageAccess.hasPermission(context)) throw new IOException("offline_source_unreadable_reselect");
        File source = OfflineBundleSource.readable(Environment.getExternalStorageDirectory(), file, Long.MAX_VALUE);
        OfflineBundleStore store = new OfflineBundleStore(context.getFilesDir());
        OfflineBundleStore.Job job = OfflineBundleRunner.prepare(context);
        try { ContextCompat.startForegroundService(context, intent(context, PREPARE, job.id).putExtra(SOURCE, source.getPath())); }
        catch (RuntimeException error) {
            try { job.phase = OfflineBundleStore.Phase.FAILED; job.error = "offline_service_unavailable"; store.save(job); }
            finally { OfflineBundleRunner.release(job.id); }
            throw error;
        }
    }
    public static void clear(Context context) throws IOException { OfflineBundleRunner.clearIdle(context); }
    public static void install(Context context, String id, java.util.Collection<String> selected) {
        ContextCompat.startForegroundService(context, intent(context, INSTALL, id)
            .putStringArrayListExtra(SELECTED, new java.util.ArrayList<>(selected)));
    }
    public static void command(Context context, String action, String id) {
        if (!handles(action) || PREPARE.equals(action)) throw new IllegalArgumentException("offline_command");
        ContextCompat.startForegroundService(context, intent(context, action, id));
    }
}
