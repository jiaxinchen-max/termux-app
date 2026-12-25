package com.termux.ui.components.offline;

import android.content.Context;
import android.os.SystemClock;
import com.termux.ui.api.LocalGames;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.api.RuntimeSetupTasks;
import com.termux.ui.wine.data.FileRuntimeSetupTaskRepository;
import com.termux.ui.wine.domain.RuntimeReadinessState;
import com.termux.ui.wine.domain.RuntimeSetupTask;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.runtime.RuntimeEditingStop;
import com.termux.ui.wine.runtime.RuntimeEnvironmentStatus;
import com.termux.ui.wine.runtime.RootfsSetupRecipe;
import java.io.IOException;

/** Uses the normal RootFS setup owner after an atomic handoff of the component mutation slot. */
final class OfflineRootfsSetup implements OfflineBundleRunner.RuntimePreparation {
    private final Context context;
    private final GameStoragePaths paths;
    private final FileRuntimeSetupTaskRepository tasks;

    OfflineRootfsSetup(Context context) {
        this.context = context.getApplicationContext();
        paths = new GameStoragePaths(context.getFilesDir());
        tasks = new FileRuntimeSetupTaskRepository(paths.getRuntimeSetupTasksDirectory());
    }

    @Override public void start(String taskId) throws IOException {
        try {
            if (!taskId.equals(RuntimeSetupTasks.enqueueOfflineBase(context, taskId)))
                throw new IOException("offline_rootfs_task_changed");
        } catch (IllegalStateException error) { throw new IOException("offline_rootfs_dispatch_failed", error); }
    }

    @Override public void await(String taskId, OfflineBundleRunner.Check control) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + 30 * 60_000L;
        while (true) {
            control.check();
            RuntimeSetupTask task = tasks.find(taskId).orElseThrow(() -> new IOException("offline_rootfs_task_missing"));
            requireOwned(task);
            if (task.getState().isTerminal()) {
                if (task.getState() != RuntimeSetupTaskState.SUCCEEDED) {
                    String code = task.getErrorCode();
                    throw new IOException(code.matches("[a-z][a-z0-9_]*") ? "offline_" + code : "offline_rootfs_setup_failed");
                }
                if (new RuntimeEnvironmentStatus(paths).rootfsState() != RuntimeReadinessState.READY)
                    throw new IOException("offline_rootfs_not_ready");
                return;
            }
            if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("offline_rootfs_setup_timeout");
            try { Thread.sleep(250); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IOException("offline_cancelled", error); }
        }
    }

    @Override public void cancel(String taskId) throws IOException {
        synchronized (RuntimeEditingStop.LOCK) {
            RuntimeSetupTask task = tasks.find(taskId).orElse(null);
            if (task == null) return;
            requireOwned(task);
            if (task.getState() == RuntimeSetupTaskState.SUCCEEDED) return;
            RuntimeEditingStop.cancelSetup(context.getFilesDir(), LocalGames.requireHost(context), taskId);
            if (!task.getState().isTerminal()) tasks.save(task.transition(RuntimeSetupTaskState.CANCELLED,
                "runtime_edit_cancelled", Math.max(task.getUpdatedAt(), System.currentTimeMillis())));
        }
    }

    private static void requireOwned(RuntimeSetupTask task) throws IOException {
        if (!task.isOfflineOnly() || !task.isBaseOnly()
            || !task.getContainerId().equals("offline-base-" + task.getTaskId())
            || !RootfsSetupRecipe.DEFAULT_PACKAGE.equals(task.getPackageName())
            || !RootfsSetupRecipe.IMAGE_COMPONENT.equals(task.getSourceComponentId()))
            throw new IOException("offline_rootfs_task_owner_mismatch");
    }
}
