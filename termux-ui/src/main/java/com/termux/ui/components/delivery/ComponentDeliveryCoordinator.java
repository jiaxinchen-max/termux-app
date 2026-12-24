package com.termux.ui.components.delivery;

import com.termux.ui.components.ComponentDownloadResult;
import com.termux.ui.components.ComponentDownloader;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.install.ComponentInstaller;
import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.data.ComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/** Synchronous task coordinator; the Android Service owns its executor. */
public final class ComponentDeliveryCoordinator {

    private final ComponentTaskRepository repository;
    private final ComponentDownloader downloader;
    private final ComponentInstaller installer;
    private final File downloadDirectory;
    private final ConcurrentHashMap<String, AtomicReference<DownloadControl.Decision>> controls =
        new ConcurrentHashMap<>();

    public ComponentDeliveryCoordinator(ComponentTaskRepository repository,
                                        ComponentDownloader downloader,
                                        ComponentInstaller installer,
                                        File downloadDirectory) {
        this.repository = repository;
        this.downloader = downloader;
        this.installer = installer;
        this.downloadDirectory = downloadDirectory;
    }

    public ComponentTask enqueue(ComponentDescriptor descriptor) throws IOException {
        return enqueue(descriptor, UUID.randomUUID().toString());
    }

    public ComponentTask enqueue(ComponentDescriptor descriptor, String taskId) throws IOException {
        ComponentTask task = descriptor.createTask(taskId);
        repository.save(task);
        return task;
    }

    public ComponentTask execute(String taskId, ComponentTaskListener listener) throws IOException {
        return execute(taskId, listener, false);
    }

    public ComponentTask execute(String taskId, ComponentTaskListener listener, boolean fresh) throws IOException {
        if (isLocalTask(taskId)) throw new IOException("offline_retry_from_bundle_page");
        ComponentTask task = requiredTask(taskId);
        if (task.getState() == ComponentTaskState.INSTALLED ||
            task.getState() == ComponentTaskState.CANCELLED) {
            return task;
        }
        AtomicReference<DownloadControl.Decision> control = controls.computeIfAbsent(taskId,
            ignored -> new AtomicReference<>(DownloadControl.Decision.CONTINUE));
        try {
            File artifact;
            if (task.getState() == ComponentTaskState.VERIFIED ||
                task.getState() == ComponentTaskState.INSTALLING) {
                artifact = artifactFile(task);
            } else {
                ComponentDownloadResult result = downloader.download(task, control::get,
                    listener::onTaskUpdated);
                task = result.getTask();
                if (task.getState() == ComponentTaskState.PAUSED ||
                    task.getState() == ComponentTaskState.CANCELLED) {
                    return task;
                }
                artifact = result.getArtifact();
            }
            installer.install(task, artifact, control::get, listener::onTaskUpdated, fresh);
            return requiredTask(taskId);
        } finally {
            controls.remove(taskId, control);
        }
    }

    public static boolean isLocalTask(String id) { return id != null && id.startsWith("offline."); }

    /** No downloader, cache lookup, host activation or network fallback is reachable here. */
    public InstalledComponent executeLocal(String taskId, File archive, DownloadControl control,
            ComponentTaskListener listener) throws IOException {
        if (!isLocalTask(taskId)) throw new IOException("offline_task_required");
        ComponentTask task = requiredTask(taskId);
        if (task.getState() != ComponentTaskState.QUEUED) throw new IOException("offline_new_child_required");
        try {
            transitionHostManagedTask(taskId, ComponentTaskState.VERIFYING, "", "", listener);
            com.termux.ui.components.offline.OfflinePayloads.verify(archive, task.getExpectedSize(), task.getSha256(), () -> {
                if (control.currentDecision() != DownloadControl.Decision.CONTINUE) throw new IOException("offline_cancelled");
            });
            ComponentTask verified = requiredTask(taskId).transition(ComponentTaskState.VERIFIED,
                task.getExpectedSize(), "", "", "", "");
            repository.save(verified);
            notifyListener(listener, verified);
            return installer.installLocal(requiredTask(taskId), archive, control, listener::onTaskUpdated);
        } catch (IOException error) {
            ComponentTask current = requiredTask(taskId);
            if (!current.getState().isTerminal()) transitionHostManagedTask(taskId,
                control.currentDecision() == DownloadControl.Decision.CONTINUE ? ComponentTaskState.FAILED : ComponentTaskState.CANCELLED,
                "offline_local_install_failed", "Local component installation failed", listener);
            throw error;
        }
    }

    public void requestPause(String taskId, ComponentTaskListener listener) throws IOException {
        if (signalPause(taskId)) return;
        transitionIdle(requiredTask(taskId), ComponentTaskState.PAUSED, listener);
    }

    public void requestCancel(String taskId, ComponentTaskListener listener) throws IOException {
        if (signalCancel(taskId)) return;
        transitionIdle(requiredTask(taskId), ComponentTaskState.CANCELLED, listener);
    }

    public boolean signalPause(String taskId) {
        return signal(taskId, DownloadControl.Decision.PAUSE);
    }

    public boolean signalCancel(String taskId) {
        return signal(taskId, DownloadControl.Decision.CANCEL);
    }

    /** Registers control before a Service exposes the task as running. */
    public void prepareExecution(String taskId) {
        controls.computeIfAbsent(taskId,
            ignored -> new AtomicReference<>(DownloadControl.Decision.CONTINUE));
    }

    public void pauseAllRunning() {
        for (AtomicReference<DownloadControl.Decision> control : controls.values()) {
            control.set(DownloadControl.Decision.PAUSE);
        }
    }

    public ComponentTask prepareResume(String taskId, ComponentTaskListener listener)
        throws IOException {
        ComponentTask task = requiredTask(taskId);
        if (task.getState() != ComponentTaskState.PAUSED &&
            task.getState() != ComponentTaskState.FAILED) {
            return task;
        }
        ComponentTask resumed = task.transition(ComponentTaskState.DOWNLOADING,
            task.getDownloadedBytes(), task.getEtag(), task.getLastModified(), "", "");
        repository.save(resumed);
        notifyListener(listener, resumed);
        return resumed;
    }

    public List<String> recoverableTaskIds() throws IOException {
        List<String> result = new ArrayList<>();
        for (ComponentTask task : repository.list()) {
            if (task.getState().shouldRecoverAutomatically() && !isLocalTask(task.getTaskId())) result.add(task.getTaskId());
        }
        return result;
    }

    public Optional<ComponentTask> find(String taskId) throws IOException {
        return repository.find(taskId);
    }

    /** Persists a host-managed package task that has no downloadable archive. */
    public ComponentTask transitionHostManagedTask(String taskId, ComponentTaskState state,
                                                   String errorCode, String errorMessage,
                                                   ComponentTaskListener listener)
        throws IOException {
        ComponentTask task = requiredTask(taskId);
        if (task.getState().isTerminal()) return task;
        ComponentTask updated = task.transition(state,
            state == ComponentTaskState.INSTALLING || state == ComponentTaskState.INSTALLED
                ? task.getExpectedSize() : task.getDownloadedBytes(),
            task.getEtag(), task.getLastModified(), errorCode, errorMessage);
        repository.save(updated);
        notifyListener(listener, updated);
        return updated;
    }

    public InstalledComponent rollback(String packageName) throws IOException {
        return installer.rollback(packageName);
    }

    private void transitionIdle(ComponentTask task, ComponentTaskState state,
                                ComponentTaskListener listener) throws IOException {
        if (task.getState().isTerminal() || task.getState() == state) return;
        ComponentTask updated = task.transition(state, task.getDownloadedBytes(),
            task.getEtag(), task.getLastModified(), "", "");
        repository.save(updated);
        notifyListener(listener, updated);
    }

    private ComponentTask requiredTask(String taskId) throws IOException {
        return repository.find(taskId).orElseThrow(
            () -> new IOException("Component task not found: " + taskId));
    }

    private File artifactFile(ComponentTask task) {
        return new File(downloadDirectory,
            task.getPackageName() + "-" + task.getVersion() + ".archive");
    }

    private boolean signal(String taskId, DownloadControl.Decision decision) {
        AtomicReference<DownloadControl.Decision> control = controls.get(taskId);
        if (control == null) return false;
        control.set(decision);
        return true;
    }

    private static void notifyListener(ComponentTaskListener listener, ComponentTask task) {
        try {
            listener.onTaskUpdated(task);
        } catch (RuntimeException ignored) {
            // Observers cannot change persisted coordinator state.
        }
    }
}
