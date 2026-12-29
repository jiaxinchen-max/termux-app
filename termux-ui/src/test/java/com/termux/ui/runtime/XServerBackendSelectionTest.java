package com.termux.ui.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;
import com.termux.ui.wine.runtime.RootfsProotBackend;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class XServerBackendSelectionTest {

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private GameStoragePaths paths() {
        return new GameStoragePaths(temporaryFolder.getRoot());
    }

    private void writeMarker(String content) throws IOException {
        File marker = paths().getXServerBackendMarker();
        assertTrue(marker.getParentFile().isDirectory() || marker.getParentFile().mkdirs());
        try (FileWriter writer = new FileWriter(marker)) { writer.write(content); }
    }

    @Test
    public void defaultsToLegacyWhenNothingWasChosen() {
        assertEquals(XServerBackendType.LEGACY_IN_PROCESS, XServerBackendSelection.read(paths()));
        assertEquals(XServerBackendType.LEGACY_IN_PROCESS, XServerBackendSelection.read(null));
        assertEquals("termux-x11", XServerBackendSelection.hostCapabilityId(paths()));
    }

    @Test
    public void persistsTheChoiceAndFlipsBack() throws Exception {
        XServerBackendSelection.write(paths(), XServerBackendType.LIBXSERVER_EXTERNAL);
        assertEquals(XServerBackendType.LIBXSERVER_EXTERNAL, XServerBackendSelection.read(paths()));
        assertEquals("libxserver", XServerBackendSelection.hostCapabilityId(paths()));
        assertEquals("libxserver\n", new String(java.nio.file.Files.readAllBytes(
            paths().getXServerBackendMarker().toPath())));

        XServerBackendSelection.write(paths(), XServerBackendType.LEGACY_IN_PROCESS);
        assertEquals(XServerBackendType.LEGACY_IN_PROCESS, XServerBackendSelection.read(paths()));
        assertFalse(new File(paths().getRuntimeDirectory(), "x-server-backend.tmp").exists());
    }

    @Test
    public void invalidSelectionIsRejectedWithoutChangingBackend() throws Exception {
        for (String value : new String[]{"wayland\n", "", "xlorie\n"}) {
            writeMarker(value);
            org.junit.Assert.assertThrows(IllegalArgumentException.class,
                () -> XServerBackendSelection.read(paths()));
        }
        writeMarker(new String(new char[65]).replace('\0', 'x'));
        org.junit.Assert.assertThrows(IllegalStateException.class,
            () -> XServerBackendSelection.read(paths()));
    }

    @Test
    public void markerIsTolerantOfSurroundingWhitespace() throws Exception {
        writeMarker("  libxserver \n");
        assertEquals(XServerBackendType.LIBXSERVER_EXTERNAL, XServerBackendSelection.read(paths()));
    }

    @Test
    public void bothBackendsAskForTheSelectedServersCapability() throws Exception {
        RuntimeProfile glibc = new RuntimeProfile("game-1", "glibc_wine_9.3-vanilla", "virgl",
            "dxvk", "pulseaudio", "1280x720", "INTERMEDIATE", Collections.emptyMap(), "xinput",
            LaunchExecutionMode.APP_SHELL, Collections.emptyMap(),
            GameRuntimeBackendType.GLIBC_TERMUX_BOX, "");
        RuntimeProfile rootfs = new RuntimeProfile("game-1", "rootfs_hangover_11.16",
            "rootfs-llvmpipe", "rootfs-wined3d", "pulseaudio", "1280x720", "INTERMEDIATE",
            Collections.emptyMap(), "xinput", LaunchExecutionMode.APP_SHELL, Collections.emptyMap(),
            GameRuntimeBackendType.ROOTFS_PROOT, "ubuntu-26.04-games-rootfs", "container-game-1");

        Set<String> legacyGlibc = new GlibcTermuxBoxBackend().requiredHostCapabilityIds(glibc, paths());
        Set<String> legacyRootfs = new RootfsProotBackend().requiredHostCapabilityIds(rootfs, paths());
        assertTrue(legacyGlibc.contains("termux-x11") && !legacyGlibc.contains("libxserver"));
        assertTrue(legacyRootfs.contains("termux-x11") && !legacyRootfs.contains("libxserver"));

        XServerBackendSelection.write(paths(), XServerBackendType.LIBXSERVER_EXTERNAL);
        Set<String> xlorieGlibc = new GlibcTermuxBoxBackend().requiredHostCapabilityIds(glibc, paths());
        Set<String> xlorieRootfs = new RootfsProotBackend().requiredHostCapabilityIds(rootfs, paths());
        assertTrue(xlorieGlibc.contains("libxserver") && !xlorieGlibc.contains("termux-x11"));
        assertTrue(xlorieRootfs.contains("libxserver") && !xlorieRootfs.contains("termux-x11"));
        // Everything else a launch needs is unchanged by the choice.
        assertTrue(xlorieGlibc.contains("termux-glibc"));
        assertTrue(xlorieRootfs.contains("proot"));
        assertFalse(xlorieRootfs.contains("proot-distro"));
        // The path-less overloads keep describing the legacy server.
        assertTrue(new GlibcTermuxBoxBackend().requiredHostCapabilityIds(glibc).contains("termux-x11"));
        assertTrue(new RootfsProotBackend().requiredHostCapabilityIds(rootfs).contains("termux-x11"));
    }
}
