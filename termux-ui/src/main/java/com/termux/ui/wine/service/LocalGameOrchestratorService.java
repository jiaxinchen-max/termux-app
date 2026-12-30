package com.termux.ui.wine.service;

import com.termux.ui.wine.runtime.RuntimeEditingStop;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;

import com.termux.ui.R;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.api.LaunchRequest;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.service.LaunchScriptInstaller;
import com.termux.ui.wine.activity.GameLaunchActivity;
import com.termux.ui.wine.api.LaunchTasks;
import com.termux.ui.wine.api.PrefixSetupTasks;
import com.termux.ui.wine.api.ResolvedGameDirectory;
import com.termux.ui.wine.api.RuntimeSetupTasks;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FilePrefixSetupTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.FileRuntimeSetupTaskRepository;
import com.termux.ui.wine.data.GameRepository;
import com.termux.ui.wine.data.LaunchSpecCodec;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.LaunchEvent;
import com.termux.ui.wine.domain.LaunchStage;
import com.termux.ui.wine.domain.LaunchTask;
import com.termux.ui.wine.domain.LaunchTaskState;
import com.termux.ui.wine.domain.PrefixSetupTask;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.domain.RuntimeSetupTask;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.runtime.GameContainerFactory;
import com.termux.ui.wine.runtime.GameContainerProfileResolver;
import com.termux.ui.wine.runtime.GameRuntimeBackend;
import com.termux.ui.wine.runtime.GameRuntimeBackendRegistry;
import com.termux.ui.wine.runtime.LaunchEventLogReader;
import com.termux.ui.wine.runtime.LaunchPreflightResult;
import com.termux.ui.wine.runtime.LaunchSpecFactory;
import com.termux.ui.wine.runtime.LaunchTaskStateMachine;
import com.termux.ui.wine.runtime.PreflightIssue;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Persistent owner for launch preparation, Termux runner submission and JSONL reconciliation. */
public final class LocalGameOrchestratorService extends Service {

    private static final String TAG = "GamesLaunchService";
    private static final String CHANNEL_ID = "games_launch_tasks";
    private static final int NOTIFICATION_ID = 23092;
    private static final long HOST_START_GRACE_MS = 30000;
    private static final long HOST_EXIT_GRACE_MS = 2000;
    private static final long PREFIX_PREPARE_TIMEOUT_MS = 45L * 60L * 1000L;

    private final Set<String> preparing = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> submitted = Collections.synchronizedSet(new HashSet<>());
    private ScheduledExecutorService executor;
    private GameStoragePaths paths;
    private FileLaunchTaskRepository tasks;
    private FileGameRepository games;
    private FileRuntimeProfileRepository profiles;
    private FileGameContainerRepository containers;
    private LocalGamesHost host;
    private LaunchEventLogReader eventReader;
    private LaunchTaskStateMachine stateMachine;
    private GameRuntimeBackendRegistry backendRegistry;
    private ComponentStoragePaths componentPaths;

    @Override
    public void onCreate() {
        super.onCreate();
        paths = new GameStoragePaths(getFilesDir());
        tasks = new FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        games = new FileGameRepository(paths.getLibraryDirectory());
        profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        containers = new FileGameContainerRepository(paths.getContainersDirectory());
        host = LocalGames.requireHost(this);
        eventReader = new LaunchEventLogReader();
        stateMachine = new LaunchTaskStateMachine();
        backendRegistry = GameRuntimeBackendRegistry.createDefault();
        componentPaths = new ComponentStoragePaths(getFilesDir());
        executor = Executors.newSingleThreadScheduledExecutor(runnable ->
            new Thread(runnable, "GamesLaunchOrchestrator"));
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification(this, games, null));
        executor.scheduleWithFixedDelay(this::reconcileAll, 0, 500, TimeUnit.MILLISECONDS);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent == null) {
            executor.execute(this::restoreRunningNotification);
            return START_STICKY;
        }
        if (intent.getAction() == null) return START_STICKY;
        String action = intent.getAction();
        String taskId = intent.getStringExtra(LaunchTasks.EXTRA_TASK_ID);
        com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "launch", action, taskId, "requested", "", null);
        executor.execute(() -> {
            try {
                if (LaunchTasks.ACTION_EXECUTE.equals(action)) prepareAndStart(requiredId(taskId));
                else if (LaunchTasks.ACTION_CANCEL.equals(action)) {
                    cancel(requiredId(taskId), intent.getBooleanExtra(LaunchTasks.EXTRA_FORCE, false));
                } else if (LaunchTasks.ACTION_RECONCILE.equals(action)) reconcileAll();
                else if (LaunchTasks.ACTION_DISPLAY_CONNECTION.equals(action)) {
                    updateDisplayConnection(requiredId(taskId),
                        intent.getBooleanExtra(LaunchTasks.EXTRA_DISPLAY_CONNECTED, false));
                } else if (LaunchTasks.ACTION_FIRST_FRAME.equals(action)) {
                    confirmFirstFrame(requiredId(taskId));
                }
            } catch (Exception error) {
                Log.e(TAG, "Launch command failed: " + action, error);
                com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "launch", "launch", taskId, "failed", "", error);
                if (taskId != null) failTask(taskId, stableError(error), true);
            }
        });
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    private void saveTask(LaunchTask task) throws IOException {
        synchronized (RuntimeEditingStop.LOCK) {
            RuntimeEditingStop.requireNotCancelled(getFilesDir(), task.getTaskId());
            tasks.save(task);
        }
    }

    private void prepareAndStart(String taskId) throws Exception {
        RuntimeEditingStop.requireNotCancelled(getFilesDir(), taskId);
        if (submitted.contains(taskId)) return;
        if (!preparing.add(taskId)) return;
        try {
            LaunchTask task = requiredTask(taskId);
            if (task.getState().isTerminal()) return;
            File cancel = cancelFile(taskId);
            if (cancel.isFile()) {
                cancelTask(task, "cancelled");
                return;
            }
            File specFile = specFile(taskId);
            if (task.getState() != LaunchTaskState.QUEUED) return;
            host.prepareLaunchRuntime();
            com.termux.ui.wine.domain.LaunchSpec spec;
            LaunchSpecCodec codec = new LaunchSpecCodec();
            if (!specFile.isFile() || task.getEnvironmentFingerprint().isEmpty()) {
                Game game = games.find(task.getGameId()).orElseThrow(() ->
                    new IOException("game_not_found"));
                RuntimeProfile gameProfile = profiles.find(game.getId()).orElseGet(() ->
                    RuntimeProfilePresets.create(game.getId(), RuntimeProfilePreset.RECOMMENDED,
                        com.termux.ui.wine.runtime.WineDevicePlatform.current()));
                RuntimeProfile profile = resolveContainer(gameProfile);
                String output = com.termux.ui.wine.runtime.WineDisplayPolicy.NATIVE.equals(profile.getResolution())
                    ? new com.termux.ui.wine.data.LaunchWindowGeometry(paths.getLaunchSpecsDirectory()).read(taskId)
                    : com.termux.ui.wine.runtime.WineDisplayPolicy.requireNumeric(profile.getResolution());
                profile = com.termux.ui.wine.runtime.WineDisplayPolicy.forLaunch(profile, output);
                GameRuntimeBackend backend = backendRegistry.require(profile.getRuntimeBackendType());
                if (profile.getRuntimeBackendType() == GameRuntimeBackendType.GLIBC_TERMUX_BOX &&
                    !ensureGlibcPrefix(taskId, game, profile)) {
                    return;
                }
                if (profile.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT &&
                    !ensureRootfsRuntime(taskId, profile)) {
                    return;
                }
                LaunchPreflightResult preflight = new AndroidLaunchPreflight(this)
                    .evaluate(game, profile, host);
                if (!preflight.isReady()) {
                    PreflightIssue issue = preflight.getIssues().get(0);
                    failTask(taskId, preflightError(issue), true);
                    return;
                }
                ResolvedGameDirectory resolved = host.resolveGameDirectory(game.getRootUri());
                if (!resolved.isResolved()) {
                    failTask(taskId, resolved.getErrorCode(), true);
                    return;
                }
                String runtimeRoot = backend.resolveRuntimeRoot(paths, componentPaths, profile);
                spec = new LaunchSpecFactory(paths)
                    .create(taskId, game, profile, resolved.getPath(), backend, runtimeRoot,
                        com.termux.ui.wine.api.LaunchTasks.isDesktopTaskId(taskId));
                codec.write(specFile, spec);
                task = task.withEnvironmentFingerprint(codec.fingerprint(spec),
                    System.currentTimeMillis());
                saveTask(task);
            } else {
                spec = codec.read(specFile);
            }
            GameRuntimeBackend backend = backendRegistry.require(spec.getRuntimeBackendType());
            File script = new LaunchScriptInstaller(this, paths).install(backend);
            task = task.touch(Math.max(task.getUpdatedAt(), System.currentTimeMillis()));
            saveTask(task);
            synchronized (RuntimeEditingStop.LOCK) {
                RuntimeEditingStop.requireNotCancelled(getFilesDir(), taskId);
                com.termux.ui.components.install.WineComponentCleanup.requireAvailable(getFilesDir());
                if (com.termux.ui.wine.api.ActiveWineInstallation.find(getFilesDir(), task.getGameId()) != null)
                    throw new IOException("runtime_installation_busy");
            synchronized (com.termux.ui.desktop.api.DesktopOperationGate.LOCK) {
                com.termux.ui.desktop.api.DesktopOperationGate.requireAvailable();
                com.termux.ui.wine.runtime.GameControllerReadiness.reset(specFile);
                host.startLaunch(new LaunchRequest(taskId, script.getCanonicalPath(),
                    specFile.getCanonicalPath(), paths.getRuntimeDirectory().getCanonicalPath(),
                    spec.getLaunchExecutionMode()));
            }
            }
            submitted.add(taskId);
            publish(task);
        } finally {
            preparing.remove(taskId);
        }
    }

    private void cancel(String taskId, boolean force) throws Exception {
        LaunchTask task = requiredTask(taskId);
        if (task.getState().isTerminal()) return;
        if (force) {
            // The spec path matches the launcher command and the inherited session marker.
            // Freeze/kill its entire tree and detached children before publishing a terminal state.
            host.forceStopRuntimeProcesses(Collections.singletonList(specFile(taskId).getCanonicalPath()));
            // Suppress an Android host command that was submitted but has not spawned yet.
            File marker = cancelFile(taskId);
            if (!marker.getParentFile().isDirectory() && !marker.getParentFile().mkdirs())
                throw new IOException("cancel_directory_failed");
            if (!marker.createNewFile() && !marker.isFile()) throw new IOException("cancel_record_failed");
            cancelTask(task, "force_cancelled");
            cleanupKnownLock(taskId, task.getPid());
        } else if (task.getPid() <= 0) {
            cancelTask(task, "cancelled_before_host_start");
        } else {
            host.stopLaunch(task.getPid(), false);
        }
    }

    private void updateDisplayConnection(String taskId, boolean connected) throws IOException {
        LaunchTask current = requiredTask(taskId);
        LaunchTask updated = stateMachine.observeDisplayConnection(current, connected,
            System.currentTimeMillis());
        if (updated != current) {
            saveTask(updated);
            publish(updated);
        }
    }

    private void confirmFirstFrame(String taskId) throws IOException {
        LaunchTask current = requiredTask(taskId);
        LaunchTask updated = stateMachine.confirmFirstFrame(current, System.currentTimeMillis());
        if (updated != current) {
            saveTask(updated);
            publish(updated);
        }
    }

    private void reconcileAll() {
        try {
            List<LaunchTask> snapshots = tasks.list();
            boolean active = false;
            for (LaunchTask task : snapshots) {
                if (task.getState().isTerminal()) continue;
                active = true;
                try {
                    reconcile(task);
                } catch (Exception error) {
                    Log.e(TAG, "Unable to reconcile launch: " + task.getTaskId(), error);
                    com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "launch", "launch", task.getTaskId(), "failed", "", error);
                    // Surface the real stable error code (e.g. component_prepare_failed:turnip,
                    // prefix_setup_timeout) instead of masking every IOException as the
                    // generic launch_event_invalid -- stableError keeps event-parse and other
                    // unclassifiable failures as a safe fallback code.
                    failTask(task.getTaskId(), stableError(error), true);
                }
            }
            if (!active && preparing.isEmpty()) {
                stopForeground(false);
                stopSelf();
            }
        } catch (Exception error) {
            Log.e(TAG, "Launch reconciliation failed", error);
        }
    }

    private void reconcile(LaunchTask snapshot) throws Exception {
        LaunchTask current = snapshot;
        File eventFile = eventFile(current.getTaskId());
        for (LaunchEvent event : eventReader.readAfter(eventFile, current.getLastEventSequence())) {
            current = stateMachine.apply(current, event);
            saveTask(current);
            publish(current);
            if (current.getState().isTerminal()) {
                onTerminal(current);
                return;
            }
        }
        long age = System.currentTimeMillis() - current.getUpdatedAt();
        if (current.getPid() > 0 && !host.isProcessAlive(current.getPid()) &&
            age >= HOST_EXIT_GRACE_MS) {
            failTask(current.getTaskId(), "host_process_lost", true);
            cleanupKnownLock(current.getTaskId(), current.getPid());
        } else if (current.getPid() < 0 && current.getState() == LaunchTaskState.QUEUED &&
            !submitted.contains(current.getTaskId())) {
            prepareAndStart(current.getTaskId());
        } else if (current.getPid() < 0 && age >= HOST_START_GRACE_MS) {
            failTask(current.getTaskId(), "host_start_timeout", true);
        }
    }

    private void onTerminal(LaunchTask task) {
        submitted.remove(task.getTaskId());
        if (task.getState() == LaunchTaskState.SUCCEEDED) {
            try {
                profiles.find(task.getGameId()).ifPresent(profile -> {
                    try { profiles.saveLastSuccessful(profile); }
                    catch (IOException error) { Log.w(TAG, "Unable to persist success profile", error); }
                });
                // Merge completion metadata atomically with a cover save finishing at game exit.
                games.updateLastPlayedAt(task.getGameId(), System.currentTimeMillis());
            } catch (IOException error) {
                Log.w(TAG, "Unable to apply launch success metadata", error);
            }
        }
        File marker = cancelFile(task.getTaskId());
        // Cancelled tasks retain their marker so a delayed Android command cannot restart them.
        if (task.getState() != LaunchTaskState.CANCELLED && marker.isFile() && !marker.delete())
            Log.w(TAG, "Unable to remove cancel marker");
    }

    private void failTask(String taskId, String errorCode, boolean recoverable) {
        try {
            LaunchTask task = requiredTask(taskId);
            if (task.getState().isTerminal()) return;
            LaunchEvent event = new LaunchEvent(taskId, task.getLastEventSequence() + 1,
                LaunchTaskState.FAILED, LaunchStage.COMPLETE, 100,
                Math.max(System.currentTimeMillis(), task.getUpdatedAt()), task.getPid(), null,
                errorCode, recoverable, errorCode, task.getLogRef());
            LaunchTask failed = stateMachine.apply(task, event);
            saveTask(failed);
            publish(failed);
            onTerminal(failed);
        } catch (Exception persistenceError) {
            Log.e(TAG, "Unable to persist launch failure: " + taskId, persistenceError);
        }
    }

    private void cancelTask(LaunchTask task, String message) throws IOException {
        LaunchEvent event = new LaunchEvent(task.getTaskId(), task.getLastEventSequence() + 1,
            LaunchTaskState.CANCELLED, LaunchStage.COMPLETE, 100,
            Math.max(System.currentTimeMillis(), task.getUpdatedAt()), task.getPid(), null,
            "", false, message, task.getLogRef());
        LaunchTask cancelled = stateMachine.apply(task, event);
        saveTask(cancelled);
        publish(cancelled);
        onTerminal(cancelled);
    }

    private void cleanupKnownLock(String taskId, long expectedPid) {
        File lock = new File(paths.getLaunchLocksDirectory(), taskId);
        File pid = new File(lock, "pid");
        if (pid.isFile() && !pid.delete()) Log.w(TAG, "Unable to remove task lock pid");
        for (String name : new String[] {"bootstrap.conf", "termux-box-game.conf"}) {
            File config = new File(lock, name);
            if (config.isFile() && !config.delete()) Log.w(TAG, "Unable to remove task config");
        }
        if (lock.isDirectory() && !lock.delete()) Log.w(TAG, "Unable to remove task lock");
        File global = new File(getFilesDir(), "usr/glibc/termux-box/run/glibc-wine.lock");
        File globalPid = new File(global, "pid");
        try (java.io.BufferedReader reader = globalPid.isFile()
            ? new java.io.BufferedReader(new java.io.FileReader(globalPid)) : null) {
            if (reader != null && Long.toString(expectedPid).equals(reader.readLine()) &&
                !host.isProcessAlive(expectedPid)) {
                if (!globalPid.delete()) Log.w(TAG, "Unable to remove global lock pid");
                if (global.isDirectory() && !global.delete()) Log.w(TAG, "Unable to remove global lock");
            }
        } catch (IOException error) {
            Log.w(TAG, "Unable to inspect global launch lock", error);
        }
    }

    private boolean ensureGlibcPrefix(String launchTaskId, Game game, RuntimeProfile profile)
        throws Exception {
        FilePrefixSetupTaskRepository prefixTasks = new FilePrefixSetupTaskRepository(
            paths.getPrefixSetupTasksDirectory());
        String setupTaskId;
        synchronized (RuntimeEditingStop.LOCK) {
            RuntimeEditingStop.requireNotCancelled(getFilesDir(), launchTaskId);
            setupTaskId = PrefixSetupTasks.enqueue(this, game.getId());
        }
        long deadline = System.currentTimeMillis() + PREFIX_PREPARE_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            RuntimeEditingStop.requireNotCancelled(getFilesDir(), launchTaskId);
            if (cancelFile(launchTaskId).isFile()) {
                cancelTask(requiredTask(launchTaskId), "cancelled_during_runtime_prepare");
                return false;
            }
            PrefixSetupTask setup = prefixTasks.find(setupTaskId).orElse(null);
            if (setup != null) {
                if (setup.getState() ==
                    com.termux.ui.wine.domain.RuntimeSetupTaskState.SUCCEEDED) {
                    return true;
                }
                if (setup.getState() ==
                    com.termux.ui.wine.domain.RuntimeSetupTaskState.FAILED) {
                    String error = setup.getErrorCode();
                    throw new IOException(error.isEmpty()
                        ? "prefix_setup_failed" : error);
                }
                if (setup.getState() ==
                    com.termux.ui.wine.domain.RuntimeSetupTaskState.CANCELLED) {
                    throw new IOException("prefix_setup_cancelled");
                }
            }
            sleepForRuntimePreparation();
        }
        throw new IOException("prefix_setup_timeout");
    }

    /** Launch consumes only an explicitly prepared configuration. */
    private boolean ensureRootfsRuntime(String launchTaskId, RuntimeProfile profile)
        throws Exception {
        com.termux.ui.wine.runtime.ProotPreparedRuntime.require(paths, profile);
        File prefix = paths.getContainerPrefixDirectory(profile.getContainerId(),
            GameRuntimeBackendType.ROOTFS_PROOT);
        if (!new File(prefix, ".games-runtime/runtime").isFile() ||
            !new File(prefix, "system.reg").isFile() || !new File(prefix, "user.reg").isFile()) {
            throw new IOException("rootfs_configuration_prepare_required");
        }
        new RootfsHostComponentPreparer(this, launchTaskId).ensure(profile);
        return true;
    }

    private RuntimeProfile resolveContainer(RuntimeProfile gameProfile) throws IOException {
        com.termux.ui.wine.domain.GameContainer container =
            gameProfile.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT
                ? com.termux.ui.wine.runtime.PreparedGameContainer.require(paths, gameProfile)
                : containers.find(gameProfile.getContainerId()).orElse(null);
        if ("default".equals(gameProfile.getContainerId()) && (container == null ||
            container.getBackendType() !=
                com.termux.ui.wine.domain.GameRuntimeBackendType.GLIBC_TERMUX_BOX)) {
            container = GameContainerFactory.globalGlibcFromProfile(gameProfile);
            containers.save(container);
        }
        if (container == null) throw new IOException("bound_container_missing");
        return new GameContainerProfileResolver().resolve(gameProfile, container, paths);
    }

    private static void sleepForRuntimePreparation() throws IOException {
        try {
            Thread.sleep(250L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("runtime_prepare_interrupted", error);
        }
    }

    private LaunchTask requiredTask(String taskId) throws IOException {
        return tasks.find(taskId).orElseThrow(() -> new IOException("launch_task_not_found"));
    }

    private static String requiredId(String value) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IOException("invalid_launch_task_id");
        }
        return value;
    }

    private File specFile(String taskId) { return new File(paths.getLaunchSpecsDirectory(), taskId + ".launchspec"); }
    private File eventFile(String taskId) { return new File(paths.getLaunchEventsDirectory(), taskId + ".jsonl"); }
    private File cancelFile(String taskId) { return new File(paths.getLaunchCancelDirectory(), taskId + ".cancel"); }

    private void publish(LaunchTask task) {
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
            .notify(NOTIFICATION_ID, buildNotification(this, games, task));
    }

    private void restoreRunningNotification() {
        try {
            for (LaunchTask task : tasks.list()) {
                if (isRunning(task)) {
                    publish(task);
                    return;
                }
            }
        } catch (IOException error) {
            Log.w(TAG, "Unable to restore running program notification", error);
        }
    }

    static Notification buildNotification(Context context, GameRepository games,
                                          @Nullable LaunchTask task) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(context, CHANNEL_ID) : new Notification.Builder(context);
        Intent target = task == null ? new Intent(context, LocalGamesActivity.class) :
            GameLaunchActivity.createTaskIntent(context, task.getGameId(), task.getTaskId());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        builder.setSmallIcon(R.drawable.local_games_ic_component)
            .setContentIntent(PendingIntent.getActivity(context,
                task == null ? 0 : task.getTaskId().hashCode(), target, flags))
            .setOnlyAlertOnce(true)
            .setOngoing(task == null || !task.getState().isTerminal());
        if (task != null && isRunning(task)) {
            String title = context.getString(R.string.local_game_session_running);
            try {
                Game game = games.find(task.getGameId()).orElse(null);
                if (game != null) {
                    title = context.getString(R.string.local_game_launch_notification_running,
                        game.getName());
                }
            } catch (IOException | IllegalArgumentException error) {
                Log.w(TAG, "Unable to read program name for launch notification", error);
            }
            return builder.setContentTitle(title)
                .setCategory(Notification.CATEGORY_STATUS)
                .build();
        }
        String text = task == null ? context.getString(R.string.local_game_launch_preparing) :
            context.getString(R.string.local_game_launch_notification_status,
                task.getStage().name(), task.getProgress());
        return builder.setContentTitle(context.getString(R.string.local_game_launch_notification_title))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(100, task == null ? 0 : task.getProgress(), task == null)
            .build();
    }

    private static boolean isRunning(LaunchTask task) {
        return task.getState() == LaunchTaskState.RUNNING && task.getStage() == LaunchStage.RUNNING;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
            getString(R.string.local_game_launch_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.local_game_launch_channel_description));
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
            .createNotificationChannel(channel);
    }

    private static String stableError(Exception error) {
        String message = error.getMessage();
        if (message != null && message.matches("[a-z0-9_:.+-]{1,128}")) return message;
        return "launch_orchestration_failed";
    }

    static String preflightError(PreflightIssue issue) {
        String code = "preflight_" + issue.getCode().name().toLowerCase(Locale.US);
        String subject = issue.getSubject();
        return subject != null && subject.matches("[A-Za-z0-9._:-]{1,128}")
            ? code + ":" + subject : code;
    }
}
