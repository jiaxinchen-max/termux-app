package com.termux.ui.wine.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.util.Collections;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PreparedGameContainerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private RuntimeProfile profile(String wine) {
        return new RuntimeProfile("game", wine, "rootfs-llvmpipe", "rootfs-wined3d", "pulseaudio", "1280x720",
            "INTERMEDIATE", Collections.emptyMap(), "", LaunchExecutionMode.APP_SHELL, Collections.emptyMap(),
            GameRuntimeBackendType.ROOTFS_PROOT, RootfsSetupRecipe.DEFAULT_PACKAGE, "container-test");
    }
    @Test public void missingRecordIsNeverInventedFromProfileOrSnapshot() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(temp.newFolder()); RuntimeProfile p = profile("rootfs_hangover_11.16");
        try { PreparedGameContainer.require(paths, p); fail(); }
        catch (IOException expected) { assertEquals("bound_container_missing", expected.getMessage()); }
        assertFalse(new File(paths.getContainersDirectory(), p.getContainerId() + ".properties").exists());
    }
    @Test public void explicitPublicationRestoresReadinessWithCorrectTranslatorForEachWine() throws Exception {
        for (String wine : new String[]{"rootfs_hangover_11.16", "rootfs_wine_10.0", "rootfs_proton_11.0"}) {
            GameStoragePaths paths = new GameStoragePaths(temp.newFolder()); RuntimeProfile p = profile(wine);
            new FileGameContainerRepository(paths.getContainersDirectory()).save(GameContainerFactory.fromProfile(p, paths));
            GameContainer container = PreparedGameContainer.require(paths, p);
            assertEquals(wine.contains("hangover") ? RuntimeTranslator.HANGOVER : RuntimeTranslator.BOX64, container.getTranslator());
        }
    }
    @Test public void staleContainerCannotSilentlySelectAnotherWineOrArchitecture() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(temp.newFolder());
        new FileGameContainerRepository(paths.getContainersDirectory()).save(GameContainerFactory.fromProfile(profile("rootfs_wine_10.0"), paths));
        try { PreparedGameContainer.require(paths, profile("rootfs_hangover_11.16")); fail(); }
        catch (IOException expected) { assertEquals("rootfs_configuration_prepare_required", expected.getMessage()); }
    }
}
