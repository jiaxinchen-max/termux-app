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
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.RuntimeSetupRequest;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.service.LaunchScriptInstaller;
import com.termux.ui.service.SetupPreparationLog;
import com.termux.ui.wine.api.PrefixSetupTasks;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FilePrefixSetupTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.PrefixSetupTask;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.runtime.GameContainerFactory;
import com.termux.ui.wine.runtime.GameContainerProfileResolver;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Persistent owner for Mobox-compatible initialization of game GLIBC Wine prefixes. */
public final class PrefixSetupForegroundService extends Service {
    private static final String TAG = "GamesPrefixSetup";
    private static final String CHANNEL_ID = "games_prefix_setup";
    private static final int NOTIFICATION_ID = 23094;

    private final Set<String> submitted = new HashSet<>();
    private final AtomicInteger pendingCommands = new AtomicInteger();
    private ScheduledExecutorService executor;
    private GameStoragePaths paths;
    private FilePrefixSetupTaskRepository tasks;
    private FileRuntimeProfileRepository profiles;
    private FileGameContainerRepository containers;
    private LocalGamesHost host;
    private volatile boolean receivedStart;

    @Override
    public void onCreate() {
        super.onCreate();
        paths = new GameStoragePaths(getFilesDir());
        tasks = new FilePrefixSetupTaskRepository(paths.getPrefixSetupTasksDirectory());
        profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        containers = new FileGameContainerRepository(paths.getContainersDirectory());
        host = LocalGames.requireHost(this);
        executor = Executors.newSingleThreadScheduledExecutor(runnable ->
            new Thread(runnable, "GamesPrefixSetup"));
        createChannel();
        startForeground(NOTIFICATION_ID, notification(null));
        executor.scheduleWithFixedDelay(this::reconcileAll, 500, 1000, TimeUnit.MILLISECONDS);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        receivedStart = true;
        if (intent == null || intent.getAction() == null) return START_STICKY;
        String action = intent.getAction();
        String taskId = intent.getStringExtra(PrefixSetupTasks.EXTRA_TASK_ID);
        String gameId = intent.getStringExtra(PrefixSetupTasks.EXTRA_GAME_ID);
        pendingCommands.incrementAndGet();
        executor.execute(() -> {
            try {
                if (PrefixSetupTasks.ACTION_ENQUEUE.equals(action)) {
                    enqueue(requiredId(taskId), requiredId(gameId));
                } else if (PrefixSetupTasks.ACTION_RECONCILE_ALL.equals(action)) {
                    reconcileAll();
                }
            } catch (Exception error) {
                Log.e(TAG, "Prefix setup command failed", error);
                com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "PrefixSetupForegroundService", taskId, "failed", "", error);
                fail(taskId, stableError(error));
            } finally {
                pendingCommands.decrementAndGet();
            }
        });
        return START_STICKY;
    }

    @Nullable @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    private void enqueue(String taskId, String gameId) throws Exception {
        RuntimeEditingStop.requireNotCancelled(getFilesDir(), taskId);
        PrefixSetupTask existing = tasks.find(taskId).orElse(null);
        if (existing != null) {
            if (!existing.getState().isTerminal()) prepareAndStart(existing);
            return;
        }
        RuntimeProfile profile = resolveContainer(profiles.find(gameId)
            .orElseThrow(() -> new IOException("runtime_profile_missing")));
        if (profile.getRuntimeBackendType() != GameRuntimeBackendType.GLIBC_TERMUX_BOX) return;
        for (PrefixSetupTask current : tasks.list()) {
            if (current.getGameId().equals(gameId) && !current.getState().isTerminal()) return;
        }
        PrefixSetupTask task = PrefixSetupTask.queued(taskId, gameId,
            profile.getWinePackage(), System.currentTimeMillis());
        saveTask(task);
        prepareAndStart(task, profile);
    }

    private void prepareAndStart(PrefixSetupTask task) throws Exception {
        RuntimeProfile profile = resolveContainer(profiles.find(task.getGameId())
            .orElseThrow(() -> new IOException("runtime_profile_missing")));
        if (profile.getRuntimeBackendType() != GameRuntimeBackendType.GLIBC_TERMUX_BOX ||
            !profile.getWinePackage().equals(task.getWinePackage())) {
            throw new IOException("prefix_profile_changed");
        }
        prepareAndStart(task, profile);
    }

    private void prepareAndStart(PrefixSetupTask task, RuntimeProfile profile) throws Exception {
        RuntimeEditingStop.requireNotCancelled(getFilesDir(), task.getTaskId());
        if (!submitted.add(task.getTaskId())) return;
        try {
            com.termux.ui.service.RuntimeInstallationGate.requireRootfsSlot(getFilesDir(), task.getTaskId());
            PrefixSetupTask preparing = task.getState() == RuntimeSetupTaskState.QUEUED
                ? transition(task, RuntimeSetupTaskState.PREPARING, "") : task;
            new GlibcRuntimeComponentPreparer(this, host, task.getTaskId()).ensure(profile);
            new SetupPreparationLog(getFilesDir(), task.getTaskId()).append("Components ready; preparing Wine prefix.");
            if (isReady(preparing)) {
                PrefixSetupTask verifying = transition(preparing,
                    RuntimeSetupTaskState.VERIFYING, "");
                transition(verifying, RuntimeSetupTaskState.SUCCEEDED, "");
                submitted.remove(task.getTaskId());
                return;
            }
            String prefixComponent = com.termux.ui.wine.runtime.NativePrebuiltPrefixes
                .componentId(profile.getWinePackage());
            new RootfsRuntimeComponentPreparer(this, task.getTaskId())
                .ensure(java.util.Collections.singleton(prefixComponent));
            new LaunchScriptInstaller(this, paths).install(new GlibcTermuxBoxBackend());
            File script = new File(paths.getRuntimeDirectory(), "setup_glibc_prefix.sh");
            File spec = new File(paths.getPrefixSetupSpecsDirectory(),
                task.getTaskId() + ".conf");
            File event = eventFile(task.getTaskId());
            File log = new File(paths.getPrefixSetupLogsDirectory(),
                task.getTaskId() + ".log");
            writeSpec(spec, preparing, profile, event, log);
            synchronized (RuntimeEditingStop.LOCK) {
                RuntimeEditingStop.requireNotCancelled(getFilesDir(), task.getTaskId());
                com.termux.ui.components.offline.OfflineBundleLease.requireAvailable(getFilesDir());
            host.startRuntimeSetup(new RuntimeSetupRequest(task.getTaskId(),
                script.getCanonicalPath(), spec.getCanonicalPath(),
                paths.getPrefixSetupDirectory().getCanonicalPath(),
                SetupPreparationLog.file(getFilesDir(), task.getTaskId()).getCanonicalPath()));
            }
            transition(preparing, RuntimeSetupTaskState.BUILDING, "");
        } catch (Exception error) {
            submitted.remove(task.getTaskId());
            throw error;
        }
    }

    private void reconcileAll() {
        try {
            boolean active = false;
            for (PrefixSetupTask task : tasks.list()) {
                if (task.getState().isTerminal()) continue;
                active = true;
                try { reconcile(task); }
                catch (Exception error) {
                    Log.e(TAG, "Prefix setup reconciliation failed", error);
                    com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "PrefixSetupForegroundService", task.getTaskId(), "failed", "", error);
                    fail(task.getTaskId(), stableError(error));
                }
            }
            if (receivedStart && pendingCommands.get() == 0 && !active) {
                stopForeground(false);
                stopSelf();
            }
        } catch (Exception error) {
            Log.e(TAG, "Unable to list prefix setup tasks", error);
            com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "PrefixSetupForegroundService", "", "failed", "", error);
        }
    }

    private void reconcile(PrefixSetupTask task) throws Exception {
        RuntimeEditingStop.requireNotCancelled(getFilesDir(), task.getTaskId());
        Event event = readLastEvent(eventFile(task.getTaskId()));
        if (event == Event.SUCCEEDED || isReady(task)) {
            PrefixSetupTask current = requiredTask(task.getTaskId());
            if (!current.getState().isTerminal()) {
                PrefixSetupTask verifying = transition(current,
                    RuntimeSetupTaskState.VERIFYING, "");
                if (!isReady(verifying)) throw new IOException("prefix_activation_invalid");
                transition(verifying, RuntimeSetupTaskState.SUCCEEDED, "");
            }
            submitted.remove(task.getTaskId());
        } else if (event == Event.FAILED) {
            fail(task.getTaskId(), "prefix_bootstrap_failed");
            submitted.remove(task.getTaskId());
        } else if (!submitted.contains(task.getTaskId()) && !hasLiveBootstrap(task)) {
            prepareAndStart(task);
        }
    }

    private boolean isReady(PrefixSetupTask task) throws IOException {
        RuntimeProfile profile = resolveContainer(profiles.find(task.getGameId())
            .orElseThrow(() -> new IOException("runtime_profile_missing")));
        File prefix = paths.getNativePrefixDirectory(profile.getContainerId(), profile.getWinePackage());
        if (!new File(prefix, ".termux-box-bootstrap-done").isFile() ||
            !new File(prefix, ".update-timestamp").exists()) return false;
        if (!NativePrefixAssets.isPrepared(this, profile.getWinePackage(), prefix)) return false;
        // Fonts are prefix assets; locale readiness is owned by the host glibc installer.
        if (!new File(prefix, "termux-boxmeta/wine-fonts-v2").isFile() ||
            !com.termux.ui.wine.runtime.NativeGlibcLocale.isReady(
                new File(paths.getTermuxPrefixDirectory(), "glibc"))) return false;
        File runtime = new File(prefix, ".termux-box-wine-package");
        if (!runtime.isFile()) return false;
        try (BufferedReader reader = new BufferedReader(new FileReader(runtime))) {
            return task.getWinePackage().equals(reader.readLine());
        }
    }

    private boolean hasLiveBootstrap(PrefixSetupTask task) throws IOException {
        RuntimeProfile profile = resolveContainer(profiles.find(task.getGameId())
            .orElseThrow(() -> new IOException("runtime_profile_missing")));
        File pidFile = new File(paths.getNativePrefixDirectory(profile.getContainerId(), profile.getWinePackage()).getPath() +
            ".bootstrap.lock/pid");
        if (!pidFile.isFile()) return false;
        try (BufferedReader reader = new BufferedReader(new FileReader(pidFile))) {
            long pid = Long.parseLong(reader.readLine());
            if (host.isProcessAlive(pid)) return true;
        } catch (Exception ignored) { }
        File lock = pidFile.getParentFile();
        pidFile.delete();
        lock.delete();
        return false;
    }

    private RuntimeProfile resolveContainer(RuntimeProfile gameProfile) throws IOException {
        com.termux.ui.wine.domain.GameContainer container = containers.find(
            gameProfile.getContainerId()).orElse(null);
        if ("default".equals(gameProfile.getContainerId()) && (container == null ||
            container.getBackendType() !=
                com.termux.ui.wine.domain.GameRuntimeBackendType.GLIBC_TERMUX_BOX)) {
            container = GameContainerFactory.globalGlibcFromProfile(gameProfile);
            containers.save(container);
        }
        if (container == null) throw new IOException("bound_container_missing");
        return new GameContainerProfileResolver().resolve(gameProfile, container, paths);
    }

    private void writeSpec(File target, PrefixSetupTask task, RuntimeProfile profile,
                           File event, File log) throws IOException {
        ensureDirectory(target.getParentFile());
        ensureDirectory(event.getParentFile());
        ensureDirectory(log.getParentFile());
        if (event.exists() && !event.delete()) throw new IOException("prefix_event_reset_failed");
        File temporary = new File(target.getPath() + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(temporary, false),
            StandardCharsets.UTF_8)) {
            property(writer, "TERMUX_BOX_TASK_ID", task.getTaskId());
            property(writer, "TERMUX_BOX_EVENT_FILE", event.getCanonicalPath());
            property(writer, "TERMUX_BOX_LOG_FILE", log.getCanonicalPath());
            property(writer, "TERMUX_BOX_CONTAINER_NAME", profile.getContainerId());
            property(writer, "TERMUX_BOX_CONTAINER_PREFIX",
                paths.getNativePrefixDirectory(profile.getContainerId(), profile.getWinePackage()).getCanonicalPath());
            property(writer, "TERMUX_BOX_WINE_PACKAGE", profile.getWinePackage());
            property(writer, "NATIVE_PREFIX_ASSETS", NativePrefixAssets.requireInstalled(this,
                profile.getWinePackage()).getPath());
            property(writer, "NATIVE_PREFIX_BUNDLE_SHA256", NativePrefixAssets.bundleSha256(this,
                profile.getWinePackage()));
            property(writer, "NATIVE_PREFIX_IDENTITY", NativePrefixAssets.identity(this, profile.getWinePackage()));
            property(writer, "NATIVE_PREFIX_PREPARATION_IDENTITY", NativePrefixAssets.preparationIdentity(this));
            property(writer, "GAMES_CUSTOM_BOX64_ID",
                profile.getEnvironment().getOrDefault("GAMES_CUSTOM_BOX64_ID", ""));
            property(writer, "TERMUX_BOX_RESOLUTION",
                com.termux.ui.wine.runtime.WineDisplayPolicy.preparationResolution(profile.getResolution()));
            property(writer, "TERMUX_BOX_BOX64_PRESET", profile.getBox64Preset());
            property(writer, "TERMUX_BOX_GRAPHICS_DRIVER", profile.getGraphicsDriver());
            property(writer, com.termux.ui.wine.domain.ZinkComponents.KEY,
                com.termux.ui.wine.domain.ZinkComponents.selected(profile));
            property(writer, "TERMUX_BOX_DXWRAPPER", profile.getDxWrapper());
            property(writer, "TERMUX_BOX_DX_WRAPPER", profile.getDxWrapper());
            property(writer, "TERMUX_BOX_AUDIO_DRIVER", profile.getAudioDriver());
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("prefix_setup_spec_publish_failed");
        }
    }

    private static void property(Writer writer, String key, String value) throws IOException {
        writer.write(key);
        writer.write("='");
        writer.write(value.replace("'", "'\\''"));
        writer.write("'\n");
    }

    private void saveTask(PrefixSetupTask task) throws IOException {
        synchronized (RuntimeEditingStop.LOCK) {
            RuntimeEditingStop.requireNotCancelled(getFilesDir(), task.getTaskId());
            PrefixSetupTask current = tasks.find(task.getTaskId()).orElse(null);
            if (current != null && current.getState().isTerminal()) throw new IOException("runtime_task_terminal");
            tasks.save(task);
        }
    }

    private PrefixSetupTask transition(PrefixSetupTask task,
                                            RuntimeSetupTaskState state,
                                            String error) throws IOException {
        PrefixSetupTask updated = task.transition(state, error, System.currentTimeMillis());
        saveTask(updated);
        publish(updated);
        return updated;
    }

    private void fail(String taskId, String code) {
        if (taskId == null) return;
        try {
            SetupPreparationLog.failed(getFilesDir(), taskId, code);
        } catch (IOException error) {
            Log.e(TAG, "Unable to write setup preparation failure", error);
            com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "PrefixSetupForegroundService", taskId, "failed", "", error);
        }
        try {
            PrefixSetupTask task = tasks.find(taskId).orElse(null);
            if (task != null && !task.getState().isTerminal()) {
                transition(task, RuntimeSetupTaskState.FAILED, code);
            }
        } catch (Exception error) {
            Log.e(TAG, "Unable to persist prefix setup failure", error);
            com.termux.ui.diagnostics.DiagnosticLog.event(getFilesDir(), "install", "PrefixSetupForegroundService", taskId, "failed", "", error);
        }
    }

    private PrefixSetupTask requiredTask(String taskId) throws IOException {
        return tasks.find(taskId)
            .orElseThrow(() -> new IOException("prefix_setup_task_missing"));
    }

    private File eventFile(String taskId) {
        return new File(paths.getPrefixSetupEventsDirectory(), taskId + ".jsonl");
    }

    private static Event readLastEvent(File file) throws IOException {
        if (!file.isFile()) return Event.NONE;
        String last = null;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() > 4096) throw new IOException("prefix_event_too_large");
                if (!line.trim().isEmpty()) last = line;
            }
        }
        if (last == null) return Event.NONE;
        if (last.contains("\"state\":\"SUCCEEDED\"")) return Event.SUCCEEDED;
        if (last.contains("\"state\":\"FAILED\"")) return Event.FAILED;
        return Event.BUILDING;
    }

    private void publish(PrefixSetupTask task) {
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
            .notify(NOTIFICATION_ID, notification(task));
    }

    private Notification notification(@Nullable PrefixSetupTask task) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        Intent target = new Intent(this, LocalGamesActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        String text = task == null ? getString(R.string.local_games_runtime_setup_preparing) :
            getString(R.string.local_games_runtime_setup_status,
                task.getGameId(), task.getState().name());
        return builder.setSmallIcon(R.drawable.local_games_ic_component)
            .setContentTitle(getString(R.string.local_games_prefix_setup_title))
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, 0, target, flags))
            .setOnlyAlertOnce(true)
            .setOngoing(task == null || !task.getState().isTerminal())
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(0, 0, task == null || !task.getState().isTerminal())
            .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
            getString(R.string.local_games_prefix_setup_channel),
            NotificationManager.IMPORTANCE_LOW);
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
            .createNotificationChannel(channel);
    }

    private static void ensureDirectory(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("prefix_setup_directory_failed");
        }
    }

    private static String requiredId(String value) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IOException("invalid_prefix_setup_identifier");
        }
        return value;
    }

    private static String stableError(Exception error) {
        String message = error.getMessage();
        return message != null && message.matches("[a-z0-9_:.+-]{1,128}")
            ? message : "prefix_setup_failed";
    }

    private enum Event { NONE, BUILDING, SUCCEEDED, FAILED }
}
