package com.termux.ui.components.offline;

import android.content.Context;
import android.os.Environment;
import com.termux.ui.platform.ExternalStorageAccess;
import com.termux.ui.components.*;
import com.termux.ui.components.delivery.ComponentDeliveryCoordinator;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.*;
import com.termux.ui.domain.*;
import com.termux.ui.service.AndroidArchiveFileOperations;
import com.termux.ui.service.RuntimeInstallationGate;
import com.termux.ui.wine.runtime.RuntimeEditingStop;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owned by the existing foreground service's serial worker, never by an Activity. */
public final class OfflineBundleRunner {
    public interface Observer { void update(OfflineBundleStore.Job job); }
    private static final Map<String, AtomicBoolean> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<String, OfflineBundleLease> WORK = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>(), RUNNING = new HashSet<>();
    private final Context context;
    private final OfflineBundleStore store;
    private final Observer observer;
    private final ComponentIndex pinnedIndex;
    private final ArchiveFileOperations fileOperations;
    private OfflineBundleStore.Job job;
    private long lastProgress;
    public OfflineBundleRunner(Context context, Observer observer) {
        this(context, observer, null, new AndroidArchiveFileOperations());
    }
    OfflineBundleRunner(Context context, Observer observer, ComponentIndex index, ArchiveFileOperations operations) {
        this.context = context.getApplicationContext(); this.store = new OfflineBundleStore(context.getFilesDir()); this.observer = observer;
        this.pinnedIndex = index; this.fileOperations = operations;
    }
    public static boolean reserve(String id) {
        synchronized (OfflineBundleStore.class) { return ACTIVE.putIfAbsent(id, new AtomicBoolean()) == null; }
    }
    public static boolean accept(File files, String id, boolean prepared) {
        synchronized (OfflineBundleStore.class) {
            if (prepared) return PENDING.remove(id) && ACTIVE.containsKey(id);
            if (!ACTIVE.isEmpty()) return false;
            try {
                OfflineBundleLease lease = OfflineBundleLease.acquireWork(files);
                ACTIVE.put(id, new AtomicBoolean()); WORK.put(id, lease);
                return true;
            } catch (IOException busy) { return false; }
        }
    }
    public static void release(String id) {
        synchronized (OfflineBundleStore.class) {
            OfflineBundleLease lease = WORK.remove(id);
            try { if (lease != null) lease.close(); }
            catch (IOException error) { android.util.Log.w("OfflineBundleRunner", "Unable to close work lease", error); }
            PENDING.remove(id); RUNNING.remove(id); ACTIVE.remove(id);
        }
    }
    /** Admission retains its OS lease until the foreground worker finishes or startup fails. */
    public static OfflineBundleStore.Job prepare(Context context) throws IOException {
        OfflineBundleLease lease;
        synchronized (OfflineBundleStore.class) {
            if (!ACTIVE.isEmpty()) throw new IOException("offline_installation_busy");
            lease = OfflineBundleLease.acquireWork(context.getFilesDir());
        }
        boolean transferred = false;
        try {
            OfflineBundleRunner runner = new OfflineBundleRunner(context, state -> {});
            if (runner.store.hasReadyWork()) throw new IOException("offline_clear_previous_first");
            runner.clearRetained();
            OfflineBundleStore.Job job = runner.store.create();
            synchronized (OfflineBundleStore.class) {
                ACTIVE.put(job.id, new AtomicBoolean()); WORK.put(job.id, lease); PENDING.add(job.id);
            }
            transferred = true;
            return job;
        } finally { if (!transferred) lease.close(); }
    }
    public static void clearIdle(Context context) throws IOException {
        OfflineBundleLease lease;
        synchronized (OfflineBundleStore.class) {
            if (!ACTIVE.isEmpty()) throw new IOException("offline_installation_busy");
            lease = OfflineBundleLease.acquireWork(context.getFilesDir());
        }
        try (OfflineBundleLease ignored = lease) {
            new OfflineBundleRunner(context, state -> {}).clearRetained();
        }
    }
    private void clearRetained() throws IOException {
        Set<String> owners = store.temporaryOwners();
        if (owners.isEmpty() && !store.hasTemporaryFiles()) return;
        if (owners.isEmpty()) owners.add(UUID.randomUUID().toString());
        for (String owner : owners) {
            try (OfflineBundleLease ignored = mutationLease(owner)) {
                installer().cleanupLocalBatch(owner);
                ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), owner);
            } catch (IOException error) { throw error; }
              catch (Exception error) { throw new IOException("offline_cleanup_failed", error); }
        }
        store.clearTemporaryFiles();
    }
    public static boolean active(String id) { return ACTIVE.containsKey(id); }
    public static void cancel(String id) { AtomicBoolean signal = ACTIVE.get(id); if (signal != null) signal.set(true); }
    public static void cancelAll() {
        synchronized (OfflineBundleStore.class) {
            for (AtomicBoolean signal : ACTIVE.values()) signal.set(true);
            for (String id : new ArrayList<>(ACTIVE.keySet())) if (!RUNNING.contains(id)) release(id);
        }
    }

    public void execute(String id, File source, boolean install, boolean clear) {
        execute(id, source, install, clear, null);
    }
    public void execute(String id, File source, boolean install, boolean clear, Collection<String> requested) {
        try {
            synchronized (OfflineBundleStore.class) {
                if (!ACTIVE.containsKey(id)) throw new IOException("offline_cancelled");
                if (!WORK.containsKey(id)) WORK.put(id, OfflineBundleLease.acquireWork(context.getFilesDir()));
                RUNNING.add(id);
            }
            job = store.load(id);
            if (clear) {
                try (OfflineBundleLease ignored = mutationLease()) {
                    installer().cleanupLocalBatch(id);
                    ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), id);
                }
                OfflineBundleArchive.delete(store.work(id)); job.phase = OfflineBundleStore.Phase.CANCELLED; job.error = ""; save(); return;
            }
            check();
            ComponentIndex index = pinnedIndex;
            if (index == null) try (InputStream input = context.getAssets().open("termux-app-packages/index-v1.json")) { index = new ComponentIndexParser().parse(input); }
            if (!ExternalStorageAccess.hasPermission(context)) throw new IOException("offline_source_unreadable_reselect");
            File sharedRoot = Environment.getExternalStorageDirectory();
            long sourceLimit = OfflineBundleManifest.maxArchiveBytes(index);
            if (source != null) {
                OfflineBundleSource.capture(sharedRoot, source, sourceLimit, job);
                save();
            }
            File sourceFile = verifySource(sourceLimit);
            boolean performInstall = install || job.frozen;
            if (requested != null && (!install || job.frozen && !new LinkedHashSet<>(requested).equals(job.selected)))
                throw new IOException("offline_selection_frozen");
            if (!job.frozen && install) {
                if (job.phase != OfflineBundleStore.Phase.READY) throw new IOException("offline_selection_not_ready");
                if (requested != null) {
                    if (requested.size() != new HashSet<>(requested).size()) throw new IOException("offline_selection_duplicate");
                    job.selected.clear(); job.selected.addAll(requested);
                }
            }
            job.phase = OfflineBundleStore.Phase.VERIFYING; job.error = ""; job.completed = 0; save();
            OfflineBundleArchive archive = new OfflineBundleArchive(index, new File(context.getFilesDir(), "usr/bin/7z"), new OfflineBundleArchive.Monitor() {
                public void check() throws IOException { OfflineBundleRunner.this.check(); }
                public void progress(String component, long bytes, long total) throws IOException {
                    job.component = component; job.bytes = bytes; job.totalBytes = total; OfflineBundleRunner.this.progress();
                }
            });
            OfflineBundleArchive.delete(store.catalog(id));
            OfflineBundleManifest complete = archive.inspect(sourceFile, store.catalog(id));
            verifySource(sourceLimit);
            if (!performInstall) {
                job.total = complete.components.size(); job.phase = OfflineBundleStore.Phase.READY; job.component = ""; save(); return;
            }
            OfflineBundleManifest manifest = complete.select(job.selected);
            if (job.frozen && !manifest.ids().equals(job.effective)) throw new IOException("offline_selection_changed");
            job.effective.clear(); job.effective.addAll(manifest.ids()); job.frozen = true; job.total = job.effective.size(); save();
            OfflineBundleArchive.delete(store.payloads(id));
            OfflineBundleManifest staged = archive.stage(sourceFile, store.payloads(id), job.effective);
            if (!staged.ids().equals(manifest.ids())) throw new IOException("offline_selection_changed");
            verifySource(sourceLimit);
            tools(manifest);
            long headroom = 0;
            for (ComponentDescriptor descriptor : manifest.components) headroom = Math.max(headroom, headroom(descriptor));
            OfflineBundleArchive.space(store.work(id), headroom);
            install(manifest, sourceLimit);
        } catch (Exception error) {
            if (job != null) {
                boolean cancelled = Thread.currentThread().isInterrupted() || cancelled();
                if (!cancelled && job.phase == OfflineBundleStore.Phase.VERIFYING && !job.sourcePath.isEmpty()) {
                    try { verifySource(Long.MAX_VALUE); }
                    catch (IOException unavailable) { error = unavailable; }
                }
                job.phase = cancelled ? OfflineBundleStore.Phase.CANCELLED : OfflineBundleStore.Phase.FAILED;
                job.error = cancelled ? "" : code(error);
                if (cancelled) try {
                    OfflineBundleArchive.delete(store.work(id));
                    ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), id);
                } catch (IOException cleanup) { job.error = "offline_cleanup_failed"; }
                try { save(); } catch (IOException ignored) { }
                com.termux.ui.diagnostics.DiagnosticLog.event(context.getFilesDir(), "install", "offline_bundle", id,
                    job.phase.name(), "component=" + job.component + " error=" + job.error, null);
            }
        } finally { release(id); }
    }

    private File verifySource(long limit) throws IOException {
        check();
        if (!ExternalStorageAccess.hasPermission(context)) throw new IOException("offline_source_unreadable_reselect");
        return OfflineBundleSource.verify(Environment.getExternalStorageDirectory(), limit, job);
    }

    private void install(OfflineBundleManifest manifest, long sourceLimit) throws Exception {
        OfflineBundleLease lease = mutationLease();
        try (OfflineBundleLease ignored = lease) {
            verifySource(sourceLimit);
            job.phase = OfflineBundleStore.Phase.INSTALLING; job.completed = 0; save();
            Map<String, String> installedFingerprints = new LinkedHashMap<>();
            ComponentStoragePaths paths = new ComponentStoragePaths(context.getFilesDir());
            FileComponentTaskRepository repository = new FileComponentTaskRepository(paths.getTasksDirectory());
            ComponentInstaller installer = installer();
            installer.setReplacement(new ComponentInstaller.Replacement() {
                private ComponentReinstallTransaction transaction(ComponentTask task) throws IOException {
                    return new ComponentReinstallTransaction(context.getFilesDir(), task.getTaskId(), job.id);
                }
                public File beforeInstall(ComponentTask task, File archive, DownloadControl control) throws IOException {
                    ComponentDescriptor descriptor = manifest.components.stream().filter(d -> d.getId().equals(task.getPackageName()))
                        .findFirst().orElseThrow(() -> new IOException("offline_component_missing"));
                    return transaction(task).prepare(task.getPackageName(), task.getExpectedSize(), task.getSha256(), archive,
                        () -> check(), () -> {
                            boolean manageable = true;
                            try { ComponentMaintenance.requireManageable(descriptor.getId()); } catch (IOException e) { manageable = false; }
                            if (manageable) com.termux.ui.service.ComponentMutationStop.stop(context.getFilesDir(),
                                com.termux.ui.api.LocalGames.requireHost(context), descriptor.getId());
                            new ComponentMaintenance(context.getFilesDir(), new File(store.work(job.id), "old-downloads"), lease).uninstallCatalog(descriptor);
                        });
                }
                public void installed(ComponentTask task, File directory) throws IOException { transaction(task).installed(directory); }
                public void failed(ComponentTask task) throws IOException {
                    ComponentDescriptor descriptor = manifest.components.stream().filter(d -> d.getId().equals(task.getPackageName()))
                        .findFirst().orElseThrow(() -> new IOException("offline_component_missing"));
                    transaction(task).installationFailed(() -> new ComponentMaintenance(context.getFilesDir(),
                        new File(store.work(job.id), "old-downloads"), lease).uninstallCatalog(descriptor));
                }
            });
            installer.cleanupLocalBatch(job.id);
            ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), job.id);
            ComponentDeliveryCoordinator local = new ComponentDeliveryCoordinator(repository, null, installer, null);
            installItems(manifest, local, repository, installedFingerprints);
            for (ComponentDescriptor descriptor : manifest.components) {
                InstalledComponent installed = installer.findActive(descriptor.getId()).orElseThrow(() -> new IOException("offline_completed_component_missing"));
                if (!OfflinePayloads.fingerprint(installed.getDirectory(), this::check).equals(installedFingerprints.get(descriptor.getId())))
                    throw new IOException("offline_completed_component_changed");
            }
            job.phase = OfflineBundleStore.Phase.COMPLETE; job.component = ""; save();
            try { OfflineBundleArchive.delete(store.work(job.id)); }
            catch (IOException cleanup) { job.error = "offline_cleanup_failed"; save(); }
        }
    }

    private ComponentInstaller installer() throws IOException {
        ComponentStoragePaths paths = new ComponentStoragePaths(context.getFilesDir());
        ComponentInstaller installer = new ComponentInstaller(new FileComponentTaskRepository(paths.getTasksDirectory()),
            paths.getInstallDirectory(), fileOperations, Collections.singletonList("/data/data/com.termux/files/usr/"));
        installer.setOpenGLToolsDirectory(new File(context.getFilesDir(), "usr/bin"));
        return installer;
    }

    private OfflineBundleLease mutationLease() throws Exception {
        return mutationLease(job.id);
    }
    private OfflineBundleLease mutationLease(String owner) throws Exception {
        synchronized (RuntimeEditingStop.LOCK) {
            return com.termux.ui.wine.recovery.GameAssetMutationLock.call(() -> {
                try {
                    RuntimeInstallationGate.requireComponentSlot(context.getFilesDir(), owner);
                    for (com.termux.ui.domain.CustomComponentInstallTask task : new FileCustomComponentInstallTaskRepository(
                            new GameStoragePaths(context.getFilesDir()).getCustomComponentInstallTasksDirectory()).list()) {
                        if (!task.getState().isTerminal()) throw new IOException("runtime_installation_busy");
                    }
                    return OfflineBundleLease.acquire(context.getFilesDir());
                } catch (IOException error) { throw error; }
                  catch (Exception error) { throw new IOException(error.getMessage(), error); }
            });
        }
    }

    private void installItems(OfflineBundleManifest manifest, ComponentDeliveryCoordinator local,
            FileComponentTaskRepository repository, Map<String, String> installedFingerprints) throws IOException {
        List<ComponentDescriptor> ordered = new ArrayList<>(manifest.components);
        // Engine cleanup also removes its owned prefix-template component. Install templates later.
        ordered.sort(Comparator.comparingInt(d -> WineComponentCleanup.isWine(d.getId()) ? 0 : 1));
        for (ComponentDescriptor descriptor : ordered) {
            check(); job.component = descriptor.getId(); save();
            File archive = new File(store.payloads(job.id), descriptor.getId() + ".archive");
            OfflineBundleArchive.space(store.work(job.id), headroom(descriptor));
            // Each explicit install starts over; prior child phases must never bypass removal.
            String child = "offline." + job.id + "." + UUID.randomUUID();
            local.enqueue(descriptor, child);
            java.util.concurrent.atomic.AtomicReference<IOException> controlFailure = new java.util.concurrent.atomic.AtomicReference<>();
            try {
                local.executeLocal(child, archive, () -> {
                    try { check(); OfflineBundleArchive.space(store.work(job.id), 0); return DownloadControl.Decision.CONTINUE; }
                    catch (IOException e) { controlFailure.set(e); return DownloadControl.Decision.CANCEL; }
                }, task -> {
                    try { progress(); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                });
                installedFingerprints.put(descriptor.getId(),
                    new ComponentReinstallTransaction(context.getFilesDir(), child, job.id).committedFingerprint());
            } catch (IOException e) {
                if (!cancelled()) retireChild(repository, child);
                if (controlFailure.get() != null) throw controlFailure.get();
                throw e;
            }
            job.completed++; save(); Files.deleteIfExists(archive.toPath());
            new ComponentReinstallTransaction(context.getFilesDir(), child, job.id).discardInput();
        }
    }

    private static void retireChild(FileComponentTaskRepository repository, String child) throws IOException {
        ComponentTask task = repository.find(child).orElse(null);
        if (task != null && !task.getState().isTerminal()) repository.save(task.transition(ComponentTaskState.CANCELLED,
            task.getDownloadedBytes(), "", "", "", ""));
    }

    private void tools(OfflineBundleManifest manifest) throws IOException {
        Set<String> needed = new LinkedHashSet<>();
        for (ComponentDescriptor descriptor : manifest.components) {
            File payload = new File(store.payloads(job.id), descriptor.getId() + ".archive");
            byte[] magic = new byte[8];
            try (InputStream input = new FileInputStream(payload)) { if (input.read(magic) < 6) throw new IOException("offline_payload_truncated"); }
            if (TurnipComponents.isBuiltIn(descriptor.getId()) || (magic[0] == 0x37 && magic[1] == 0x7a)) needed.add("7z");
            if (OpenGLComponents.contains(descriptor.getId()) && (magic[0] & 255) == 0x28 && (magic[1] & 255) == 0xb5 && magic[2] == 0x2f && (magic[3] & 255) == 0xfd) needed.add("zstd");
            if (new String(magic, java.nio.charset.StandardCharsets.US_ASCII).equals("!<arch>\n") && OpenGLComponents.isHost(descriptor.getId())) {
                try (org.apache.commons.compress.archivers.ar.ArArchiveInputStream input = new org.apache.commons.compress.archivers.ar.ArArchiveInputStream(new FileInputStream(payload))) {
                    org.apache.commons.compress.archivers.ar.ArArchiveEntry entry;
                    while ((entry = input.getNextArEntry()) != null) { check(); if (entry.getName().equals("data.tar.zst")) needed.add("zstd"); }
                }
            }
        }
        for (String tool : needed) if (!new File(context.getFilesDir(), "usr/bin/" + tool).canExecute()) throw new IOException("offline_tool_missing:" + tool);
    }

    private boolean cancelled() { AtomicBoolean flag = ACTIVE.get(job.id); return flag == null || flag.get(); }
    private void check() throws IOException {
        if (Thread.currentThread().isInterrupted() || cancelled()) throw new IOException("offline_cancelled");
    }
    private void progress() throws IOException { if (System.currentTimeMillis() - lastProgress >= 750) save(); }
    private void save() throws IOException {
        store.save(job); lastProgress = System.currentTimeMillis();
        try { observer.update(job); } catch (RuntimeException ignored) { }
    }
    private static String code(Exception error) {
        if (error instanceof ComponentInstallException) {
            String code = ((ComponentInstallException)error).getErrorCode();
            if (code != null && code.matches("[a-z0-9_]+")) return "offline_install_" + code;
        }
        String message = error.getMessage();
        return message != null && message.matches("[a-z][a-z0-9_]*(?::[A-Za-z0-9_.-]+)?") ? message : "offline_io_error";
    }
    private static long headroom(ComponentDescriptor descriptor) { return Math.min(descriptor.getSize(), 256L * 1024 * 1024) * 2; }
}
