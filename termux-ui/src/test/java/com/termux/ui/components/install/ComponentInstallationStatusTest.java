package com.termux.ui.components.install;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.wine.runtime.NativeTurnipVersions;
import java.io.File;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static com.termux.ui.components.install.RestoredComponentFixture.*;
import static org.junit.Assert.*;

public class ComponentInstallationStatusTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void restoredWineBox64AndGraphicsAreInstalledWithoutHostPublication() throws Exception {
        File files = temp.newFolder();
        for (String id : new String[]{"glibc_wine_9.3-vanilla", "glibc_box64_0.2.8",
                "shared-dxvk-gplasync-2.7.1-1", "virglrenderer-host-1.1.1-5", NativeTurnipVersions.MESA_27}) {
            File root = restore(files, id);
            assertFalse(available(files, id));
            File required;
            if (id.startsWith("glibc_wine_")) {
                required = new File(root, "glibc/" + id + "/bin/wine"); write(required, "wine");
            } else if (id.startsWith("glibc_box64_")) {
                required = new File(root, "glibc/bin/box64"); write(required, "box64");
            } else if (id.startsWith("shared-dxvk")) {
                dxvkPayload(root); required = new File(root, "x32/d3d11.dll");
            } else if (id.startsWith("virglrenderer")) {
                hostPayload(root); required = new File(root, "bin/virgl_test_server");
            } else {
                required = new File(root, "lib/libvulkan_freedreno.so"); elf(required);
                write(new File(root, "lib/vulkan-api-version"), "1.3.0\n");
            }
            assertTrue(id, available(files, id));
            assertFalse(new File(files, "usr/glibc").exists());
            Files.delete(required.toPath());
            assertFalse("Missing required payload: " + id, available(files, id));
        }
    }

    @Test public void wrongIdentityAndExternalWineSymlinkAreNotInstallations() throws Exception {
        File files = temp.newFolder(); String id = "glibc_wine_9.3-vanilla";
        File root = restore(files, id), external = temp.newFile(); write(external, "outside");
        File wine = new File(root, "glibc/" + id + "/bin/wine"); wine.getParentFile().mkdirs();
        Files.createSymbolicLink(wine.toPath(), external.toPath());
        assertFalse(available(files, id));
        ComponentDescriptor other = index().find("glibc_wine_10.0").get();
        assertFalse(ComponentInstallationStatus.isInstalled(other, reader(files).read(id).getActive().get()));
    }

    private boolean available(File files, String id) throws Exception {
        return ComponentInstallationStatus.isInstalled(index().find(id).get(), reader(files).read(id).getActive().orElse(null));
    }
    private ComponentInstallationReader reader(File files) {
        return new ComponentInstallationReader(new ComponentStoragePaths(files).getInstallDirectory());
    }
}
