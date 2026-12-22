package com.termux.ui.wine.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.domain.GameContainer;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import java.io.IOException;

/** Validate current independent-container substrate; only Save/preparation publishes records. */
public final class PreparedGameContainer {
    private PreparedGameContainer() { }

    public static GameContainer require(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        GameContainer container;
        try {
            container = new FileGameContainerRepository(paths.getContainersDirectory())
                .find(profile.getContainerId()).orElseThrow(() -> new IOException("bound_container_missing"));
        } catch (IOException error) {
            com.termux.ui.diagnostics.DiagnosticLog.event(paths.getTermuxPrefixDirectory().getParentFile(),
                "wine", "container-check", profile.getId(), "failed",
                "gameId=" + profile.getId() + " containerId=" + profile.getContainerId(), error);
            throw error;
        }
        if (container.getBackendType() != GameRuntimeBackendType.ROOTFS_PROOT
                || profile.getRuntimeBackendType() != container.getBackendType()
                || !profile.getRootfsPackage().equals(container.getRootfsPackage())
                || !profile.getWinePackage().equals(container.getWinePackage())
                || GameContainerProfileResolver.resolveTranslator(profile.getWinePackage(), paths) != container.getTranslator()) {
            throw new IOException("rootfs_configuration_prepare_required");
        }
        return container;
    }
}
