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
    interface Check { void check() throws IOException; }
    interface RuntimePreparation {
        void start(String taskId) throws IOException;
        void await(String taskId, Check control) throws IOException;
        void cancel(String taskId) throws IOException;
    }
    private static final Map<String, AtomicBoolean> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<String, OfflineBundleLease> WORK = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>(), RUNNING = new HashSet<>();
    private final Context context;
    private final OfflineBundleStore store;
    private final Observer observer;
    private final ComponentIndex pinnedIndex;
    private final ArchiveFileOperations fileOperations;
    private final RuntimePreparation runtimePreparation;
    private OfflineBundleStore.Job job;
    private long lastProgress;
    public OfflineBundleRunner(Context context, Observer observer) {
        this(context, observer, null, new AndroidArchiveFileOperations());
    }
    OfflineBundleRunner(Context context, Observer observer, ComponentIndex index, ArchiveFileOperations operations) {
        this(context, observer, index, operations, new OfflineRootfsSetup(context));
    }
    OfflineBundleRunner(Context context, Observer observer, ComponentIndex index, ArchiveFileOperations operations,
                        RuntimePreparation runtimePreparation) {
        this.context = context.getApplicationContext(); this.store = new OfflineBundleStore(context.getFilesDir()); this.observer = observer;
        this.pinnedIndex = index; this.fileOperations = operations;
        this.runtimePreparation = runtimePreparation;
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
    /** Called on the page's IO worker. Never resumes an interrupted installation. */
    public static void recoverIdle(Context context) throws IOException {
        OfflineBundleLease lease;
        synchronized (OfflineBundleStore.class) {
            if (!ACTIVE.isEmpty()) return;
            lease = OfflineBundleLease.acquireWork(context.getFilesDir());
        }
        try (OfflineBundleLease ignored = lease) {
            OfflineBundleRunner runner = new OfflineBundleRunner(context, state -> {});
            runner.job = runner.store.latest();
            if (runner.job == null) { runner.clearRetained(); return; }
            if (runner.job.phase == OfflineBundleStore.Phase.READY) return;
            if (!runner.job.terminal()) {
                runner.job.phase = OfflineBundleStore.Phase.INTERRUPTED;
                runner.finishItems(OfflineBundleStore.ItemPhase.CANCELLED);
            }
            if (runner.job.cleanup != OfflineBundleStore.Cleanup.COMPLETE || runner.store.work(runner.job.id).exists())
                runner.cleanupJob();
        }
    }
    public static void startupFailed(Context context, OfflineBundleStore.Job job) throws IOException {
        OfflineBundleRunner runner = new OfflineBundleRunner(context, state -> {});
        runner.job = job;
        try {
            job.phase = OfflineBundleStore.Phase.FAILED; job.error = "offline_service_unavailable";
            runner.cleanupJob();
        } finally { release(job.id); }
    }
    private void cleanupJob() throws IOException {
        job.cleanup = OfflineBundleStore.Cleanup.RUNNING; job.cleanupError = "";
        try {
            save();
            if (!job.runtimeSetupId.isEmpty()) runtimePreparation.cancel(job.runtimeSetupId);
            try (OfflineBundleLease ignored = mutationLease()) {
                installer().cleanupLocalBatch(job.id);
                ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), job.id);
                store.requireSafeRoot();
                OfflineBundleArchive.delete(store.work(job.id));
            }
            job.cleanup = OfflineBundleStore.Cleanup.COMPLETE;
        } catch (Exception error) {
            job.cleanup = OfflineBundleStore.Cleanup.FAILED;
            job.cleanupError = "offline_cleanup_failed";
        }
        save();
    }
    private void finishItems(OfflineBundleStore.ItemPhase stopped) {
        for (OfflineBundleStore.Item item : job.items.values()) {
            if (item.phase == OfflineBundleStore.ItemPhase.COMPLETE) continue;
            if (item.id.equals(job.component)) { item.phase = stopped; item.error = job.error; }
            else item.phase = OfflineBundleStore.ItemPhase.NOT_RUN;
        }
    }
    private void clearRetained() throws IOException {
        Set<String> owners = store.temporaryOwners();
        if (owners.isEmpty() && !store.hasTemporaryFiles()) return;
        if (owners.isEmpty()) owners.add(UUID.randomUUID().toString());
        for (String owner : owners) {
            File record = new File(store.root(), "tasks/" + owner + ".properties");
            if (record.isFile()) {
                OfflineBundleStore.Job retained = null;
                try { retained = store.load(owner); }
                catch (IOException unreadable) { /* Admission below still rejects any active setup. */ }
                if (retained != null && !retained.runtimeSetupId.isEmpty()) runtimePreparation.cancel(retained.runtimeSetupId);
            }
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
                job.phase = OfflineBundleStore.Phase.CANCELLED; job.error = "";
                finishItems(OfflineBundleStore.ItemPhase.CANCELLED); return;
            }
            job.cleanup = OfflineBundleStore.Cleanup.NONE; job.cleanupError = "";
            if (!job.runtimeSetupId.isEmpty()) runtimePreparation.cancel(job.runtimeSetupId);
            job.runtimeSetupId = "";
            // A retry starts a fresh attempt, including source validation and all selected items.
            for (OfflineBundleStore.Item item : job.items.values()) {
                item.phase = OfflineBundleStore.ItemPhase.WAITING; item.bytes = 0; item.totalBytes = 0; item.error = "";
            }
            job.component = ""; job.completed = 0; job.bytes = 0; job.totalBytes = 0;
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
                public void itemProgress(String component, long bytes, long total, boolean verified) throws IOException {
                    OfflineBundleStore.Item item = job.items.get(component);
                    if (item == null) return;
                    boolean changed = item.phase != OfflineBundleStore.ItemPhase.VERIFYING;
                    item.bytes = bytes; item.totalBytes = total;
                    item.phase = verified ? OfflineBundleStore.ItemPhase.VERIFIED : OfflineBundleStore.ItemPhase.VERIFYING;
                    if (changed || verified) save(); else OfflineBundleRunner.this.progress();
                }
            });
            if (!store.work(id).isDirectory() && !store.work(id).mkdirs()) throw new IOException("offline_work_create_failed");
            OfflineBundleArchive.delete(store.catalog(id));
            OfflineBundleManifest complete = archive.inspect(sourceFile, store.catalog(id));
            verifySource(sourceLimit);
            if (!performInstall) {
                job.total = complete.components.size(); job.phase = OfflineBundleStore.Phase.READY; job.component = ""; save(); return;
            }
            OfflineBundleManifest manifest = complete.select(job.selected);
            if (job.frozen && !manifest.ids().equals(job.effective)) throw new IOException("offline_selection_changed");
            job.effective.clear(); job.effective.addAll(manifest.ids()); job.frozen = true; job.total = job.effective.size();
            job.component = ""; job.bytes = 0; job.totalBytes = 0;
            job.items.clear();
            for (ComponentDescriptor descriptor : ordered(manifest))
                job.items.put(descriptor.getId(), new OfflineBundleStore.Item(descriptor.getId(), descriptor.getDisplayName()));
            save();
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
                finishItems(cancelled ? OfflineBundleStore.ItemPhase.CANCELLED : OfflineBundleStore.ItemPhase.FAILED);
                try { save(); } catch (IOException ignored) { }
                com.termux.ui.diagnostics.DiagnosticLog.event(context.getFilesDir(), "install", "offline_bundle", id,
                    job.phase.name(), "component=" + job.component + " error=" + job.error, null);
            }
        } finally {
            try { if (job != null && job.terminal()) cleanupJob(); }
            catch (IOException cleanup) { android.util.Log.w("OfflineBundleRunner", "Unable to persist cleanup result", cleanup); }
            finally { release(id); }
        }
    }

    private File verifySource(long limit) throws IOException {
        check();
        if (!ExternalStorageAccess.hasPermission(context)) throw new IOException("offline_source_unreadable_reselect");
        return OfflineBundleSource.verify(Environment.getExternalStorageDirectory(), limit, job);
    }

    private void install(OfflineBundleManifest manifest, long sourceLimit) throws Exception {
        OfflineBundleLease lease = mutationLease();
        final OfflineBundleLease componentLease = lease;
        try {
            verifySource(sourceLimit);
            job.phase = OfflineBundleStore.Phase.INSTALLING; job.completed = 0;
            job.component = ""; job.bytes = 0; job.totalBytes = 0; save();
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
                            itemState(descriptor.getId(), OfflineBundleStore.ItemPhase.REMOVING);
                            boolean manageable = true;
                            try { ComponentMaintenance.requireManageable(descriptor.getId()); } catch (IOException e) { manageable = false; }
                            if (manageable) com.termux.ui.service.ComponentMutationStop.stop(context.getFilesDir(),
                                com.termux.ui.api.LocalGames.requireHost(context), descriptor.getId());
                            new ComponentMaintenance(context.getFilesDir(), new File(store.work(job.id), "old-downloads"), componentLease).uninstallCatalog(descriptor);
                        });
                }
                public void installed(ComponentTask task, File directory) throws IOException { transaction(task).installed(directory); }
                public void failed(ComponentTask task) throws IOException {
                    ComponentDescriptor descriptor = manifest.components.stream().filter(d -> d.getId().equals(task.getPackageName()))
                        .findFirst().orElseThrow(() -> new IOException("offline_component_missing"));
                    transaction(task).installationFailed(() -> new ComponentMaintenance(context.getFilesDir(),
                        new File(store.work(job.id), "old-downloads"), componentLease).uninstallCatalog(descriptor));
                }
            });
            installer.cleanupLocalBatch(job.id);
            ComponentReinstallTransaction.discardOwnedInputs(context.getFilesDir(), job.id);
            ComponentDeliveryCoordinator local = new ComponentDeliveryCoordinator(repository, null, installer, null);
            installItems(manifest, local, repository, installedFingerprints);
            verifyInstalled(manifest, installer, installedFingerprints);
            String image = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT;
            if (manifest.ids().contains(image)) {
                check(); job.component = image; itemState(image, OfflineBundleStore.ItemPhase.DEPLOYING);
                job.runtimeSetupId = "setup-" + UUID.randomUUID(); save();
                synchronized (RuntimeEditingStop.LOCK) {
                    // The persisted setup task takes over admission before any other mutation can enter.
                    lease.close();
                    runtimePreparation.start(job.runtimeSetupId);
                }
                runtimePreparation.await(job.runtimeSetupId, () -> { check(); progress(); });
                lease = mutationLease();
                verifyInstalled(manifest, installer, installedFingerprints);
                itemState(image, OfflineBundleStore.ItemPhase.COMPLETE); job.completed++;
            }
            check(); job.phase = OfflineBundleStore.Phase.COMPLETE; job.component = ""; save();
        } finally { lease.close(); }
    }

    private void verifyInstalled(OfflineBundleManifest manifest, ComponentInstaller installer,
                                 Map<String, String> installedFingerprints) throws IOException {
            for (ComponentDescriptor descriptor : manifest.components) {
                job.component = descriptor.getId();
                try {
                    InstalledComponent installed = installer.findActive(descriptor.getId()).orElseThrow(() -> new IOException("offline_completed_component_missing"));
                    if (!OfflinePayloads.fingerprint(installed.getDirectory(), this::check).equals(installedFingerprints.get(descriptor.getId())))
                        throw new IOException("offline_completed_component_changed");
                } catch (IOException error) {
                    // A provisional per-item success must not survive a failed final integrity check.
                    if (!Thread.currentThread().isInterrupted() && !cancelled()) {
                        OfflineBundleStore.Item item = job.items.get(descriptor.getId());
                        if (item.phase == OfflineBundleStore.ItemPhase.COMPLETE) job.completed--;
                        item.phase = OfflineBundleStore.ItemPhase.FAILED;
                    }
                    throw error;
                }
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
        for (ComponentDescriptor descriptor : ordered(manifest)) {
            check(); job.component = descriptor.getId(); itemState(descriptor.getId(), OfflineBundleStore.ItemPhase.PREPARING);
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
                    try {
                        if (task.getState() == ComponentTaskState.INSTALLING)
                            itemState(descriptor.getId(), OfflineBundleStore.ItemPhase.INSTALLING);
                        else progress();
                    } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                });
                installedFingerprints.put(descriptor.getId(),
                    new ComponentReinstallTransaction(context.getFilesDir(), child, job.id).committedFingerprint());
            } catch (IOException e) {
                if (!cancelled()) retireChild(repository, child);
                if (controlFailure.get() != null) throw controlFailure.get();
                throw e;
            }
            boolean deploy = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT.equals(descriptor.getId());
            itemState(descriptor.getId(), deploy ? OfflineBundleStore.ItemPhase.PREPARING : OfflineBundleStore.ItemPhase.COMPLETE);
            if (!deploy) job.completed++;
            save(); Files.deleteIfExists(archive.toPath());
            new ComponentReinstallTransaction(context.getFilesDir(), child, job.id).discardInput();
        }
    }

    private static List<ComponentDescriptor> ordered(OfflineBundleManifest manifest) {
        List<ComponentDescriptor> result = new ArrayList<>(manifest.components);
        // Engine removal also removes its prefix-template component. Restore templates later.
        result.sort(Comparator.comparingInt(d -> WineComponentCleanup.isWine(d.getId()) ? 0 : 1));
        return result;
    }
    private void itemState(String id, OfflineBundleStore.ItemPhase phase) throws IOException {
        OfflineBundleStore.Item item = job.items.get(id);
        if (item != null) { item.phase = phase; save(); }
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
