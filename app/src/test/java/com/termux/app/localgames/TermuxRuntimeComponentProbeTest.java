package com.termux.app.localgames;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class TermuxRuntimeComponentProbeTest {

    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void box64MetadataRequiresItsExactExecutableAndNeverTheSharedBinary() throws Exception {
        File files = temporary.newFolder("files");
        installMetadata(files, "opt/package-manager/installed", "glibc_box64_0.2.8", "10");
        installMetadata(files, "opt/package-manager/installed", "glibc_box64_0.4.4", "1");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("glibc_box64_0.2.8"));
        assertFalse(probe.isAvailable("glibc_box64_0.4.4"));

        write(new File(files, "usr/glibc/bin/box64"), "shared-binary");
        assertFalse(probe.isAvailable("glibc_box64_0.2.8"));
        assertFalse(probe.isAvailable("glibc_box64_0.4.4"));
        File old = new File(files, "usr/glibc/components/glibc_box64_0.2.8/bin/box64");
        write(old, "old");
        assertFalse(probe.isAvailable("glibc_box64_0.2.8"));
        assertTrue(old.setExecutable(true, false));
        assertTrue(probe.isAvailable("glibc_box64_0.2.8"));
        assertTrue(probe.isAvailable("glibc_box64_0.2.8", 10));
        assertTrue(probe.isAvailable("glibc_box64_0.2.8", 9));
        assertFalse(probe.isAvailable("glibc_box64_0.4.4"));
        File newer = new File(files, "usr/glibc/components/glibc_box64_0.4.4/bin/box64");
        write(newer, "new");
        assertTrue(newer.setExecutable(true, false));
        assertTrue(probe.isAvailable("glibc_box64_0.4.4", 1));
        assertTrue(newer.delete());
        assertFalse(probe.isAvailable("glibc_box64_0.4.4"));
        assertTrue(probe.isAvailable("glibc_box64_0.2.8"));
    }

    @Test public void box64038RequiresItsOwnInstalledExecutable() throws Exception {
        File files = temporary.newFolder("box64038");
        installMetadata(files, "termux-box/package-manager/installed", "glibc_box64_0.3.8", "1");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);
        File other = new File(files, "usr/glibc/components/glibc_box64_0.4.4/bin/box64");
        write(other, "other"); assertTrue(other.setExecutable(true, false));
        assertFalse(probe.isAvailable("glibc_box64_0.3.8"));
        File selected = new File(files, "usr/glibc/components/glibc_box64_0.3.8/bin/box64");
        write(selected, "0.3.8"); assertTrue(selected.setExecutable(true, false));
        assertTrue(probe.isAvailable("glibc_box64_0.3.8"));
        assertTrue(selected.delete());
        assertFalse(probe.isAvailable("glibc_box64_0.3.8"));
    }

    @Test
    public void recognizesCurrentMetadataAndWineCapability() throws Exception {
        File files = temporary.newFolder("files");
        installMetadata(files, "termux-box/package-manager/installed",
            "glibc_wine_9.3-vanilla", "1");
        write(new File(files, "usr/glibc/glibc_wine_9.3-vanilla/bin/wine"), "binary");

        assertTrue(new TermuxRuntimeComponentProbe(files)
            .isAvailable("glibc_wine_9.3-vanilla"));
    }

    @Test
    public void recognizesGlibcProtonBuildsLikeWineBuilds() throws Exception {
        File files = temporary.newFolder("proton-files");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        installMetadata(files, "termux-box/package-manager/installed",
            "glibc_proton_11.0", "1");
        assertFalse(probe.isAvailable("glibc_proton_11.0"));
        write(new File(files, "usr/glibc/glibc_proton_11.0/bin/wine"), "binary");
        assertTrue(probe.isAvailable("glibc_proton_11.0"));
    }

    @Test
    public void recognizesOfficialTermuxGlibcRuntimeWithoutComponentMetadata() throws Exception {
        File files = temporary.newFolder("glibc-files");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("termux-glibc"));
        write(new File(files, "usr/glibc/lib/ld-linux-aarch64.so.1"), "loader");
        write(new File(files, "usr/glibc/lib/libc.so.6"), "libc");
        File runner = new File(files, "usr/bin/grun");
        write(runner, "runner");
        assertTrue(runner.setExecutable(true, false));
        File xrandr = new File(files, "usr/glibc/lib/libXrandr.so.2");
        write(xrandr, "xrandr");

        for (String tool : new String[] {"zip", "unzip", "tar", "gzip", "bzip2", "xz", "zstd"}) {
            File command = new File(files, "usr/bin/" + tool);
            write(command, "tool");
            assertTrue(command.setExecutable(true, false));
        }

        // Wine's X11 driver also needs libX11/libXrender/FreeType to render a visible
        // window; the base loader alone is not a ready runtime.
        assertFalse(probe.isAvailable("termux-glibc"));
        write(new File(files, "usr/glibc/lib/libX11.so.6"), "x11");
        write(new File(files, "usr/glibc/lib/libXrender.so.1"), "xrender");
        assertFalse(probe.isAvailable("termux-glibc"));
        write(new File(files, "usr/glibc/lib/libfreetype.so.6"), "freetype");
        String[] gameLibraries = {"libvulkan.so", "libvulkan.so.1", "libxshmfence.so.1",
            "libpulse.so.0", "libasound.so.2"};
        for (String name : gameLibraries) write(new File(files, "usr/glibc/lib/" + name), "library");
        assertFalse(probe.isAvailable("termux-glibc"));
        File python = new File(files, "usr/bin/python");
        write(python, "python");
        assertTrue(python.setExecutable(true, false));
        assertFalse("Without 7z Native driver preparation cannot complete", probe.isAvailable("termux-glibc"));
        File sevenZip = new File(files, "usr/bin/7z");
        write(sevenZip, "sevenZip");
        assertTrue(sevenZip.setExecutable(false, false));
        assertFalse("A non-executable 7z cannot satisfy the prerequisite", probe.isAvailable("termux-glibc"));
        assertTrue(sevenZip.setExecutable(true, false));
        assertFalse(probe.isAvailable("termux-glibc"));
        write(new File(files, "usr/glibc/termux-box/run/wine-zh-cn-locale-v1"), "ready");
        write(new File(files, "usr/glibc/lib/locale/zh_CN.utf8/LC_CTYPE"), "utf8");
        File gbk = new File(files, "usr/glibc/lib/locale/zh_CN.gbk/LC_CTYPE");
        write(gbk, "");
        assertFalse("A stale marker with empty GBK data is not ready", probe.isAvailable("termux-glibc"));
        write(gbk, "gbk");
        assertTrue(probe.isAvailable("termux-glibc"));
        for (String name : gameLibraries) {
            File library = new File(files, "usr/glibc/lib/" + name);
            assertTrue(library.delete());
            assertFalse(name, probe.isAvailable("termux-glibc"));
            write(library, "");
            assertFalse(name, probe.isAvailable("termux-glibc"));
            assertTrue(library.delete());
            assertTrue(library.mkdir());
            assertFalse(name, probe.isAvailable("termux-glibc"));
            assertTrue(library.delete());
            File target = new File(library.getParentFile(), name + ".fixture");
            java.nio.file.Files.createSymbolicLink(library.toPath(), target.toPath().getFileName());
            assertFalse(name, probe.isAvailable("termux-glibc"));
            write(target, "library");
            assertTrue(name, probe.isAvailable("termux-glibc"));
        }
        assertTrue(xrandr.delete());
        assertFalse("Without XRandR the base runtime is incomplete", probe.isAvailable("termux-glibc"));
        assertTrue(xrandr.mkdir());
        assertFalse("A directory cannot satisfy XRandR", probe.isAvailable("termux-glibc"));
        assertTrue(xrandr.delete());
        write(xrandr, "");
        assertFalse("An empty XRandR file is not ready", probe.isAvailable("termux-glibc"));
        write(xrandr, "xrandr");
        assertTrue(probe.isAvailable("termux-glibc"));
        assertTrue(probe.isAvailable("termux-glibc", 1));
        for (String tool : new String[] {"7z", "zip", "unzip", "tar", "gzip", "bzip2", "xz", "zstd"}) {
            File command = new File(files, "usr/bin/" + tool);
            assertTrue(command.delete());
            assertFalse(tool, probe.isAvailable("termux-glibc"));
            write(command, "");
            assertTrue(command.setExecutable(true, false));
            assertFalse(tool, probe.isAvailable("termux-glibc"));
            write(command, "tool");
            assertTrue(command.setExecutable(false, false));
            assertFalse(tool, probe.isAvailable("termux-glibc"));
            assertTrue(command.setExecutable(true, false));
            assertTrue(tool, probe.isAvailable("termux-glibc"));
        }
    }

    @Test
    public void rejectsIncompleteMetadataAndInvalidId() throws Exception {
        File files = temporary.newFolder("files");
        File installed = new File(files,
            "usr/glibc/opt/package-manager/installed");
        write(new File(installed, "glibc_scripts_29"), "28\n");
        new File(files, "usr/glibc/opt/scripts").mkdirs();
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("glibc_scripts_29"));
        assertFalse(probe.isAvailable("../scripts"));
    }

    @Test
    public void recognizesTermuxProotDistroBuilderCapability() throws Exception {
        File files = temporary.newFolder("builder-files");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("proot-distro"));
        write(new File(files, "usr/bin/proot-distro"), "#!/data/data/com.termux/files/usr/bin/sh\n");
        assertTrue(probe.isAvailable("proot-distro"));
    }

    @Test
    public void virglServerRequiresExecutablePayload() throws Exception {
        File files = temporary.newFolder("virgl-files");
        File server = new File(files,
            "usr/glibc/opt/virgl/libvirgl_test_server.so");
        write(server, "binary");
        server.setExecutable(false, false);
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("virgl-server"));
        assertTrue(server.setExecutable(true, false));
        assertTrue(probe.isAvailable("virgl-server"));
    }

    @Test
    public void onlyTheInstalledTurnipVariantIsAvailableWithoutRevisionMatching() throws Exception {
        File files = temporary.newFolder("turnip-files");
        installMetadata(files, "termux-box/package-manager/installed", "turnip", "8");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("native-turnip-v6.5", 99));

        // The catalog release only contains .7z-bundled driver builds; extraction happens later
        // in bootstrap_termux_box.sh with the real `7z` binary, so activation only requires the
        // bundle directory to be published, not an already-extracted driver.
        write(new File(files, "usr/glibc/opt/libs/mesa/turnip-v6.5.7z"), "bundle");
        assertTrue(probe.isAvailable("native-turnip-v6.5", 99));
        assertFalse(probe.isAvailable("native-turnip-v4"));
    }

    @Test
    public void x11BridgeRequiresLauncherAndEmbeddedLoader() throws Exception {
        File files = temporary.newFolder("x11-files");
        File launcher = new File(files, "usr/bin/termux-x11");
        write(launcher, "#!/data/data/com.termux/files/usr/bin/sh\n");
        assertTrue(launcher.setExecutable(true, false));
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);

        assertFalse(probe.isAvailable("termux-x11"));
        write(new File(files, "usr/libexec/termux-x11/loader.apk"), "apk");
        assertTrue(probe.isAvailable("termux-x11"));
    }

    @Test
    public void xloriePackageRequiresTheExecutableXlorie() throws Exception {
        File files = temporary.newFolder("xlorie-files");
        TermuxRuntimeComponentProbe probe = new TermuxRuntimeComponentProbe(files);
        assertFalse(probe.isAvailable("libxserver"));

        File xlorie = new File(files, "usr/bin/Xlorie");
        write(xlorie, "elf");
        assertFalse("a non-executable file is not an installed server", probe.isAvailable("libxserver"));
        assertTrue(xlorie.setExecutable(true, false));
        assertFalse("the executable alone does not prove protocol readiness", probe.isAvailable("libxserver"));
        write(new File(files, "usr/lib/libtermux-render.so"), "elf");
        write(new File(files, "usr/share/libxserver/protocol-version"), "2\n");
        write(new File(files, "usr/share/termux-render/protocol-version"), "2\n");
        assertTrue(probe.isAvailable("libxserver"));
        write(new File(files, "usr/share/termux-render/protocol-version"), "1\n");
        assertFalse("mismatched bridge is rejected", probe.isAvailable("libxserver"));
        // The legacy launcher is independent of it.
        assertFalse(probe.isAvailable("termux-x11"));
    }

    private static void installMetadata(File files, String relativeRoot,
                                        String componentId, String version) throws IOException {
        File root = new File(files, "usr/glibc/" + relativeRoot);
        write(new File(root, componentId), version + "\n");
        write(new File(root, componentId + "_lists"), "glibc/example\n");
        write(new File(root, componentId + "_md5"), "digest  glibc/example\n");
    }

    private static void write(File file, String value) throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir failed");
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(value.getBytes(StandardCharsets.UTF_8));
        }
    }
}
