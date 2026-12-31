package com.termux.ui.wine.service;

import android.util.Log;

import com.termux.ui.api.LaunchHostException;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.LaunchEvent;
import com.termux.ui.wine.domain.LaunchStage;
import com.termux.ui.wine.domain.LaunchTask;
import com.termux.ui.wine.domain.LaunchTaskState;
import com.termux.ui.wine.runtime.LaunchEventLogReader;
import com.termux.ui.wine.runtime.LaunchTaskStateMachine;
import com.termux.ui.wine.runtime.RuntimeEditingStop;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Collections;

/** Reconciles the same task record for both the launch entry point and the background service. */
final class LaunchTaskRecovery {
    private static final String TAG = "GamesLaunchRecovery";

    static final class CleanupPending extends IOException {
        CleanupPending(IOException cause) { super(cause.getMessage(), cause); }
    }
    private final File files;
    private final GameStoragePaths paths;
    private final FileLaunchTaskRepository tasks;
    private final LocalGamesHost host;
    private final LaunchEventLogReader events = new LaunchEventLogReader();
    private final LaunchTaskStateMachine stateMachine = new LaunchTaskStateMachine();

    LaunchTaskRecovery(File files, GameStoragePaths paths, FileLaunchTaskRepository tasks,
                       LocalGamesHost host) {
        this.files = files;
        this.paths = paths;
        this.tasks = tasks;
        this.host = host;
    }

    /** The caller holds RuntimeEditingStop.LOCK across recovery and selection of the next task. */
    LaunchTask refresh(LaunchTask previous, long exitGraceMs) throws IOException {
        if (previous.getState().isTerminal()) return previous;
        String id = previous.getTaskId();
        File eventLog = new File(paths.getLaunchEventsDirectory(), id + ".jsonl");
        LaunchTask current = replay(previous, eventLog);
        long now = System.currentTimeMillis();
        if (!current.getState().isTerminal() && current.getPid() > 0
                && now - current.getUpdatedAt() >= exitGraceMs) {
            String spec = new File(paths.getLaunchSpecsDirectory(), id + ".launchspec").getCanonicalPath();
            if (host.launchProcessState(current.getPid(), spec) == LocalGamesHost.LaunchProcessState.GONE) {
                // The process can emit its final event immediately before it exits.
                current = replay(current, eventLog);
                if (!current.getState().isTerminal()) {
                    try {
                        host.forceStopRuntimeProcesses(Collections.singletonList(spec));
                        cleanupKnownLock(id, current.getPid());
                    } catch (LaunchHostException error) {
                        throw new CleanupPending(new IOException(error.getErrorCode(), error));
                    } catch (IOException error) {
                        throw new CleanupPending(error);
                    }
                    current = stateMachine.apply(current, new LaunchEvent(id,
                        current.getLastEventSequence() + 1, LaunchTaskState.FAILED, LaunchStage.COMPLETE,
                        100, now, current.getPid(), null, "host_process_lost", true,
                        "host_process_lost", current.getLogRef()));
                    Log.i(TAG, "Recovered exited launch " + id);
                }
            }
        }
        if (current != previous) {
            RuntimeEditingStop.requireNotCancelled(files, id);
            tasks.save(current);
            if (current.getState().isTerminal()) complete(current);
        }
        return current;
    }

    private LaunchTask replay(LaunchTask task, File log) throws IOException {
        for (LaunchEvent event : events.readAfter(log, task.getLastEventSequence())) {
            task = stateMachine.apply(task, event);
            if (task.getState().isTerminal()) break;
        }
        return task;
    }

    void complete(LaunchTask task) {
        if (task.getState() == LaunchTaskState.SUCCEEDED) {
            try {
                FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
                profiles.find(task.getGameId()).ifPresent(profile -> {
                    try { profiles.saveLastSuccessful(profile); }
                    catch (IOException error) { Log.w(TAG, "Unable to persist success profile", error); }
                });
                new FileGameRepository(paths.getLibraryDirectory())
                    .updateLastPlayedAt(task.getGameId(), System.currentTimeMillis());
            } catch (IOException error) {
                Log.w(TAG, "Unable to apply launch success metadata", error);
            }
        }
        File marker = new File(paths.getLaunchCancelDirectory(), task.getTaskId() + ".cancel");
        if (task.getState() != LaunchTaskState.CANCELLED && marker.isFile() && !marker.delete())
            Log.w(TAG, "Unable to remove cancel marker");
    }

    void cleanupKnownLock(String taskId, long expectedPid) throws IOException {
        File lock = new File(paths.getLaunchLocksDirectory().getCanonicalFile(), taskId);
        if (!lock.equals(lock.getCanonicalFile())) throw new IOException("launch_lock_path_invalid");
        for (String name : new String[] {"pid", "bootstrap.conf", "termux-box-game.conf", "graphics.error"}) {
            deleteIfPresent(new File(lock, name));
        }
        deleteIfPresent(lock);
        File global = new File(files.getCanonicalFile(), "usr/glibc/termux-box/run/glibc-wine.lock");
        File globalPid = new File(global, "pid");
        if (globalPid.isFile() && globalPid.equals(globalPid.getCanonicalFile())) {
            try (BufferedReader reader = new BufferedReader(new FileReader(globalPid))) {
                if (Long.toString(expectedPid).equals(reader.readLine()) && !host.isProcessAlive(expectedPid)) {
                    deleteIfPresent(globalPid);
                    deleteIfPresent(global);
                }
            }
        }
    }

    private static void deleteIfPresent(File file) throws IOException {
        if (file.exists() && !file.delete()) throw new IOException("launch_lock_cleanup_failed");
    }
}
