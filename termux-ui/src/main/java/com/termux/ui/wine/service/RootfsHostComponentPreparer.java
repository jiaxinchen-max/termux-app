package com.termux.ui.wine.service;

import android.content.Context;

import com.termux.ui.api.ComponentTasks;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.install.ComponentInstallationReader;
import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.wine.domain.OpenGLComponents;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.runtime.RuntimeEditingStop;

import java.io.File;
import java.io.IOException;

/** PRoot clients are bound into the guest; the Bionic VirGL server must be published on the host. */
final class RootfsHostComponentPreparer {
    interface Commands {
        boolean available(InstalledComponent component);
        void activate(String id) throws IOException;
    }

    private final File files;
    private final String parent;
    private final Commands commands;

    RootfsHostComponentPreparer(Context context, String parent) {
        this(context.getFilesDir(), parent, new Commands() {
            @Override public boolean available(InstalledComponent component) {
                LocalGamesHost host = LocalGames.requireHost(context);
                return host.isRuntimeComponentAvailable(component.getPackageName(),
                    component.getVersion(), component.getSha256());
            }
            @Override public void activate(String id) throws IOException {
                ComponentTasks.activateRuntimeDependency(context, id, parent);
            }
        });
    }

    RootfsHostComponentPreparer(File files, String parent, Commands commands) {
        this.files = files;
        this.parent = parent;
        this.commands = commands;
    }

    void ensure(RuntimeProfile profile) throws IOException {
        if (!OpenGLComponents.usesVirgl(profile.getGraphicsDriver())) return;
        String id = OpenGLComponents.host(profile);
        if (!id.isEmpty()) ensure(id);
    }

    void ensure(String id) throws IOException {
        RuntimeEditingStop.requireNotCancelled(files, parent);
        if (!OpenGLComponents.isHost(id)) throw new IOException("virgl_host_selection_invalid");
        InstalledComponent component = new ComponentInstallationReader(
            new ComponentStoragePaths(files).getInstallDirectory()).read(id).getActive()
                .orElseThrow(() -> new IOException("runtime_activation_source_missing:" + id));
        OpenGLComponents.validatePayload(component.getDirectory(), id);
        if (commands.available(component)) return;
        commands.activate(id);
        RuntimeEditingStop.requireNotCancelled(files, parent);
        if (!commands.available(component)) throw new IOException("runtime_activation_failed:" + id);
    }
}
