package com.termux.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.*;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.api.OfflineComponentBundles;
import com.termux.ui.components.*;
import com.termux.ui.components.offline.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

/** A normal settings sub-page. Disk reads and integrity work stay off the UI thread. */
public final class OfflineComponentsPage {
    public static final int PICK_BUNDLE = 8146;
    private final Activity activity;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private boolean visible, closed, reading;
    private OfflineBundleStore.Job job;
    private List<String[]> preview = Collections.emptyList();
    private String error = "", structure = "";
    private TextView progress;
    private long requiredBytes;
    public OfflineComponentsPage(Activity activity, Runnable redraw) { this.activity = activity; this.redraw = redraw; }

    public void render(SettingsMenuBuilder menu, android.widget.LinearLayout container) {
        visible = true;
        boolean active = job != null && OfflineBundleRunner.active(job.id);
        menu.action(activity.getString(R.string.offline_components_choose), activity.getString(R.string.offline_components_tooltip),
            job == null || (!active && (job.phase == OfflineBundleStore.Phase.COMPLETE || job.phase == OfflineBundleStore.Phase.CANCELLED)), view -> choose());
        progress = new TextView(activity); progress.setTextSize(14);
        progress.setTextColor(androidx.core.content.ContextCompat.getColor(activity, R.color.local_games_on_surface));
        int padding = Math.round(12 * activity.getResources().getDisplayMetrics().density);
        progress.setPadding(padding, padding, padding, padding); container.addView(progress); updateProgress();
        if (requiredBytes > 0) menu.row(activity.getString(R.string.offline_components_space),
            android.text.format.Formatter.formatFileSize(activity, requiredBytes), null);
        if (job != null) {
            if (!active && job.phase == OfflineBundleStore.Phase.READY)
                menu.action(activity.getString(R.string.offline_components_install), activity.getString(R.string.offline_components_tooltip), true,
                    view -> new FrostedDialogBuilder(activity, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                        .setTitle(R.string.offline_components_install)
                        .setMessage(R.string.offline_components_install_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.offline_components_install, (dialog, which) -> command(OfflineComponentBundles.INSTALL)).show());
            if (!active && (job.phase == OfflineBundleStore.Phase.FAILED || job.phase == OfflineBundleStore.Phase.INTERRUPTED || job.busy()))
                menu.action(activity.getString(R.string.offline_components_retry), activity.getString(R.string.offline_components_retry_tip), true,
                    view -> command(OfflineComponentBundles.RETRY));
            if (active) menu.row(activity.getString(android.R.string.cancel), null, view -> command(OfflineComponentBundles.CANCEL));
            else menu.action(activity.getString(R.string.offline_components_clear), activity.getString(R.string.offline_components_clear_tip), true,
                view -> command(OfflineComponentBundles.CLEAR));
        }
        for (String[] item : preview) menu.row(item[0], item[1], null);
        refresh();
    }

    private void choose() {
        try { activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), PICK_BUNDLE); }
        catch (RuntimeException e) { error = activity.getString(R.string.offline_components_picker_missing); updateProgress(); }
    }
    public void result(int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        io.execute(() -> {
            String failure = "";
            try { OfflineComponentBundles.prepare(activity.getApplicationContext(), data.getData()); }
            catch (Exception e) { failure = safe(e); }
            final String message = failure;
            main.post(() -> { if (!closed) { error = message; refresh(); } });
        });
    }
    private void command(String action) {
        try { OfflineComponentBundles.command(activity, action, job.id); error = ""; }
        catch (RuntimeException e) { error = activity.getString(R.string.offline_components_service_failed); }
        updateProgress(); main.postDelayed(this::refresh, 250);
    }
    public void hide() { visible = false; progress = null; main.removeCallbacks(poll); }
    public void close() { closed = true; hide(); io.shutdownNow(); main.removeCallbacksAndMessages(null); }
    private final Runnable poll = this::refresh;
    private void refresh() {
        if (!visible || closed || reading) return;
        reading = true; main.removeCallbacks(poll);
        io.execute(() -> {
            OfflineBundleStore.Job loaded = null; List<String[]> items = preview; String failure = ""; long required = requiredBytes;
            try {
                OfflineBundleStore store = new OfflineBundleStore(activity.getFilesDir()); loaded = store.latest();
                if (loaded != null && (job == null || !loaded.id.equals(job.id) || loaded.phase != job.phase)) {
                    items = new ArrayList<>(); required = 0; File manifest = new File(store.payloads(loaded.id), "bundle.json");
                    if (manifest.isFile()) {
                        if (manifest.length() > OfflineBundleManifest.MAX_BYTES) throw new IOException("offline_manifest_limit");
                        ComponentIndex index;
                        try (InputStream input = activity.getAssets().open("termux-app-packages/index-v1.json")) { index = new ComponentIndexParser().parse(input); }
                        ComponentInstallationReader reader = new ComponentInstallationReader(new ComponentStoragePaths(activity.getFilesDir()).getInstallDirectory());
                        long largest = 0; required = store.snapshot(loaded.id).length() + OfflineBundleArchive.RESERVE_BYTES;
                        for (ComponentDescriptor descriptor : OfflineBundleManifest.parse(Files.readAllBytes(manifest.toPath()), index).components) {
                            required += descriptor.getSize(); largest = Math.max(largest, Math.min(descriptor.getSize(), 256L * 1024 * 1024) * 2);
                            boolean installed = false;
                            try {
                                InstalledComponent component = reader.read(descriptor.getId()).getActive().orElse(null);
                                installed = component != null && component.getVersion() == descriptor.getVersion() && component.getSha256().equals(descriptor.getSha256());
                            } catch (IOException ignored) { }
                            StringBuilder backends = new StringBuilder();
                            for (com.termux.ui.wine.domain.GameRuntimeBackendType backend : descriptor.getRuntimeBackends()) {
                                if (backends.length() > 0) backends.append(" / ");
                                backends.append(backend == com.termux.ui.wine.domain.GameRuntimeBackendType.ROOTFS_PROOT ? "PRoot" : "GLIBC");
                            }
                            items.add(new String[]{descriptor.getDisplayName(), backends + " · " + android.text.format.Formatter.formatFileSize(activity, descriptor.getSize()) + " · " +
                                activity.getString(installed ? R.string.offline_components_available : R.string.offline_components_pending)});
                        }
                        required += largest;
                    }
                }
            } catch (Exception e) { failure = safe(e); }
            final OfflineBundleStore.Job state = loaded; final List<String[]> rows = items; final String message = failure; final long space = required;
            main.post(() -> {
                reading = false; if (closed) return;
                job = state; preview = rows; requiredBytes = space; if (!message.isEmpty()) error = message;
                String next = job == null ? "none" : job.id + job.phase + OfflineBundleRunner.active(job.id);
                boolean changed = !next.equals(structure); structure = next;
                if (visible) { if (changed) redraw.run(); else updateProgress(); main.postDelayed(poll, 1000); }
            });
        });
    }
    private void updateProgress() {
        if (progress == null) return;
        if (!error.isEmpty()) { progress.setText(error); return; }
        if (job == null) { progress.setText(R.string.offline_components_empty); return; }
        OfflineBundleStore.Phase phase = job.busy() && !OfflineBundleRunner.active(job.id) ? OfflineBundleStore.Phase.INTERRUPTED : job.phase;
        String value = activity.getString(phaseLabel(phase)) + " · " + activity.getString(R.string.offline_components_progress, job.completed, job.total);
        if (job.bytes > 0) value += "\n" + android.text.format.Formatter.formatFileSize(activity, job.bytes) +
            (job.totalBytes > 0 ? " / " + android.text.format.Formatter.formatFileSize(activity, job.totalBytes) : "");
        if (!job.component.isEmpty()) value += "\n" + job.component;
        if (!job.error.isEmpty()) value += "\n" + job.error + (job.error.startsWith("offline_tool_missing:") ? "\n" + activity.getString(R.string.offline_components_missing_tools) : "");
        progress.setText(value);
    }
    private static String safe(Exception e) {
        String value = e.getMessage(); return value != null && value.matches("offline_[a-z0-9_]+") ? value : "offline_io_error";
    }
    public static int phaseLabel(OfflineBundleStore.Phase phase) {
        switch (phase) {
            case COPYING: return R.string.offline_components_copying;
            case VERIFYING: return R.string.offline_components_verifying;
            case READY: return R.string.offline_components_ready;
            case INSTALLING: return R.string.offline_components_installing;
            case COMPLETE: return R.string.offline_components_complete;
            case FAILED: return R.string.offline_components_failed;
            case CANCELLED: return R.string.offline_components_cancelled;
            default: return R.string.offline_components_interrupted;
        }
    }
}
