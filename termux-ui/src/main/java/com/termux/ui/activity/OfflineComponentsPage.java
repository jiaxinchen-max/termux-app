package com.termux.ui.activity;

import android.app.Activity;
import android.os.*;
import android.view.View;
import android.widget.*;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.termux.ui.R;
import com.termux.ui.api.OfflineComponentBundles;
import com.termux.ui.platform.ExternalStorageAccess;
import com.termux.ui.components.*;
import com.termux.ui.components.offline.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

/** Settings navigation and selection; archive IO belongs to the worker/service. */
public final class OfflineComponentsPage {
    private final Activity activity;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ComponentMenuCatalog menuCatalog = ComponentMenuCatalog.get();
    private boolean visible, closed, reading, operating, retained, recovered;
    private OfflineBundleStore.Job job;
    private OfflineBundleManifest manifest;
    private final Set<String> selected = new LinkedHashSet<>();
    private String route = "", error = "", structure = "";
    private TextView progress;
    private LinearLayout itemContainer;
    private final Map<String, LinearLayout> itemRows = new LinkedHashMap<>();
    private final Map<String, TextView> itemLabels = new LinkedHashMap<>();
    private final Map<String, ProgressBar> itemBars = new LinkedHashMap<>();
    private long revision;
    private long nextRecovery;
    private SharedStorageChooserDialog chooser;
    private Map<String, Boolean> installed = Collections.emptyMap();
    public OfflineComponentsPage(Activity activity, Runnable redraw) { this.activity = activity; this.redraw = redraw; }

    public void render(SettingsMenuBuilder menu, LinearLayout container) {
        visible = true;
        clearItemViews();
        boolean active = operating || job != null && OfflineBundleRunner.active(job.id);
        boolean editable = job != null && !active && !job.frozen && job.phase == OfflineBundleStore.Phase.READY;
        menu.action(activity.getString(R.string.offline_components_choose), null,
            !active, v -> choose());
        progress = new TextView(activity); progress.setTextSize(14);
        progress.setTextColor(androidx.core.content.ContextCompat.getColor(activity, R.color.local_games_on_surface));
        int padding = Math.round(12 * activity.getResources().getDisplayMetrics().density);
        progress.setTag("offline-progress-summary");
        progress.setPadding(padding, padding, padding, padding); container.addView(progress); updateProgress();
        Set<String> effective = Collections.emptySet(); String selectionError = "";
        if (job != null && !job.items.isEmpty()) renderItems(container);
        if (manifest != null && (job == null || !job.frozen)) {
            try { if (!selected.isEmpty()) effective = manifest.select(selected).ids(); }
            catch (IOException e) { selectionError = e.getMessage(); }
            long bytes = 0, headroom = 0;
            for (ComponentDescriptor d : manifest.components) if (effective.contains(d.getId())) {
                bytes += d.getSize(); headroom = Math.max(headroom, Math.min(d.getSize(), 256L * 1024 * 1024) * 2);
            }
            menu.row(activity.getString(R.string.offline_components_selected, effective.size()),
                android.text.format.Formatter.formatFileSize(activity, bytes), null);
            menu.row(activity.getString(R.string.offline_components_space), android.text.format.Formatter.formatFileSize(activity,
                bytes + headroom + OfflineBundleArchive.RESERVE_BYTES), null);
            if (!selectionError.isEmpty()) menu.row(selectionError, null, null);
            if (editable) {
                menu.action(activity.getString(R.string.offline_components_select_all), null, true,
                    v -> { selected.clear(); selected.addAll(manifest.ids()); changed(); });
                menu.action(activity.getString(R.string.offline_components_select_none), null, true,
                    v -> { selected.clear(); changed(); });
                final Set<String> confirmed = new LinkedHashSet<>(selected);
                menu.action(activity.getString(R.string.offline_components_install_selected), null,
                    !effective.isEmpty() && selectionError.isEmpty(), v -> confirm(confirmed));
            }
            if (!route.isEmpty()) menu.row(activity.getString(R.string.offline_components_up), breadcrumb(), v -> back());
            for (ComponentMenuCatalog.Group group : menuCatalog.children(route, manifest.components)) {
                List<ComponentDescriptor> children = new ArrayList<>();
                for (ComponentDescriptor d : manifest.components) if (menuCatalog.within(d.getId(), group.id)) children.add(d);
                int count = 0;
                for (ComponentDescriptor d : children) if (effective.contains(d.getId())) count++;
                LinearLayout row = FrostedMenuRow.add(activity, container, group.title(locale()), count + " / " + children.size(), 1, true,
                    v -> { route = group.id; changed(); });
                checkbox(row, group.title(locale()), count == 0 ? 0 : count == children.size() ? 1 : 2, editable, () -> {
                    boolean all = true;
                    for (ComponentDescriptor d : children) if (!selected.contains(d.getId())) { all = false; break; }
                    for (ComponentDescriptor d : children) { if (all) selected.remove(d.getId()); else selected.add(d.getId()); }
                    changed();
                });
            }
            for (ComponentDescriptor d : manifest.components) if (route.equals(menuCatalog.group(d.getId()))) {
                boolean related = effective.contains(d.getId()) && !selected.contains(d.getId());
                StringBuilder backends = new StringBuilder();
                for (com.termux.ui.wine.domain.GameRuntimeBackendType b : d.getRuntimeBackends()) {
                    if (backends.length() > 0) backends.append(" / ");
                    backends.append(b == com.termux.ui.wine.domain.GameRuntimeBackendType.ROOTFS_PROOT ? "PRoot" : "GLIBC");
                }
                String summary = backends + " · " + android.text.format.Formatter.formatFileSize(activity, d.getSize()) + " · " +
                    activity.getString(related ? R.string.offline_components_related : Boolean.TRUE.equals(installed.get(d.getId())) ?
                        R.string.offline_components_available : R.string.offline_components_pending);
                LinearLayout row = FrostedMenuRow.add(activity, container, d.getDisplayName(), summary, 3, false, null);
                checkbox(row, d.getDisplayName(), effective.contains(d.getId()) ? 1 : 0, editable && !related, () -> {
                    if (!selected.remove(d.getId())) selected.add(d.getId()); changed();
                });
            }
        }
        if (job != null && !operating) {
            if (!active && job.cleanup != OfflineBundleStore.Cleanup.FAILED &&
                    (job.phase == OfflineBundleStore.Phase.FAILED || job.phase == OfflineBundleStore.Phase.INTERRUPTED))
                menu.action(activity.getString(R.string.offline_components_retry), null, true,
                    v -> command(OfflineComponentBundles.RETRY));
            if (active && job.cleanup != OfflineBundleStore.Cleanup.RUNNING)
                menu.row(activity.getString(android.R.string.cancel), null, v -> command(OfflineComponentBundles.CANCEL));
            else if (!active && job.cleanup == OfflineBundleStore.Cleanup.FAILED)
                menu.action(activity.getString(R.string.offline_components_clear), null, true,
                v -> clear());
        }
        if (job == null && retained && !operating) menu.action(activity.getString(R.string.offline_components_clear),
            null, true, v -> clear());
        refresh();
    }
    private Locale locale() { return activity.getResources().getConfiguration().locale; }
    private String breadcrumb() {
        List<String> titles = new ArrayList<>(); String path = "";
        for (String part : route.split("/")) { path = path.isEmpty() ? part : path + "/" + part; titles.add(menuCatalog.groupInfo(path).title(locale())); }
        return String.join(" › ", titles);
    }
    private void checkbox(LinearLayout row, String label, int state, boolean enabled, Runnable click) {
        MaterialCheckBox box = new MaterialCheckBox(activity);
        box.setContentDescription(label); box.setCheckedState(state); box.setEnabled(enabled);
        box.setOnClickListener(v -> click.run());
        row.addView(box, 0, new LinearLayout.LayoutParams(Math.round(48 * activity.getResources().getDisplayMetrics().density), -2));
    }
    public boolean back() {
        if (route.isEmpty()) return false;
        int slash = route.lastIndexOf('/'); route = slash < 0 ? "" : route.substring(0, slash); changed(); return true;
    }
    private void changed() {
        revision++; error = "";
        if (job != null && !job.frozen && job.phase == OfflineBundleStore.Phase.READY && !OfflineBundleRunner.active(job.id)) {
            String id = job.id, path = route; Set<String> choices = new LinkedHashSet<>(selected);
            io.execute(() -> {
                try { new OfflineBundleStore(activity.getFilesDir()).updateSelection(id, choices, path); }
                catch (IOException e) { main.post(() -> { if (!closed) { error = safe(e); updateProgress(); } }); }
            });
        }
        redraw.run();
    }
    private void confirm(Set<String> choices) {
        try {
            OfflineBundleManifest effective = manifest.select(choices);
            StringBuilder message = new StringBuilder(activity.getString(R.string.offline_components_install_confirm));
            for (ComponentDescriptor d : effective.components) message.append("\n").append(d.getDisplayName()).append(choices.contains(d.getId()) ? "" : " · " + activity.getString(R.string.offline_components_related));
            new FrostedDialogBuilder(activity, R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.offline_components_install_selected)
                .setMessage(message.toString()).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.offline_components_install_selected, (dialog, which) -> {
                    try { OfflineComponentBundles.install(activity, job.id, choices); error = ""; }
                    catch (RuntimeException e) { error = activity.getString(R.string.offline_components_service_failed); }
                    main.postDelayed(this::refresh, 250);
                }).show();
        } catch (IOException e) { error = safe(e); updateProgress(); }
    }
    private void choose() {
        ExternalStorageAccess.ensure(activity, () -> {
            if (closed || !visible) return;
            chooser = SharedStorageChooserDialog.chooseArchives(activity, Environment.getExternalStorageDirectory(),
                new String[]{".7z", ".zip"}, file -> {
                    chooser = null;
                    if (!closed && visible) selectedFile(file);
                });
        }, () -> {
            if (!closed) { error = "offline_source_unreadable_reselect"; updateProgress(); }
        });
    }
    private void selectedFile(File file) {
        operating = true; error = ""; redraw.run();
        io.execute(() -> {
            String failure = "";
            try { OfflineComponentBundles.prepare(activity.getApplicationContext(), file); }
            catch (Exception e) { failure = safe(e); }
            final String message = failure;
            main.post(() -> { if (!closed) { operating = false; error = message; structure = ""; refresh(); } });
        });
    }
    private void clear() {
        operating = true; error = ""; redraw.run();
        io.execute(() -> {
            String failure = "";
            try { OfflineComponentBundles.clear(activity.getApplicationContext()); }
            catch (Exception e) { failure = safe(e); }
            final String message = failure;
            main.post(() -> { if (!closed) { operating = false; error = message; structure = ""; refresh(); } });
        });
    }
    private void command(String action) {
        try { OfflineComponentBundles.command(activity, action, job.id); error = ""; }
        catch (RuntimeException e) { error = activity.getString(R.string.offline_components_service_failed); }
        updateProgress(); main.postDelayed(this::refresh, 250);
    }
    public void hide() {
        visible = false; recovered = false; progress = null; clearItemViews(); main.removeCallbacks(poll);
    }
    private void clearItemViews() {
        itemContainer = null; itemRows.clear(); itemLabels.clear(); itemBars.clear();
    }
    public void close() {
        closed = true; hide();
        if (chooser != null) { chooser.dismiss(); chooser = null; }
        // Finish queued selection writes when rotation replaces this Activity.
        io.shutdown(); main.removeCallbacksAndMessages(null);
    }
    private final Runnable poll = this::refresh;
    private void refresh() {
        if (!visible || closed || reading) return;
        reading = true; main.removeCallbacks(poll); final long expectedRevision = revision;
        final boolean recover = !recovered || job != null && job.cleanup == OfflineBundleStore.Cleanup.FAILED &&
            !OfflineBundleRunner.active(job.id) && SystemClock.elapsedRealtime() >= nextRecovery;
        recovered = true;
        if (recover) nextRecovery = SystemClock.elapsedRealtime() + 30_000;
        io.execute(() -> {
            OfflineBundleStore.Job loaded = null; OfflineBundleManifest parsed = null;
            String failure = ""; boolean temporary = false; Map<String, Boolean> receipts = new HashMap<>();
            try {
                if (recover) {
                    try { OfflineBundleRunner.recoverIdle(activity.getApplicationContext()); }
                    catch (IOException e) { if (!"offline_installation_busy".equals(e.getMessage())) failure = safe(e); }
                }
                OfflineBundleStore store = new OfflineBundleStore(activity.getFilesDir()); temporary = store.hasTemporaryFiles(); loaded = store.latest();
                if (loaded != null) {
                    File file = new File(store.catalog(loaded.id), "bundle.json");
                    if (file.isFile()) {
                        if (file.length() > OfflineBundleManifest.MAX_BYTES) throw new IOException("offline_manifest_limit");
                        ComponentIndex index;
                        try (InputStream input = activity.getAssets().open("termux-app-packages/index-v1.json")) { index = new ComponentIndexParser().parse(input); }
                        parsed = OfflineBundleManifest.parse(Files.readAllBytes(file.toPath()), index);
                        ComponentInstallationReader reader = new ComponentInstallationReader(new ComponentStoragePaths(activity.getFilesDir()).getInstallDirectory());
                        for (ComponentDescriptor d : parsed.components) {
                            InstalledComponent current = reader.read(d.getId()).getActive().orElse(null);
                            receipts.put(d.getId(), current != null && current.getVersion() == d.getVersion() && current.getSha256().equals(d.getSha256()));
                        }
                    }
                }
            } catch (Exception e) { failure = safe(e); }
            final OfflineBundleStore.Job state = loaded; final OfflineBundleManifest catalog = parsed;
            final String message = failure;
            final boolean leftovers = temporary;
            main.post(() -> {
                reading = false; if (closed) return;
                if (expectedRevision == revision) {
                    boolean sameJob = job != null && state != null && job.id.equals(state.id);
                    job = state; manifest = catalog; installed = receipts; retained = leftovers;
                    if (state != null) { selected.clear(); selected.addAll(state.selected); if (!sameJob || !state.frozen) route = state.menuPath; }
                    else { selected.clear(); route = ""; }
                    if (!message.isEmpty()) error = message;
                    String next = (job == null ? "none" : job.id + job.phase + job.cleanup + job.items.keySet() +
                        OfflineBundleRunner.active(job.id)) + retained + operating + (manifest != null);
                    boolean changed = !next.equals(structure); structure = next;
                    if (visible && changed) redraw.run(); else updateProgress();
                }
                if (visible) main.postDelayed(poll, 1000);
            });
        });
    }
    private void updateProgress() {
        updateItems();
        if (progress == null) return;
        progress.setVisibility(View.VISIBLE);
        if (operating) { progress.setText(R.string.offline_components_preparing); return; }
        if (!error.isEmpty()) { progress.setText(describe(error)); return; }
        if (job == null) { progress.setText(""); progress.setVisibility(View.GONE); return; }
        OfflineBundleStore.Phase phase = job.busy() && !OfflineBundleRunner.active(job.id) ? OfflineBundleStore.Phase.INTERRUPTED : job.phase;
        String value = activity.getString(phaseLabel(phase)) + " · " + activity.getString(R.string.offline_components_progress, job.completed, job.total);
        if (phase != OfflineBundleStore.Phase.COMPLETE && job.bytes > 0) value += "\n" + android.text.format.Formatter.formatFileSize(activity, job.bytes) +
            (job.totalBytes > 0 ? " / " + android.text.format.Formatter.formatFileSize(activity, job.totalBytes) : "");
        if (phase != OfflineBundleStore.Phase.COMPLETE && !job.component.isEmpty()) {
            OfflineBundleStore.Item current = job.items.get(job.component);
            if (current == null) value += "\n" + activity.getString(R.string.offline_components_decoding);
            else if (current.phase != OfflineBundleStore.ItemPhase.COMPLETE) value += "\n" + current.name;
        }
        if (!job.error.isEmpty()) value += "\n" + describe(job.error);
        if (job.cleanup == OfflineBundleStore.Cleanup.RUNNING) value += "\n" + activity.getString(R.string.offline_components_cleaning);
        if (job.cleanup == OfflineBundleStore.Cleanup.FAILED) value += "\n" + describe(job.cleanupError);
        progress.setText(value);
    }
    private void renderItems(LinearLayout container) {
        itemContainer = new LinearLayout(activity); itemContainer.setOrientation(LinearLayout.VERTICAL);
        itemContainer.setTag("offline-install-queue"); container.addView(itemContainer);
        updateItems();
    }
    private void updateItems() {
        if (job == null || itemContainer == null) return;
        for (Iterator<Map.Entry<String, LinearLayout>> rows = itemRows.entrySet().iterator(); rows.hasNext();) {
            Map.Entry<String, LinearLayout> row = rows.next();
            OfflineBundleStore.Item item = job.items.get(row.getKey());
            if (item == null || item.phase == OfflineBundleStore.ItemPhase.COMPLETE) {
                itemContainer.removeView(row.getValue()); itemLabels.remove(row.getKey()); itemBars.remove(row.getKey()); rows.remove();
            }
        }
        int padding = Math.round(12 * activity.getResources().getDisplayMetrics().density), index = 0;
        for (OfflineBundleStore.Item item : job.items.values()) {
            if (item.phase == OfflineBundleStore.ItemPhase.COMPLETE) continue;
            if (!itemRows.containsKey(item.id)) {
                LinearLayout row = new LinearLayout(activity); row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(padding, padding / 2, padding, padding / 2);
                TextView name = new TextView(activity); name.setText(item.name); name.setTextSize(14);
                name.setTextColor(androidx.core.content.ContextCompat.getColor(activity, R.color.local_games_on_surface));
                row.addView(name);
                TextView label = new TextView(activity); label.setTextSize(12);
                label.setTextColor(androidx.core.content.ContextCompat.getColor(activity, R.color.local_games_on_surface));
                row.addView(label); itemLabels.put(item.id, label);
                ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100); bar.setTag("offline-progress:" + item.id); bar.setContentDescription(item.name);
                row.addView(bar, new LinearLayout.LayoutParams(-1, -2)); itemBars.put(item.id, bar);
                itemContainer.addView(row, index); itemRows.put(item.id, row);
            }
            index++;
            ProgressBar bar = itemBars.get(item.id); TextView label = itemLabels.get(item.id);
            if (bar == null || label == null) continue;
            String text = activity.getString(itemLabel(item.phase));
            if (item.phase == OfflineBundleStore.ItemPhase.VERIFYING && item.totalBytes > 0)
                text += " · " + item.percent() + "% · " + android.text.format.Formatter.formatFileSize(activity, item.bytes) +
                    " / " + android.text.format.Formatter.formatFileSize(activity, item.totalBytes);
            if (!item.error.isEmpty()) text += "\n" + describe(item.error);
            label.setText(text); bar.setIndeterminate(item.indeterminate()); bar.setProgress(item.percent());
        }
    }
    public static int itemLabel(OfflineBundleStore.ItemPhase phase) {
        switch (phase) {
            case VERIFYING: return R.string.offline_components_item_verifying;
            case VERIFIED: return R.string.offline_components_item_verified;
            case PREPARING: return R.string.offline_components_item_preparing;
            case REMOVING: return R.string.offline_components_item_removing;
            case INSTALLING: return R.string.offline_components_item_installing;
            case DEPLOYING: return R.string.offline_components_item_deploying;
            case COMPLETE: return R.string.offline_components_item_complete;
            case FAILED: return R.string.offline_components_failed;
            case CANCELLED: return R.string.offline_components_cancelled;
            case NOT_RUN: return R.string.offline_components_item_not_run;
            default: return R.string.offline_components_item_waiting;
        }
    }
    private String describe(String code) {
        switch (code) {
            case "offline_clear_previous_first": return activity.getString(R.string.offline_components_clear_required);
            case "offline_installation_busy": return activity.getString(R.string.offline_components_busy);
            case "offline_source_unreadable_reselect": return activity.getString(R.string.offline_components_source_unreadable);
            case "offline_source_changed_reselect": return activity.getString(R.string.offline_components_source_changed);
            case "offline_cleanup_failed": case "offline_path_invalid": return activity.getString(R.string.offline_components_cleanup_failed);
            default: return activity.getString(R.string.offline_components_error, code);
        }
    }
    private static String safe(Exception e) {
        String value = e.getMessage(); return value != null && value.matches("offline_[a-z0-9_]+(?::[A-Za-z0-9_.-]+)?") ? value : "offline_io_error";
    }
    public static int phaseLabel(OfflineBundleStore.Phase phase) {
        switch (phase) {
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
