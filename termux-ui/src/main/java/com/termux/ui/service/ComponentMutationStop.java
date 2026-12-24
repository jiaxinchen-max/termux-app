package com.termux.ui.service;

import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.install.ComponentMaintenance;
import com.termux.ui.data.*;
import com.termux.ui.domain.*;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.domain.LaunchTask;
import com.termux.ui.wine.runtime.RuntimeEditingStop;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Explicit mutations stop consumers and custom publishers, even if recorded as finished. */
public final class ComponentMutationStop {
    private ComponentMutationStop() { }
    public static void stop(File files, LocalGamesHost host, String id) throws java.io.IOException {
        stop(files, host, id, null);
    }
    public static void stop(File files, LocalGamesHost host, String id, String selfTaskId) throws java.io.IOException {
        ComponentMaintenance.requireManageable(id);
        GameStoragePaths paths = new GameStoragePaths(files);
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        // Maintenance needs component ownership, not executable launch settings. Keep metadata
        // read failures blocking; swallowing them could hide an active consumer of this component.
        List<String> consumers = new ArrayList<>();
        for (String profileId : profiles.listProfileIds())
            if (profiles.componentReferences(profileId).contains(id)) consumers.add(profileId);
        for (String profileId : consumers) {
            if (com.termux.ui.wine.domain.OpenGLComponents.contains(id)) {
                for (LaunchTask launch : new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).list()) {
                    if (profileId.equals(launch.getGameId()) && (!launch.getState().isTerminal() ||
                        (launch.getPid() > 0 && host.isProcessAlive(launch.getPid()))))
                        throw new java.io.IOException("component_in_use_stop_session:" + id);
                }
                if (com.termux.ui.wine.api.ActiveWineInstallation.find(files, profileId) != null)
                    throw new java.io.IOException("runtime_installation_busy");
            } else RuntimeEditingStop.game(files, host, profileId);
        }
        FileCustomComponentInstallTaskRepository tasks = new FileCustomComponentInstallTaskRepository(
            paths.getCustomComponentInstallTasksDirectory());
        List<String> scopes = new ArrayList<>();
        for (CustomComponentInstallTask task : tasks.list()) if (id.equals(task.getComponentId()) && !task.getTaskId().equals(selfTaskId)) {
            if (!task.getState().isTerminal()) tasks.save(task.transition(
                CustomComponentInstallTaskState.FAILED, "component_mutation_cancelled", System.currentTimeMillis()));
            scopes.add(new File(paths.getCustomComponentInstallSpecsDirectory(), task.getTaskId() + ".installspec").getAbsolutePath());
        }
        // Include component paths to terminate untracked descendants before deleting files.
        if (com.termux.ui.components.install.WineComponentCleanup.isWine(id)) {
            for (File prefix : new com.termux.ui.components.install.WineComponentCleanup(files, id).prefixDirectories())
                scopes.add(prefix.getAbsolutePath());
        }
        scopes.add(new File(files, "usr/opt/virglrenderer/" + id).getAbsolutePath());
        scopes.add(new File(files, "usr/glibc/components/" + id).getAbsolutePath());
        scopes.add(new File(files, "usr/glibc/" + id).getAbsolutePath());
        scopes.add(new File(new ComponentStoragePaths(files).getInstallDirectory(), id).getAbsolutePath());
        try { host.forceStopRuntimeProcesses(scopes); }
        catch (com.termux.ui.api.LaunchHostException error) { throw new java.io.IOException(error.getErrorCode(), error); }
    }
}
