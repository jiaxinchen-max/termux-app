package com.termux.ui.wine.service;

import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.wine.domain.*;
import com.termux.ui.domain.LaunchExecutionMode;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static com.termux.ui.components.install.RestoredComponentFixture.*;
import static org.junit.Assert.*;

public class RootfsHostComponentPreparerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final String id = "virglrenderer-host-1.1.1-5";

    @Test public void box64AndArmHangoverPublishTheExactLocalHostOnceAndReuseItOnRestart() throws Exception {
        for (String wine : new String[]{"rootfs_wine_10.0", "rootfs_hangover_11.16"}) {
            File files = temp.newFolder(), source = restore(files, id); hostPayload(source);
            List<String> activations = new ArrayList<>(); boolean[] ready = {false};
            RootfsHostComponentPreparer preparer = new RootfsHostComponentPreparer(files, "parent",
                new RootfsHostComponentPreparer.Commands() {
                    public boolean available(InstalledComponent c) {
                        assertEquals(id, c.getPackageName()); assertEquals(source, c.getDirectory()); return ready[0];
                    }
                    public void activate(String selected) { activations.add(selected); ready[0] = true; }
                });
            preparer.ensure(profile(wine)); preparer.ensure(profile(wine));
            assertEquals(Collections.singletonList(id), activations);
        }
    }

    @Test public void missingLocalPayloadCannotBeReplacedByAnUnrelatedHostOrNetwork() throws Exception {
        File files = temp.newFolder(), source = restore(files, id); hostPayload(source);
        Files.delete(new File(source, "lib/libvirglrenderer.so").toPath());
        RootfsHostComponentPreparer preparer = new RootfsHostComponentPreparer(files, "parent",
            new RootfsHostComponentPreparer.Commands() {
                public boolean available(InstalledComponent c) { throw new AssertionError("Validate local payload first"); }
                public void activate(String selected) { throw new AssertionError("Do not activate damaged source"); }
            });
        assertThrows(IOException.class, () -> preparer.ensure(id));
    }

    @Test public void activationFailureAndFalseSuccessBothStopPreparation() throws Exception {
        for (boolean throwsError : new boolean[]{true, false}) {
            File files = temp.newFolder(); hostPayload(restore(files, id));
            RootfsHostComponentPreparer preparer = new RootfsHostComponentPreparer(files, "parent",
                new RootfsHostComponentPreparer.Commands() {
                    public boolean available(InstalledComponent c) { return false; }
                    public void activate(String selected) throws IOException {
                        if (throwsError) throw new IOException("publication_failed");
                    }
                });
            assertEquals(throwsError ? "publication_failed" : "runtime_activation_failed:" + id,
                assertThrows(IOException.class, () -> preparer.ensure(id)).getMessage());
        }
    }

    private RuntimeProfile profile(String wine) {
        return new RuntimeProfile("game", wine, "mesa-virgl-24.0.0-devel", "rootfs-wined3d", "pulseaudio",
            "1280x720", "INTERMEDIATE", Collections.singletonMap(OpenGLComponents.HOST_KEY, id),
            "xinput", LaunchExecutionMode.APP_SHELL, Collections.emptyMap(), GameRuntimeBackendType.ROOTFS_PROOT,
            "ubuntu-26.04-games-rootfs", "container");
    }
}
