package com.termux.ui.components.offline;

import android.content.Context;
import android.net.Uri;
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
    public static boolean reserve(String id) { return ACTIVE.putIfAbsent(id, new AtomicBoolean()) == null; }
    public static boolean active(String id) { return ACTIVE.containsKey(id); }
    public static void cancel(String id) { AtomicBoolean signal = ACTIVE.get(id); if (signal != null) signal.set(true); }
    public static void cancelAll() { for (AtomicBoolean signal : ACTIVE.values()) signal.set(true); }

    public void execute(String id, Uri source, boolean install, boolean clear) {
        try {
            job = store.load(id);
            if (clear) {
                try (OfflineBundleLease ignored = mutationLease()) { installer().cleanupLocalBatch(id); }
                OfflineBundleArchive.delete(store.work(id)); job.phase = OfflineBundleStore.Phase.CANCELLED; job.error = ""; save(); return;
            }
            check();
            ComponentIndex index = pinnedIndex;
            if (index == null) try (InputStream input = context.getAssets().open("termux-app-packages/index-v1.json")) { index = new ComponentIndexParser().parse(input); }
            if (source != null) copy(source, index);
            if (!store.snapshot(id).isFile() || job.sha256.isEmpty()) throw new IOException("offline_snapshot_missing_reselect");
            if (!job.sha256.equals(OfflinePayloads.digest(store.snapshot(id), this::check))) throw new IOException("offline_snapshot_changed_reselect");
            OfflineBundleManifest manifest;
            if (!install || job.phase != OfflineBundleStore.Phase.READY) {
                job.phase = OfflineBundleStore.Phase.VERIFYING; job.error = ""; save();
                OfflineBundleArchive.delete(store.payloads(id));
                manifest = new OfflineBundleArchive(index, new File(context.getFilesDir(), "usr/bin/7z"), new OfflineBundleArchive.Monitor() {
                    public void check() throws IOException { OfflineBundleRunner.this.check(); }
                    public void progress(String component, long bytes, long total) throws IOException {
                        job.component = component; job.bytes = bytes; job.totalBytes = total; OfflineBundleRunner.this.progress();
                    }
                }).stage(store.snapshot(id), store.payloads(id));
            } else {
                File manifestFile = new File(store.payloads(id), "bundle.json");
                if (manifestFile.length() > OfflineBundleManifest.MAX_BYTES) throw new IOException("offline_manifest_limit");
                byte[] bytes = Files.readAllBytes(manifestFile.toPath());
                manifest = OfflineBundleManifest.parse(bytes, index);
            }
            tools(manifest);
            long headroom = 0;
            for (ComponentDescriptor descriptor : manifest.components) headroom = Math.max(headroom, headroom(descriptor));
            OfflineBundleArchive.space(store.work(id), headroom);
            job.total = manifest.components.size(); job.phase = OfflineBundleStore.Phase.READY; job.component = ""; job.error = ""; save();
            if (install) install(manifest);
        } catch (Exception error) {
            if (job != null) {
                boolean cancelled = Thread.currentThread().isInterrupted() || cancelled();
                job.phase = cancelled ? OfflineBundleStore.Phase.CANCELLED : OfflineBundleStore.Phase.FAILED;
                job.error = cancelled ? "" : code(error);
                if (cancelled) try { OfflineBundleArchive.delete(store.work(id)); } catch (IOException cleanup) { job.error = "offline_cleanup_failed"; }
                try { save(); } catch (IOException ignored) { }
                com.termux.ui.diagnostics.DiagnosticLog.event(context.getFilesDir(), "install", "offline_bundle", id,
                    job.phase.name(), "component=" + job.component + " error=" + job.error, null);
            }
        } finally { ACTIVE.remove(id); }
    }

    private void copy(Uri uri, ComponentIndex index) throws IOException {
        job.phase = OfflineBundleStore.Phase.COPYING; job.error = ""; job.bytes = 0; job.totalBytes = 0; save();
        File snapshot = store.snapshot(job.id); long limit = OfflineBundleManifest.maxArchiveBytes(index);
        java.security.MessageDigest digest = OfflineBundleArchive.sha256();
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(snapshot)) {
            if (input == null) throw new IOException("offline_document_unreadable");
            byte[] buffer = new byte[128 * 1024]; int count;
            while ((count = input.read(buffer)) != -1) {
                check(); if (count > limit - job.bytes) throw new IOException("offline_archive_limit");
                OfflineBundleArchive.space(store.work(job.id), count);
                output.write(buffer, 0, count); digest.update(buffer, 0, count); job.bytes += count; progress();
            }
            output.getFD().sync();
        }
        job.sha256 = OfflineBundleArchive.hex(digest.digest()); save();
    }

    private void install(OfflineBundleManifest manifest) throws Exception {
        OfflineBundleLease lease = mutationLease();
        try (OfflineBundleLease ignored = lease) {
            job.phase = OfflineBundleStore.Phase.INSTALLING; job.completed = 0; save();
            ComponentStoragePaths paths = new ComponentStoragePaths(context.getFilesDir());
            FileComponentTaskRepository repository = new FileComponentTaskRepository(paths.getTasksDirectory());
            ComponentInstaller installer = installer();
            installer.cleanupLocalBatch(job.id);
            ComponentDeliveryCoordinator local = new ComponentDeliveryCoordinator(repository, null, installer, null);
            installItems(manifest, local, installer, repository);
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
        synchronized (RuntimeEditingStop.LOCK) {
            return com.termux.ui.wine.recovery.GameAssetMutationLock.call(() -> {
                try {
                    RuntimeInstallationGate.requireComponentSlot(context.getFilesDir(), job.id);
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

    private void installItems(OfflineBundleManifest manifest, ComponentDeliveryCoordinator local, ComponentInstaller installer,
            FileComponentTaskRepository repository) throws IOException {
        for (ComponentDescriptor descriptor : manifest.components) {
            check(); job.component = descriptor.getId(); save();
            InstalledComponent current = installer.findActive(descriptor.getId()).orElse(null);
            String fingerprint = job.fingerprints.get(descriptor.getId());
            boolean matches = false;
            if (current != null && current.getVersion() == descriptor.getVersion() && current.getSha256().equals(descriptor.getSha256()) && fingerprint != null) {
                try { matches = fingerprint.equals(OfflinePayloads.fingerprint(current.getDirectory(), this::check)); }
                catch (IOException e) { check(); }
            }
            File archive = new File(store.payloads(job.id), descriptor.getId() + ".archive");
            if (!matches) {
                OfflineBundleArchive.space(store.work(job.id), headroom(descriptor));
                String child = "offline." + job.id + "." + UUID.randomUUID();
                local.enqueue(descriptor, child);
                java.util.concurrent.atomic.AtomicReference<IOException> controlFailure = new java.util.concurrent.atomic.AtomicReference<>();
                try {
                    current = local.executeLocal(child, archive, () -> {
                        try { check(); OfflineBundleArchive.space(store.work(job.id), 0); return DownloadControl.Decision.CONTINUE; }
                        catch (IOException e) { controlFailure.set(e); return DownloadControl.Decision.CANCEL; }
                    }, task -> {
                        try { progress(); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                    });
                    fingerprint = OfflinePayloads.fingerprint(current.getDirectory(), this::check);
                    job.fingerprints.put(descriptor.getId(), fingerprint);
                } catch (IOException e) {
                    if (!cancelled()) retireChild(repository, child);
                    if (controlFailure.get() != null) throw controlFailure.get();
                    throw e;
                }
            }
            job.completed++; save(); Files.deleteIfExists(archive.toPath());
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
