package com.termux.ui.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.util.Log;

import androidx.annotation.Nullable;

import com.termux.ui.R;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.api.ComponentTasks;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.RuntimeComponentActivation;
import com.termux.ui.api.RuntimeSetupRequest;
import com.termux.ui.components.ComponentDownloader;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.DefaultHttpConnectionFactory;
import com.termux.ui.components.delivery.ComponentDeliveryCoordinator;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.components.install.ComponentInstallException;
import com.termux.ui.components.install.ComponentInstallationReader;
import com.termux.ui.components.install.ComponentInstaller;
import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.data.ComponentTaskRepository;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Foreground owner for persistent component download, verification and installation work. */
public final class ComponentTaskForegroundService extends Service {

    private static final String TAG = "GamesComponentTask";
    private static final String CHANNEL_ID = "games_component_delivery";
    private static final int NOTIFICATION_ID = 23091;
    private static final String INDEX_ASSET = "termux-app-packages/index-v1.json";
    private static final long TERMUX_GLIBC_INSTALL_TIMEOUT_MS = 30L * 60L * 1000L;
    private static final long TERMUX_GLIBC_INSTALL_POLL_MS = 250L;
    /**
     * Runtime packages are built for the Termux GLIBC prefix and ship symbolic links that point
     * there absolutely; those links only resolve once the package is activated into that prefix.
     * Targets outside this root stay rejected.
     */
    private static final String RUNTIME_LINK_ROOT = "/data/data/com.termux/files/usr/";

    private final AtomicInteger pendingCommands = new AtomicInteger();
    private final Set<String> runningTasks = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, String> consoleSnapshots = new ConcurrentHashMap<>();
    private final Object controlRegistrationLock = new Object();

    private ExecutorService executor;
    private Handler mainHandler;
    private volatile ComponentDeliveryCoordinator coordinator;
    private ComponentIndex componentIndex;
    private volatile int latestStartId;

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "GamesComponentDelivery");
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildPreparingNotification());
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null && com.termux.ui.api.OfflineComponentBundles.handles(intent.getAction())) {
            latestStartId = startId;
            String id = intent.getStringExtra(com.termux.ui.api.OfflineComponentBundles.ID);
            String action = intent.getAction();
            if (id == null || !id.matches("[a-f0-9-]{36}")) { stopSelf(startId); return START_NOT_STICKY; }
            if (com.termux.ui.api.OfflineComponentBundles.CANCEL.equals(action) &&
                    com.termux.ui.components.offline.OfflineBundleRunner.active(id)) {
                com.termux.ui.components.offline.OfflineBundleRunner.cancel(id);
            } else if (com.termux.ui.components.offline.OfflineBundleRunner.accept(getFilesDir(), id,
                    com.termux.ui.api.OfflineComponentBundles.PREPARE.equals(action))) {
                String sourcePath = intent.getStringExtra(com.termux.ui.api.OfflineComponentBundles.SOURCE);
                File source = sourcePath == null ? null : new File(sourcePath);
                java.util.ArrayList<String> selection = intent.getStringArrayListExtra(com.termux.ui.api.OfflineComponentBundles.SELECTED);
                submit(() -> new com.termux.ui.components.offline.OfflineBundleRunner(this, this::publishOffline).execute(id, source,
                    com.termux.ui.api.OfflineComponentBundles.INSTALL.equals(action),
                    com.termux.ui.api.OfflineComponentBundles.CLEAR.equals(action) || com.termux.ui.api.OfflineComponentBundles.CANCEL.equals(action), selection));
            }
            return START_NOT_STICKY;
        }
        if (com.termux.ui.platform.ExternalStorageAccess.deferServiceIfNeeded(this, intent)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        latestStartId = startId;
        // A new command can reach this instance after its previous idle transition.
        startForeground(NOTIFICATION_ID, buildPreparingNotification());
        if (intent == null || intent.getAction() == null) {
            submit(this::recoverTasks);
            return START_STICKY;
        }

        String action = intent.getAction();
        String taskId = intent.getStringExtra(ComponentTasks.EXTRA_TASK_ID);
        String componentId = intent.getStringExtra(ComponentTasks.EXTRA_COMPONENT_ID);
        com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", action, taskId, "requested", "componentId=" + componentId, null);
        ResultReceiver receiver = intent.getParcelableExtra(ComponentTasks.EXTRA_COMMAND_RECEIVER);
        if (ComponentTasks.ACTION_PAUSE.equals(action) && taskId != null) {
            synchronized (controlRegistrationLock) {
                ComponentDeliveryCoordinator current = coordinator;
                if (current != null && runningTasks.contains(taskId)) {
                    current.signalPause(taskId);
                }
            }
        } else if (ComponentTasks.ACTION_CANCEL.equals(action) && taskId != null) {
            synchronized (controlRegistrationLock) {
                ComponentDeliveryCoordinator current = coordinator;
                if (current != null && runningTasks.contains(taskId)) {
                    current.signalCancel(taskId);
                }
            }
        }
        if (ComponentTasks.ACTION_UNINSTALL.equals(action) || ComponentTasks.ACTION_REINSTALL.equals(action)) {
            // Signal the running serial worker before queuing the mutation behind it.
            synchronized (controlRegistrationLock) {
                ComponentDeliveryCoordinator current = coordinator;
                if (current != null) for (String running : runningTasks) {
                    try {
                        ComponentTask task = current.find(running).orElse(null);
                        if (task != null && (task.getPackageName().equals(componentId) ||
                            (ComponentTasks.ACTION_UNINSTALL.equals(action) &&
                                com.termux.ui.components.install.WineComponentCleanup.isWine(componentId) &&
                                com.termux.ui.components.install.WineComponentCleanup.componentIds(componentId)
                                    .contains(task.getPackageName())))) current.signalCancel(running);
                    } catch (IOException error) { Log.w(TAG, "Unable to signal component cancellation", error); }
                }
            }
        }
        submit(() -> handleCommand(action, taskId, componentId, receiver));
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        com.termux.ui.components.offline.OfflineBundleRunner.cancelAll();
        ComponentDeliveryCoordinator current = coordinator;
        if (current != null) current.pauseAllRunning();
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    private void handleCommand(String action, String taskId, String componentId,
                               @Nullable ResultReceiver receiver) {
        try {
            if (ComponentDeliveryCoordinator.isLocalTask(taskId)) throw new IOException("offline_retry_from_bundle_page");
            ComponentDeliveryCoordinator current = requireCoordinator();
            if (ComponentTasks.ACTION_UNINSTALL.equals(action)) {
                uninstallComponent(current, componentId, taskId);
                if (receiver != null) receiver.send(0, null);
            } else if (ComponentTasks.ACTION_INSTALL.equals(action) || ComponentTasks.ACTION_REINSTALL.equals(action)) {
                ComponentDescriptor descriptor = requiredDescriptor(componentId);
                if (!isTermuxGlibcRuntime(descriptor)) com.termux.ui.components.install.ComponentMaintenance.requireManageable(componentId);
                ComponentTaskConsoleLog.clearCommandFailure(getFilesDir(), taskId);
                boolean reinstall = ComponentTasks.ACTION_REINSTALL.equals(action);
                if (reinstall) {
                    cancelComponentTasks(current, componentId);
                }
                if (reinstall) {
                    com.termux.ui.components.install.ComponentReinstallTransaction.requireCleanupTarget(getFilesDir(), componentId);
                    RuntimeInstallationGate.requireWineUninstallSlot(getFilesDir(), taskId);
                } else RuntimeInstallationGate.requireComponentSlot(getFilesDir(), taskId);
                if (!reinstall && componentAvailable(descriptor)) {
                    // An explicit ordinary install cannot replace an existing installation.
                    current.enqueue(descriptor, taskId);
                    try {
                        InstalledComponent local = new ComponentInstallationReader(new ComponentStoragePaths(getFilesDir())
                            .getInstallDirectory()).read(componentId).getActive().orElse(null);
                        if (local != null && descriptor.supportsBackend(GameRuntimeBackendType.GLIBC_TERMUX_BOX)
                            && !LocalGames.requireHost(this).isRuntimeComponentAvailable(componentId,
                                local.getVersion(), local.getSha256())) {
                            activateRuntimeComponent(descriptor, local.getDirectory());
                            if (!LocalGames.requireHost(this).isRuntimeComponentAvailable(componentId,
                                    local.getVersion(), local.getSha256()))
                                throw new IOException("runtime_activation_failed:" + componentId);
                        }
                        current.transitionHostManagedTask(taskId, ComponentTaskState.INSTALLED, "", "", this::publishTask);
                    } catch (Exception failure) {
                        // A failed local activation must not leave a QUEUED task that recovery downloads.
                        current.transitionHostManagedTask(taskId, ComponentTaskState.FAILED,
                            "runtime_activation_failed", stableMessage(failure), this::publishTask);
                        throw failure;
                    }
                } else {
                    if (!isTermuxGlibcRuntime(descriptor)) new com.termux.ui.components.install.ComponentMaintenance(getFilesDir())
                        .clearDownload(componentId, retainedDownloadDirectory());
                    if (reinstall) {
                        File fresh = freshFile(taskId);
                        if (!fresh.getParentFile().isDirectory() && !fresh.getParentFile().mkdirs()) throw new IOException("component_operation_record_failed");
                        if (!fresh.createNewFile() && !fresh.isFile()) throw new IOException("component_operation_record_failed");
                    }
                    current.enqueue(descriptor, taskId);
                    executeTask(taskId);
                }
            } else if (ComponentTasks.ACTION_ENQUEUE.equals(action)) {

                ComponentTaskConsoleLog.clearCommandFailure(getFilesDir(), taskId);
                RuntimeInstallationGate.requireComponentSlot(getFilesDir(), requiredIdentifier(taskId, "taskId"));
                ComponentDescriptor descriptor = requiredDescriptor(componentId);
                current.enqueue(descriptor, requiredIdentifier(taskId, "taskId"));
                ComponentTaskConsoleLog.append(getFilesDir(), taskId,
                    "Queued component " + descriptor.getDisplayName());
                if (isTermuxGlibcRuntime(descriptor)) {
                    ComponentTaskConsoleLog.append(getFilesDir(), taskId,
                        "Starting Termux package installation: glibc-repo, glibc, glibc-runner, python, 7zip and graphics libraries.");
                } else {
                    ComponentTaskConsoleLog.append(getFilesDir(), taskId,
                        "GET " + descriptor.getUrl() + " · expected " + descriptor.getSize() +
                            " bytes · sha256 " + descriptor.getSha256());
                }
                executeTask(taskId);
            } else if (ComponentTasks.ACTION_PAUSE.equals(action)) {
                current.requestPause(requiredIdentifier(taskId, "taskId"), this::publishTask);
            } else if (ComponentTasks.ACTION_CANCEL.equals(action)) {
                current.requestCancel(requiredIdentifier(taskId, "taskId"), this::publishTask);
            } else if (ComponentTasks.ACTION_RESUME.equals(action) ||
                ComponentTasks.ACTION_RETRY.equals(action)) {
                String requiredTaskId = requiredIdentifier(taskId, "taskId");
                ComponentTaskConsoleLog.clearCommandFailure(getFilesDir(), requiredTaskId);
                RuntimeInstallationGate.requireComponentSlot(getFilesDir(), requiredTaskId);
                current.prepareResume(requiredTaskId, this::publishTask);
                ComponentTaskConsoleLog.append(getFilesDir(), requiredTaskId,
                    ComponentTasks.ACTION_RETRY.equals(action) ? "Retry requested" : "Resume requested");
                if (receiver != null) receiver.send(0, null);
                receiver = null;
                executeTask(requiredTaskId);
            } else if (ComponentTasks.ACTION_ROLLBACK.equals(action)) {
                RuntimeInstallationGate.requireComponentSlot(getFilesDir(), null);
                InstalledComponent component = current.rollback(
                    requiredIdentifier(componentId, "componentId"));
                publishMessage(getString(R.string.local_games_component_rollback_complete,
                    component.getPackageName(), component.getVersion()));
            } else if (ComponentTasks.ACTION_ACTIVATE.equals(action)) {
                RuntimeInstallationGate.requireComponentSlot(getFilesDir(), taskId);
                activateInstalledComponent(requiredIdentifier(componentId, "componentId"));
                if (receiver != null) receiver.send(0, null);
            } else if (ComponentTasks.ACTION_RECONCILE.equals(action)) {
                recoverTasks();
            } else {
                throw new IOException("Unsupported component task command");
            }
        } catch (Exception error) {
            com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", action, taskId, "failed", "componentId=" + componentId, error);
            if (receiver != null) {
                Bundle result = new Bundle();
                result.putString(ComponentTasks.EXTRA_COMMAND_ERROR, stableMessage(error));
                receiver.send(1, result);
            }
            if (taskId != null && taskId.matches("[A-Za-z0-9._-]+") &&
                (ComponentTasks.ACTION_ENQUEUE.equals(action) || ComponentTasks.ACTION_INSTALL.equals(action) ||
                    ComponentTasks.ACTION_REINSTALL.equals(action) || ComponentTasks.ACTION_RETRY.equals(action) ||
                    ComponentTasks.ACTION_RESUME.equals(action))) {
                ComponentTaskConsoleLog.commandFailed(getFilesDir(), taskId, stableMessage(error));
            }
            publishFailure(error);
        }
    }

    private File freshFile(String taskId) throws IOException {
        requiredIdentifier(taskId, "taskId");
        return new File(new ComponentStoragePaths(getFilesDir()).getTasksDirectory(), taskId + ".fresh");
    }

    private boolean componentAvailable(ComponentDescriptor descriptor) throws IOException {
        InstalledComponent active = new ComponentInstallationReader(new ComponentStoragePaths(getFilesDir())
            .getInstallDirectory()).read(descriptor.getId()).getActive().orElse(null);
        if (isTermuxGlibcRuntime(descriptor))
            return LocalGames.requireHost(this).isRuntimeComponentAvailable(descriptor.getId());
        return com.termux.ui.components.install.ComponentInstallationStatus.isInstalled(descriptor, active);
    }

    private void cancelComponentTasks(ComponentDeliveryCoordinator current, String componentId) throws IOException {
        cancelComponentTasks(current, componentId, null);
    }
    private void cancelComponentTasks(ComponentDeliveryCoordinator current, String componentId, String selfTaskId) throws IOException {
        for (ComponentTask task : new FileComponentTaskRepository(new ComponentStoragePaths(getFilesDir()).getTasksDirectory()).list()) {
            if (task.getPackageName().equals(componentId) && !task.getTaskId().equals(selfTaskId) && !task.getState().isTerminal()) {
                current.requestCancel(task.getTaskId(), this::publishTask);
            }
        }
    }

    private void uninstallComponent(ComponentDeliveryCoordinator current, String componentId, String taskId) throws Exception {
        com.termux.ui.components.install.ComponentMaintenance.requireManageable(componentId);
        File downloads = retainedDownloadDirectory();
        com.termux.ui.components.install.ComponentMaintenance maintenance =
            new com.termux.ui.components.install.ComponentMaintenance(getFilesDir(), downloads);
        boolean wine = com.termux.ui.components.install.WineComponentCleanup.isWine(componentId);
        synchronized (com.termux.ui.wine.runtime.RuntimeEditingStop.LOCK) {
            com.termux.ui.components.offline.OfflineBundleLease.requireAvailable(getFilesDir());
            if (wine) {
                for (String related : com.termux.ui.components.install.WineComponentCleanup.componentIds(componentId))
                    cancelComponentTasks(current, related, taskId);
                RuntimeInstallationGate.requireWineUninstallSlot(getFilesDir(), taskId);
            } else cancelComponentTasks(current, componentId, taskId);
            ComponentMutationStop.stop(getFilesDir(), LocalGames.requireHost(this), componentId);
            if (wine) for (com.termux.ui.domain.CustomComponentInstallTask custom :
                new com.termux.ui.data.FileCustomComponentInstallTaskRepository(new GameStoragePaths(getFilesDir())
                    .getCustomComponentInstallTasksDirectory()).list()) {
                if (!custom.getState().isTerminal()) throw new IOException("runtime_installation_busy");
            }
            if (!wine) { maintenance.uninstall(componentId); return; }
            new com.termux.ui.components.install.WineComponentCleanup(getFilesDir(), componentId).begin();
        }
        // The durable marker blocks publishers. Do not hold the UI admission lock while
        // reclaiming potentially multi-gigabyte C drives on the background serial worker.
        maintenance.uninstall(componentId);
    }

    private void recoverTasks() {
        try {
            ComponentDeliveryCoordinator current = requireCoordinator();
            for (String id : com.termux.ui.components.install.WineComponentCleanup.pendingIds(getFilesDir())) {
                String ownerTask = null;
                for (String candidate : current.recoverableTaskIds()) {
                    ComponentTask task = current.find(candidate).orElse(null);
                    if (task != null && id.equals(task.getPackageName()) && freshFile(candidate).isFile()) {
                        ownerTask = candidate; break;
                    }
                }
                // The owning reinstall continues its durable REMOVING phase. Standalone
                // recovery must not cancel it or mutate a live offline/custom batch.
                if (ownerTask != null) continue;
                boolean customOwner = false;
                for (com.termux.ui.domain.CustomComponentInstallTask custom :
                    new com.termux.ui.data.FileCustomComponentInstallTaskRepository(new GameStoragePaths(getFilesDir())
                        .getCustomComponentInstallTasksDirectory()).list())
                    if (id.equals(custom.getComponentId()) && !custom.getState().isTerminal()) customOwner = true;
                if (customOwner) continue;
                try { uninstallComponent(current, id, null); }
                catch (Exception error) { publishFailure(error); }
            }
            for (String taskId : current.recoverableTaskIds()) executeTask(taskId);
        } catch (Exception error) {
            publishFailure(error);
        }
    }

    private void executeTask(String taskId) {
        ComponentDeliveryCoordinator current;
        synchronized (controlRegistrationLock) {
            if (!runningTasks.add(taskId)) return;
            try {
                current = requireCoordinator();
                if (freshFile(taskId).isFile()) {
                    com.termux.ui.components.install.ComponentReinstallTransaction.requireCleanupTarget(getFilesDir(), current.find(taskId).get().getPackageName());
                    RuntimeInstallationGate.requireWineUninstallSlot(getFilesDir(), taskId);
                } else RuntimeInstallationGate.requireComponentSlot(getFilesDir(), taskId);
                current.prepareExecution(taskId);
            } catch (IOException error) {
                runningTasks.remove(taskId);
                ComponentTaskConsoleLog.commandFailed(getFilesDir(), taskId, stableMessage(error));
                publishFailure(error);
                return;
            } catch (Exception error) {
                runningTasks.remove(taskId);
                ComponentTaskConsoleLog.commandFailed(getFilesDir(), taskId, stableMessage(error));
                publishFailure(error);
                return;
            }
        }
        try {
            ComponentTask task = current.find(taskId).orElseThrow(
                () -> new IOException("component_task_missing"));
            ComponentDescriptor descriptor = requiredDescriptor(task.getPackageName());
            if (isTermuxGlibcRuntime(descriptor)) {
                executeTermuxGlibcRuntimeTask(current, taskId);
            } else {
                ComponentTaskConsoleLog.append(getFilesDir(), taskId,
                    "Starting download, extraction and activation pipeline.");
                if (com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(descriptor.getId()))
                    ensureTurnipExtractionTool(taskId);
                current.execute(taskId, this::publishTask, freshFile(taskId).isFile());
                if (freshFile(taskId).isFile() && current.find(taskId).get().getState() == ComponentTaskState.INSTALLED)
                    new com.termux.ui.components.install.ComponentReinstallTransaction(getFilesDir(), taskId, taskId).discardInput();

            }
        } catch (Exception error) {
            ComponentTaskConsoleLog.append(getFilesDir(), taskId,
                "Task failed: " + stableMessage(error));
            publishExecutionFailure(current, taskId, error);
        } finally {
            synchronized (controlRegistrationLock) {
                runningTasks.remove(taskId);
            }
        }
    }

    /** PRoot must not depend on installing the unrelated GLIBC core just to decode a driver. */
    private void ensureTurnipExtractionTool(String taskId) throws Exception {
        File tool = new File(getFilesDir(), "usr/bin/7z");
        if (tool.canExecute()) return;
        GameStoragePaths paths = new GameStoragePaths(getFilesDir());
        File directory = new File(paths.getRuntimeSetupSpecsDirectory(), "turnip-tools-" + taskId);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("archive_tools_directory_failed");
        File script = new File(directory, "install.sh"), event = new File(directory, "event");
        File spec = new File(directory, "request.conf");
        if (event.exists() && !event.delete()) throw new IOException("archive_tools_event_cleanup_failed");
        File log = ComponentTaskConsoleLog.file(getFilesDir(), taskId);
        String bin = new File(getFilesDir(), "usr/bin").getCanonicalPath();
        writeArchiveToolScript(script, event, log, new File(bin));
        if (!spec.exists() && !spec.createNewFile()) throw new IOException("archive_tools_spec_failed");
        LocalGames.requireHost(this).startTermuxPackageInstall(new RuntimeSetupRequest(taskId,
            script.getCanonicalPath(), spec.getCanonicalPath(), paths.getRuntimeDirectory().getCanonicalPath(),
            log.getCanonicalPath()));
        if (!"SUCCEEDED".equals(waitForTermuxGlibcEvent(event)) || !tool.canExecute())
            throw new IOException("turnip_extractor_tool_install_failed");
    }

    static void writeArchiveToolScript(File script, File event, File log, File binDirectory) throws IOException {
        String bin = binDirectory.getCanonicalPath();
        try (Writer output = new OutputStreamWriter(new FileOutputStream(script), StandardCharsets.UTF_8)) {
            output.write("#!/bin/sh\nunset LD_PRELOAD\nexport PATH=" + shellValue(bin + ":/system/bin") + "\n");
            output.write("if DEBIAN_FRONTEND=noninteractive " + shellValue(bin + "/pkg") +
                " install -y --no-remove -o Dpkg::Use-Pty=0 -o Dpkg::Options::=--force-confdef" +
                " -o Dpkg::Options::=--force-confold 7zip >> " + shellValue(log.getCanonicalPath()) + " 2>&1; then\n");
            output.write("printf 'SUCCEEDED\\n' > " + shellValue(event.getCanonicalPath()) +
                "\nelse\nprintf 'FAILED\\n' > " + shellValue(event.getCanonicalPath()) + "\nfi\n");
        }
    }

    /** Runs the official repository install in a real Termux terminal and mirrors its output. */
    private void executeTermuxGlibcRuntimeTask(ComponentDeliveryCoordinator current, String taskId)
        throws Exception {
        try {
            ComponentTask task = current.find(taskId).orElseThrow(
                () -> new IOException("component_task_missing"));
            if (task.getState() == ComponentTaskState.INSTALLED) return;

            current.transitionHostManagedTask(taskId, ComponentTaskState.INSTALLING, "", "",
                this::publishTask);
            GameStoragePaths paths = new GameStoragePaths(getFilesDir());
            File script = new LaunchScriptInstaller(this, paths).installTermuxGlibcRuntime();
            if (freshFile(taskId).isFile()) hostStopGlibc();
            File specification = new File(paths.getRuntimeSetupSpecsDirectory(),
                "termux-glibc-" + taskId + ".conf");
            File event = new File(paths.getRuntimeSetupEventsDirectory(),
                "termux-glibc-" + taskId + ".event");
            if (event.exists() && !event.delete()) throw new IOException("glibc_event_cleanup_failed");
            writeTermuxGlibcSpecification(specification, taskId,
                ComponentTaskConsoleLog.file(getFilesDir(), taskId), event);
            if (freshFile(taskId).isFile()) try (FileOutputStream output = new FileOutputStream(specification, true)) {
                output.write(("TERMUX_GLIBC_REINSTALL=1\nTERMUX_GLIBC_REINSTALL_STATE=" +
                    shellValue(new File(new ComponentStoragePaths(getFilesDir()).getTasksDirectory(), taskId + ".removed").getCanonicalPath()) + "\n").getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }

            LocalGamesHost host = LocalGames.requireHost(this);
            host.startTermuxPackageInstall(new RuntimeSetupRequest(taskId,
                script.getCanonicalPath(), specification.getCanonicalPath(),
                paths.getRuntimeDirectory().getCanonicalPath(),
                ComponentTaskConsoleLog.file(getFilesDir(), taskId).getCanonicalPath()));
            String eventState = waitForTermuxGlibcEvent(event);
            if ("SUCCEEDED".equals(eventState) && host.isRuntimeComponentAvailable(
                GlibcTermuxBoxBackend.TERMUX_GLIBC_ID)) {
                current.transitionHostManagedTask(taskId, ComponentTaskState.INSTALLED, "", "",
                    this::publishTask);
                return;
            }
            throw new IOException("SUCCEEDED".equals(eventState)
                ? "glibc_runtime_verification_failed" : "glibc_package_install_failed");
        } catch (Exception error) {
            String message = stableMessage(error);
            current.transitionHostManagedTask(taskId, ComponentTaskState.FAILED, message, message,
                this::publishTask);
            throw error;
        }
    }

    private String waitForTermuxGlibcEvent(File event) throws IOException {
        long deadline = System.currentTimeMillis() + TERMUX_GLIBC_INSTALL_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            String state = readFirstLine(event);
            if ("SUCCEEDED".equals(state) || "FAILED".equals(state)) return state;
            try {
                Thread.sleep(TERMUX_GLIBC_INSTALL_POLL_MS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("glibc_package_install_interrupted", error);
            }
        }
        throw new IOException("glibc_package_install_timeout");
    }

    private void hostStopGlibc() throws IOException {
        try { LocalGames.requireHost(this).forceStopRuntimeProcesses(Collections.singletonList(new File(getFilesDir(), "usr/glibc").getCanonicalPath())); }
            catch (com.termux.ui.api.LaunchHostException e) { throw new IOException("glibc_stop_failed", e); }
    }

    private static void writeTermuxGlibcSpecification(File file, String taskId, File log,
                                                       File event) throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("glibc_spec_directory_failed");
        }
        try (Writer output = new OutputStreamWriter(new FileOutputStream(file, false),
            StandardCharsets.UTF_8)) {
            output.write("TERMUX_GLIBC_TASK_ID=" + shellValue(taskId) + "\n");
            output.write("TERMUX_GLIBC_LOG_FILE=" + shellValue(log.getCanonicalPath()) + "\n");
            output.write("TERMUX_GLIBC_EVENT_FILE=" + shellValue(event.getCanonicalPath()) + "\n");
        }
    }

    private static String readFirstLine(File file) throws IOException {
        if (!file.isFile()) return "";
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String value = reader.readLine();
            return value == null ? "" : value.trim();
        }
    }

    private static String shellValue(String value) {
        return "'" + value.replace("'", "'\\\"'\\\"'") + "'";
    }

    private static boolean isTermuxGlibcRuntime(ComponentDescriptor descriptor) {
        return descriptor != null && GlibcTermuxBoxBackend.TERMUX_GLIBC_ID
            .equals(descriptor.getId());
    }

    private synchronized ComponentDeliveryCoordinator requireCoordinator() throws IOException {
        if (coordinator != null) return coordinator;
        File retainedDownloads = retainedDownloadDirectory();
        ComponentStoragePaths paths = new ComponentStoragePaths(getFilesDir(), retainedDownloads);
        ComponentTaskRepository repository = new FileComponentTaskRepository(
            paths.getTasksDirectory());
        ComponentDownloader downloader = new ComponentDownloader(repository,
            paths.getDownloadsDirectory(),
            new DefaultHttpConnectionFactory());
        ComponentInstaller installer = new ComponentInstaller(repository,
            paths.getInstallDirectory(),
            new AndroidArchiveFileOperations(),
            Collections.singletonList(RUNTIME_LINK_ROOT));
        try (InputStream input = getAssets().open(INDEX_ASSET)) {
            componentIndex = new ComponentIndexParser().parse(input);
        }
        installer.setOpenGLToolsDirectory(new File(getFilesDir(), "usr/bin"));
        installer.setReplacement(new ComponentInstaller.Replacement() {
            public File beforeInstall(ComponentTask task, File archive, com.termux.ui.components.DownloadControl control) throws IOException {
                if (!freshFile(task.getTaskId()).isFile()) return archive;
                ComponentTaskConsoleLog.append(getFilesDir(), task.getTaskId(), "Preparing verified input, then uninstalling " + task.getPackageName());
                File input = new com.termux.ui.components.install.ComponentReinstallTransaction(getFilesDir(), task.getTaskId(), task.getTaskId())
                    .prepare(task.getPackageName(), task.getExpectedSize(), task.getSha256(), archive,
                        () -> { if (control.currentDecision() != com.termux.ui.components.DownloadControl.Decision.CONTINUE) throw new IOException("component_operation_interrupted"); },
                        () -> {
                            try { uninstallComponent(coordinator, task.getPackageName(), task.getTaskId()); }
                            catch (IOException e) { throw e; }
                            catch (Exception e) { throw new IOException("component_uninstall_failed", e); }
                        });
                ComponentTaskConsoleLog.append(getFilesDir(), task.getTaskId(), "Uninstall complete; installing " + task.getPackageName());
                return input;
            }
            public void installed(ComponentTask task, File directory) throws IOException {
                if (freshFile(task.getTaskId()).isFile())
                    new com.termux.ui.components.install.ComponentReinstallTransaction(getFilesDir(), task.getTaskId(), task.getTaskId()).installed(directory);
            }
            public void failed(ComponentTask task) throws IOException {
                if (freshFile(task.getTaskId()).isFile())
                    new com.termux.ui.components.install.ComponentReinstallTransaction(getFilesDir(), task.getTaskId(), task.getTaskId())
                        .installationFailed(() -> new com.termux.ui.components.install.ComponentMaintenance(getFilesDir(), retainedDownloadDirectory()).uninstall(task.getPackageName()));
            }
        });
        installer.setRuntimeComponentActivator(new com.termux.ui.components.install.RuntimeComponentActivator() {
            @Override public void beforeReplace(ComponentTask task) throws IOException {
                try { com.termux.ui.components.install.ComponentMaintenance.requireManageable(task.getPackageName()); }
                catch (IOException privateSource) { return; }
                ComponentMutationStop.stop(getFilesDir(), LocalGames.requireHost(ComponentTaskForegroundService.this), task.getPackageName());
            }
            @Override public void activate(ComponentTask task, File directory) throws IOException {
                activateRuntimeComponent(task, directory);
            }
            @Override public void restore(ComponentTask task, InstalledComponent previous) throws IOException {
                if (previous == null) new com.termux.ui.components.install.ComponentMaintenance(getFilesDir())
                    .removeOpenGLPublication(task.getPackageName());
                else {
                    ComponentDescriptor descriptor = requiredDescriptor(previous.getPackageName());
                    boolean restored = LocalGames.requireHost(ComponentTaskForegroundService.this).activateRuntimeComponent(
                        new RuntimeComponentActivation(previous.getPackageName(), previous.getVersion(), descriptor.getCategory(),
                            descriptor.getUrl(), descriptor.getSize(), previous.getSha256(), previous.getDirectory()));
                    if (!restored) throw new IOException("opengl_publication_restore_failed");
                }
            }
        });
        installer.setInstallationPublisher((task, directory) -> {
            if (freshFile(task.getTaskId()).isFile() &&
                requiredDescriptor(task.getPackageName()).supportsBackend(GameRuntimeBackendType.ROOTFS_PROOT)) {
                synchronized (com.termux.ui.wine.runtime.RuntimeEditingStop.LOCK) {
                    new com.termux.ui.components.install.ComponentMaintenance(getFilesDir()).refreshProotBindings(task.getPackageName());
                }
            }
        });
        coordinator = new ComponentDeliveryCoordinator(repository, downloader, installer,
            paths.getDownloadsDirectory());
        return coordinator;
    }

    private File retainedDownloadDirectory() throws IOException {
        return com.termux.ui.platform.ExternalStoragePaths.requireWritable(this,
            com.termux.ui.platform.ExternalStoragePaths.components());
    }

    /**
     * Publishes a GLIBC runtime component into the host prefix the launch scripts read.
     * Components for other backends stay private to this module and are skipped.
     */
    private void activateRuntimeComponent(ComponentTask task, File preparedDirectory)
        throws IOException {
        ComponentDescriptor descriptor = requiredDescriptor(task.getPackageName());
        synchronized (com.termux.ui.wine.runtime.RuntimeEditingStop.LOCK) {
            if (freshFile(task.getTaskId()).isFile()) {
                ComponentMutationStop.stop(getFilesDir(), LocalGames.requireHost(this), descriptor.getId());
                if (com.termux.ui.components.install.ComponentMaintenance.variantArchive(descriptor.getId()) != null) {
                    new com.termux.ui.components.install.ComponentMaintenance(getFilesDir()).clearExpandedVariant(descriptor.getId());
                }

            }
            activateRuntimeComponent(descriptor, preparedDirectory);
        }
    }

    private void activateInstalledComponent(String componentId) throws IOException {
        ComponentDescriptor descriptor = requiredDescriptor(componentId);
        ComponentStoragePaths paths = new ComponentStoragePaths(getFilesDir());
        InstalledComponent active = new ComponentInstallationReader(paths.getInstallDirectory())
            .read(componentId).getActive().orElseThrow(
                () -> new ComponentInstallException("runtime_activation_source_missing",
                    "No local component is available for activation"));
        activateRuntimeComponent(descriptor, active.getDirectory());
        publishMessage(getString(R.string.local_games_component_activation_complete,
            descriptor.getDisplayName()));
    }

    private void activateRuntimeComponent(ComponentDescriptor descriptor,
                                          File preparedDirectory) throws IOException {
        if (com.termux.ui.wine.runtime.NativePrebuiltPrefixes.isComponentId(descriptor.getId())) return;
        if (!descriptor.supportsBackend(GameRuntimeBackendType.GLIBC_TERMUX_BOX)) return;
        LocalGamesHost host = LocalGames.requireHost(this);
        boolean activated = host.activateRuntimeComponent(new RuntimeComponentActivation(
            descriptor.getId(), descriptor.getVersion(), descriptor.getCategory(),
            descriptor.getUrl(), descriptor.getSize(), descriptor.getSha256(),
            preparedDirectory));
        if (!activated) {
            throw new ComponentInstallException("runtime_activation_failed",
                "Component was not published into the launcher runtime");
        }
    }

    private ComponentDescriptor requiredDescriptor(String componentId) throws IOException {
        String id = requiredIdentifier(componentId, "componentId");
        if (GlibcTermuxBoxBackend.TERMUX_GLIBC_ID.equals(id)) {
            return GlibcTermuxBoxBackend.termuxGlibcDescriptor();
        }
        return componentIndex.find(id).orElseThrow(
            () -> new IOException("Component is absent from bundled index: " + id));
    }

    private void submit(WorkerCommand command) {
        pendingCommands.incrementAndGet();
        executor.execute(() -> {
            try {
                command.run();
            } finally {
                if (pendingCommands.decrementAndGet() == 0 && runningTasks.isEmpty()) {
                    mainHandler.post(this::stopIfIdle);
                }
            }
        });
    }

    private void stopIfIdle() {
        if (pendingCommands.get() != 0 || !runningTasks.isEmpty()) return;
        // An AMS start queued ahead of onStartCommand must keep its foreground lease.
        if (stopSelfResult(latestStartId)) stopForeground(false);
    }

    private void publishTask(ComponentTask task) {
        String line = ComponentTaskConsoleLog.stateLine(task);
        if (!line.equals(consoleSnapshots.put(task.getTaskId(), line))) {
            ComponentTaskConsoleLog.append(getFilesDir(), task.getTaskId(), line);
        }
        NotificationManager manager = (NotificationManager)
            getSystemService(Context.NOTIFICATION_SERVICE);
        manager.notify(NOTIFICATION_ID, buildTaskNotification(task));
    }

    private void publishMessage(String message) {
        NotificationManager manager = (NotificationManager)
            getSystemService(Context.NOTIFICATION_SERVICE);
        manager.notify(NOTIFICATION_ID, baseBuilder()
            .setContentText(message)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .build());
    }

    private void publishFailure(Exception error) {
        Log.e(TAG, "Component delivery command failed", error);
        com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "command", "", "failed", "", error);
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) message = error.getClass().getSimpleName();
        publishMessage(getString(R.string.local_games_component_task_failed, message));
    }

    private static String stableMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
            ? error.getClass().getSimpleName() : message;
    }

    private void publishExecutionFailure(ComponentDeliveryCoordinator current, String taskId,
                                         Exception error) {
        Log.e(TAG, "Component execution failed: " + taskId, error);
        try {
            ComponentTask task = current.find(taskId).orElse(null);
            if (task != null) {
                publishTask(task);
                return;
            }
        } catch (IOException persistenceError) {
            error.addSuppressed(persistenceError);
        }
        publishFailure(error);
    }

    private Notification buildPreparingNotification() {
        return baseBuilder()
            .setContentText(getString(R.string.local_games_component_preparing))
            .setProgress(0, 0, true)
            .build();
    }

    private void publishOffline(com.termux.ui.components.offline.OfflineBundleStore.Job job) {
        boolean busy = job.busy();
        com.termux.ui.components.offline.OfflineBundleStore.Item item = job.items.get(job.component);
        String detail = job.cleanup == com.termux.ui.components.offline.OfflineBundleStore.Cleanup.RUNNING
            ? getString(R.string.offline_components_cleaning)
            : job.cleanup == com.termux.ui.components.offline.OfflineBundleStore.Cleanup.FAILED
            ? getString(R.string.offline_components_cleanup_failed)
            : item == null ? getString(com.termux.ui.activity.OfflineComponentsPage.phaseLabel(job.phase))
            : item.name + " · " + getString(com.termux.ui.activity.OfflineComponentsPage.itemLabel(item.phase));
        Notification.Builder builder = baseBuilder().setContentTitle(getString(R.string.offline_components_title))
            .setContentText(getString(R.string.offline_components_progress, job.completed, job.total) + " · " + detail)
            .setOngoing(busy).setProgress(job.total, job.completed, busy &&
                (job.total == 0 || job.cleanup == com.termux.ui.components.offline.OfflineBundleStore.Cleanup.RUNNING));
        if (busy && job.cleanup != com.termux.ui.components.offline.OfflineBundleStore.Cleanup.RUNNING) {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            builder.addAction(new Notification.Action.Builder(R.drawable.local_games_ic_component, getString(android.R.string.cancel),
                PendingIntent.getService(this, job.id.hashCode(), com.termux.ui.api.OfflineComponentBundles.intent(this,
                    com.termux.ui.api.OfflineComponentBundles.CANCEL, job.id), flags)).build());
        }
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION_ID, builder.build());
    }

    private Notification buildTaskNotification(ComponentTask task) {
        Notification.Builder builder = baseBuilder()
            .setContentText(getString(R.string.local_games_component_task_status,
                task.getPackageName(), stateLabel(task.getState())));
        if (task.getState() == ComponentTaskState.DOWNLOADING) {
            int progress = (int) Math.min(100,
                task.getDownloadedBytes() * 100L / task.getExpectedSize());
            builder.setProgress(100, progress, false)
                .addAction(commandAction(R.string.local_games_component_pause,
                    ComponentTasks.ACTION_PAUSE, task.getTaskId()))
                .addAction(commandAction(R.string.local_games_component_cancel,
                    ComponentTasks.ACTION_CANCEL, task.getTaskId()));
        } else if (task.getState() == ComponentTaskState.PAUSED ||
            task.getState() == ComponentTaskState.FAILED) {
            builder.setProgress(0, 0, false)
                .addAction(commandAction(R.string.local_games_component_resume,
                    task.getState() == ComponentTaskState.FAILED
                        ? ComponentTasks.ACTION_RETRY : ComponentTasks.ACTION_RESUME,
                    task.getTaskId()))
                .addAction(commandAction(R.string.local_games_component_cancel,
                    ComponentTasks.ACTION_CANCEL, task.getTaskId()));
        } else {
            boolean active = task.getState() == ComponentTaskState.QUEUED ||
                task.getState() == ComponentTaskState.VERIFYING ||
                task.getState() == ComponentTaskState.VERIFIED ||
                task.getState() == ComponentTaskState.INSTALLING;
            builder.setProgress(0, 0, active);
            if (!active) builder.setOngoing(false);
        }
        return builder.build();
    }

    private Notification.Action commandAction(int title, String action, String taskId) {
        Intent intent = ComponentTasks.createCommandIntent(this, action, taskId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pendingIntent = (ComponentTasks.ACTION_RESUME.equals(action) || ComponentTasks.ACTION_RETRY.equals(action))
            ? PendingIntent.getActivity(this, (action + taskId).hashCode(),
                com.termux.ui.platform.ExternalStorageAccess.serviceApprovalIntent(this, intent), flags)
            : PendingIntent.getService(this, (action + taskId).hashCode(), intent, flags);
        return new Notification.Action.Builder(R.drawable.local_games_ic_component,
            getString(title), pendingIntent).build();
    }

    private Notification.Builder baseBuilder() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        Intent contentIntent = new Intent(this, LocalGamesActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return builder
            .setSmallIcon(R.drawable.local_games_ic_component)
            .setContentTitle(getString(R.string.local_games_component_notification_title))
            .setContentIntent(PendingIntent.getActivity(this, 0, contentIntent, flags))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
            getString(R.string.local_games_component_channel),
            NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.local_games_component_channel_description));
        NotificationManager manager = (NotificationManager)
            getSystemService(Context.NOTIFICATION_SERVICE);
        manager.createNotificationChannel(channel);
    }

    private String stateLabel(ComponentTaskState state) {
        switch (state) {
            case QUEUED: return getString(R.string.local_games_component_state_queued);
            case DOWNLOADING: return getString(R.string.local_games_component_state_downloading);
            case PAUSED: return getString(R.string.local_games_component_state_paused);
            case VERIFYING: return getString(R.string.local_games_component_state_verifying);
            case VERIFIED: return getString(R.string.local_games_component_state_verified);
            case INSTALLING: return getString(R.string.local_games_component_state_installing);
            case INSTALLED: return getString(R.string.local_games_component_state_installed);
            case FAILED: return getString(R.string.local_games_component_state_failed);
            case CANCELLED: return getString(R.string.local_games_component_state_cancelled);
            default: throw new IllegalArgumentException("Unknown component task state");
        }
    }

    private static String requiredIdentifier(String value, String name) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9._-]+")) {
            throw new IOException("Invalid " + name);
        }
        return value;
    }

    private interface WorkerCommand {
        void run();
    }
}
