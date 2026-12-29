package com.termux.ui.wine.runtime;

import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.components.install.ComponentMaintenance;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.ProotBindingStore;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ZinkComponentsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String ID = ZinkComponents.DEFAULT_ID;
    private static final String SHA = String.join("", Collections.nCopies(64, "a"));

    @Test public void backendMismatchCannotBeSavedOrSilentlyRewriteTheCurrentProfile() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            File directory = temp.newFolder();
            FileRuntimeProfileRepository store = new FileRuntimeProfileRepository(directory);
            RuntimeProfile turnip = profile(backend, false, "native-turnip-v6.5", Collections.singletonMap(ZinkComponents.KEY, ID));
            store.save(turnip);
            byte[] original = Files.readAllBytes(new File(directory, "game.properties").toPath());
            String[][] mismatches = {{"native-turnip-v6.5", ZinkComponents.VORTEK_ID}, {VortekComponents.ID, ID}};
            for (String[] pair : mismatches) {
                RuntimeProfile wrong = profile(backend, false, pair[0],
                    Collections.singletonMap(ZinkComponents.KEY, pair[1]), "shared-dxvk-verteck-1.10.3");
                assertEquals("zink_selection_invalid", assertThrows(IllegalArgumentException.class,
                    () -> store.save(wrong)).getMessage());
                assertArrayEquals(original, Files.readAllBytes(new File(directory, "game.properties").toPath()));
            }
            RuntimeProfile vortek = profile(backend, backend == GameRuntimeBackendType.ROOTFS_PROOT,
                VortekComponents.ID, Collections.singletonMap(ZinkComponents.KEY, ZinkComponents.VORTEK_ID),
                "shared-dxvk-verteck-1.10.3");
            store.save(vortek);
            assertEquals(ZinkComponents.VORTEK_ID, ZinkComponents.selected(store.find("game").get()));
            ProotComponentBinding binding = new ProotComponentBinding(ZinkComponents.VORTEK_ID, 1, SHA,
                "/private/vortek-zink", "", "/opt/games-runtime/" + ZinkComponents.VORTEK_ID, ProotComponentBinding.Role.ZINK);
            assertEquals(ZinkComponents.VORTEK_ID, binding.getComponentId());
        }
    }

    @Test public void vortekPayloadUsesItsOwnMetadataAndDoesNotRequireTheTurnipGalliumLibrary() throws Exception {
        File root = temp.newFolder(); payload(root);
        new File(root, "lib/libgallium-27.0.0-devel.so").delete();
        File build = new File(root, "share/build.properties");
        String metadata = new String(Files.readAllBytes(build.toPath()), "UTF-8")
            .replace(ID, ZinkComponents.VORTEK_ID)
            .replace("406c855703729224ee9eb2cbe9334f687167f99d", "c096106587dda93e7d80ebef08a61702556c14a9")
            .replace("version=27.0.0-devel", "version=24.1.7");
        Files.write(build.toPath(), metadata.getBytes("UTF-8")); manifest(root);
        ZinkComponents.validatePayload(root, ZinkComponents.VORTEK_ID);
        assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID));
    }

    @Test public void actualVortekZinkCandidatePassesTheInstallerContract() throws Exception {
        String path = System.getProperty("zink.vortek.payload");
        Assume.assumeNotNull(path);
        ZinkComponents.validatePayload(new File(path), ZinkComponents.VORTEK_ID);
    }

    @Test public void publishedCatalogOffersTheVerifiedPayloadForBothBackends() throws Exception {
        com.termux.ui.components.index.ComponentIndex index;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
            index = new com.termux.ui.components.index.ComponentIndexParser().parse(input);
        }
        com.termux.ui.components.index.ComponentDescriptor entry = index.find(ID).get();
        assertEquals(5903020L, entry.getSize());
        assertEquals("553643c35e6e6686a18c62024bce5238a6226d24b01a175687265e96cbc70014", entry.getSha256());
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (RuntimeTranslator translator : new RuntimeTranslator[]{RuntimeTranslator.BOX64, RuntimeTranslator.HANGOVER}) {
                assertTrue(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.ZINK, backend, translator));
                assertFalse(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.TURNIP, backend, translator));
                assertEquals(ID, RuntimeComponentVersions.catalogSelectionId(entry, CustomRuntimeComponent.Kind.ZINK, backend));
            }
        }
    }

    @Test public void currentSelectionIsExplicitAndNonTurnipDoesNotInheritZink() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            RuntimeProfile missing = profile(backend, false, "native-turnip-v6.5", Collections.emptyMap());
            assertEquals("zink_selection_required", assertThrows(IllegalArgumentException.class,
                () -> ZinkComponents.selected(missing)).getMessage());
            File directory = temp.newFolder();
            FileRuntimeProfileRepository store = new FileRuntimeProfileRepository(directory);
            assertThrows(IllegalArgumentException.class, () -> store.save(missing));
            RuntimeProfile selected = profile(backend, false, "native-turnip-v6.5", Collections.singletonMap(ZinkComponents.KEY, ID));
            store.save(selected);
            assertEquals(ID, ZinkComponents.selected(store.find("game").get()));
            assertTrue(ZinkComponents.enabled(selected));
            for (String invalid : new String[]{ZinkComponents.DISABLED, "mesa-zink-unknown"}) {
                assertEquals("zink_selection_invalid", assertThrows(IllegalArgumentException.class,
                    () -> profile(backend, false, "native-turnip-v6.5", Collections.singletonMap(ZinkComponents.KEY, invalid))).getMessage());
            }
            assertThrows(IllegalArgumentException.class, () -> profile(backend, false,
                "native-turnip-v6.5", Collections.singletonMap(ZinkComponents.KEY, "")));
            File saved = new File(directory, "game.properties");
            byte[] valid = Files.readAllBytes(saved.toPath());
            Files.write(saved.toPath(), new String(valid, "UTF-8").replace(ID, "disabled").getBytes("UTF-8"));
            assertThrows(IOException.class, () -> store.find("game"));
            assertArrayEquals(new String(valid, "UTF-8").replace(ID, "disabled").getBytes("UTF-8"), Files.readAllBytes(saved.toPath()));
            assertFalse(ZinkComponents.enabled(profile(backend, false, "mesa-virgl-24.0.0-devel", Collections.singletonMap(ZinkComponents.KEY, ID))));
        }
    }

    @Test public void newTurnipPresetsAndVersionMenuUseCuratedIdentity() {
        for (RuntimeProfilePreset preset : new RuntimeProfilePreset[]{RuntimeProfilePreset.RECOMMENDED, RuntimeProfilePreset.STABLE}) {
            assertEquals(ID, ZinkComponents.selected(RuntimeProfilePresets.create("game", preset)));
        }
        assertFalse(ZinkComponents.enabled(RuntimeProfilePresets.create("game", RuntimeProfilePreset.COMPATIBILITY)));
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            assertTrue(RuntimeComponentVersions.supports(CustomRuntimeComponent.Kind.ZINK, backend));
            assertFalse(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.ZINK, backend, RuntimeTranslator.HANGOVER));
        }
    }

    @Test public void dependencySelectionIsIndependentOfD3dAndHangoverNeverAddsBox64() {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (boolean hangover : new boolean[]{false, true}) {
                if (hangover && backend != GameRuntimeBackendType.ROOTFS_PROOT) continue;
                String builtin = backend == GameRuntimeBackendType.ROOTFS_PROOT ? "rootfs-wined3d" : "wined3d";
                String[] wrappers = backend == GameRuntimeBackendType.ROOTFS_PROOT
                    ? new String[]{builtin, "shared-dxvk-2.7.1"}
                    : new String[]{builtin, "shared-dxvk-2.7.1", "native-vkd3d"};
                for (String dx : wrappers) {
                    RuntimeProfile profile = profile(backend, hangover, "native-turnip-v6.5", Collections.singletonMap(ZinkComponents.KEY, ID), dx);
                    Set<String> ids = backend == GameRuntimeBackendType.ROOTFS_PROOT
                        ? new ProotDependencyResolver().requiredComponentIds(profile, null)
                        : new GlibcTermuxBoxBackend().requiredComponentIds(profile);
                    assertTrue(ids.contains(ID));
                    assertTrue(ids.contains("native-turnip-v6.5"));
                    assertEquals(!hangover, ids.stream().anyMatch(x -> x.startsWith("rootfs_box64_") || x.startsWith("glibc_box64_")));
                }
                RuntimeProfile virgl = profile(backend, hangover, "mesa-virgl-24.0.0-devel", Collections.emptyMap());
                Set<String> ids = backend == GameRuntimeBackendType.ROOTFS_PROOT
                    ? new ProotDependencyResolver().requiredComponentIds(virgl, null)
                    : new GlibcTermuxBoxBackend().requiredComponentIds(virgl);
                assertFalse(ids.contains(ID));
            }
        }
    }

    @Test public void frozenZinkRoleRoundTripsIndependentlyAndRejectsTurnipOrPartialRoot() throws Exception {
        ProotComponentBinding zink = new ProotComponentBinding(ID, 1, SHA, "/private/source", "", "/opt/games-runtime/" + ID, ProotComponentBinding.Role.ZINK);
        ProotBindingSnapshot snapshot = new ProotBindingSnapshot("rootfs_hangover_11.16", "rootfs-wined3d", RuntimeTranslator.HANGOVER, "", SHA, Collections.singletonList(zink));
        ProotBindingStore store = new ProotBindingStore(temp.newFolder());
        store.write("container", snapshot);
        assertEquals(ProotComponentBinding.Role.ZINK, store.read("container").getBindings().get(0).getRole());
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding("native-turnip-v6.5", 1, SHA, "/private/source", "", "/opt/games-runtime/" + ID, ProotComponentBinding.Role.ZINK));
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding(ID, 1, SHA, "/private/source", "lib", "/opt/games-runtime/" + ID + "/lib", ProotComponentBinding.Role.ZINK));
    }

    @Test public void payloadValidationChecksManifestArchitectureMetadataAndExtraFiles() throws Exception {
        File root = temp.newFolder(); payload(root);
        ZinkComponents.validatePayload(root, ID);
        File gl = new File(root, "lib/libGL.so.1");
        byte[] good = Files.readAllBytes(gl.toPath()), bad = good.clone(); bad[18] = 62;
        Files.write(gl.toPath(), bad); manifest(root);
        assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID));
        Files.write(gl.toPath(), good); manifest(root);
        Files.write(gl.toPath(), bad);
        assertTrue(assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID)).getMessage().contains("digest_mismatch"));
        Files.write(gl.toPath(), good); manifest(root);
        File extra = new File(root, "unexpected"); Files.write(extra.toPath(), new byte[]{1});
        assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID)); extra.delete();
        File metadata = new File(root, "share/build.properties");
        Files.write(metadata.toPath(), new String(Files.readAllBytes(metadata.toPath()), "UTF-8").replace("architecture=aarch64", "architecture=x86_64").getBytes("UTF-8")); manifest(root);
        assertTrue(assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID)).getMessage().contains("metadata_mismatch"));
    }

    @Test public void symbolicLibraryAndManifestEscapeNeverBecomeValidPayloads() throws Exception {
        File root = temp.newFolder(); payload(root);
        File gl = new File(root, "lib/libGL.so.1"); gl.delete();
        Files.createSymbolicLink(gl.toPath(), new File(root, "lib/libvulkan.so.1").toPath());
        assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID));
        Files.write(new File(root, "SHA256SUMS").toPath(), (SHA + "  lib/../../escape\n").getBytes("UTF-8"));
        assertThrows(IOException.class, () -> ZinkComponents.validatePayload(root, ID));
    }

    @Test public void uninstallOwnsOnlySelectedComponentNotTurnipOrWinePrefix() throws Exception {
        File files = temp.newFolder();
        File zink = OpenGLComponents.publishedDirectory(files, ID); payload(zink);
        File turnip = new File(zink.getParentFile(), "native-turnip-v6.5/keep"); turnip.getParentFile().mkdirs(); Files.write(turnip.toPath(), new byte[]{2});
        File prefix = new File(files, "front/wine/container/saved-data"); prefix.getParentFile().mkdirs(); Files.write(prefix.toPath(), new byte[]{3});
        new ComponentMaintenance(files).uninstall(ID);
        assertFalse(zink.exists()); assertTrue(turnip.isFile()); assertTrue(prefix.isFile());
    }

    private RuntimeProfile profile(GameRuntimeBackendType backend, boolean hangover, String graphics, Map<String, String> env) {
        return profile(backend, hangover, graphics, env,
            backend == GameRuntimeBackendType.ROOTFS_PROOT ? "rootfs-wined3d" : "wined3d");
    }

    private RuntimeProfile profile(GameRuntimeBackendType backend, boolean hangover, String graphics, Map<String, String> env, String dx) {
        boolean proot = backend == GameRuntimeBackendType.ROOTFS_PROOT;
        return new RuntimeProfile("game", proot ? (hangover ? "rootfs_hangover_11.16" : "rootfs_wine_10.0") : "glibc_wine_10.0",
            graphics, dx, "pulseaudio", "1280x720", "INTERMEDIATE", env,
            "xinput", LaunchExecutionMode.APP_SHELL, Collections.emptyMap(), backend, proot ? "ubuntu-26.04-games-rootfs" : "", "container");
    }

    static void payload(File root) throws Exception {
        for (String name : new String[]{"lib/libGL.so.1", "lib/libgallium-27.0.0-devel.so", "lib/dri/zink_dri.so", "lib/libvulkan.so.1", "native/lib/libxcb.so.1", "lib/libGLX_mesa.so.0", "lib/libEGL_mesa.so.0", "lib/libEGL.so.1", "lib/libGLX.so.0", "lib/libOpenGL.so.0", "lib/libGLdispatch.so.0"}) {
            File file = new File(root, name); file.getParentFile().mkdirs(); byte[] elf = new byte[64];
            elf[0]=0x7f; elf[1]='E'; elf[2]='L'; elf[3]='F'; elf[4]=2; elf[5]=1; elf[18]=(byte)183;
            Files.write(file.toPath(), elf);
        }
        File license = new File(root, "share/licenses/mesa.txt"); license.getParentFile().mkdirs(); Files.write(license.toPath(), "license".getBytes("UTF-8"));
        Files.write(new File(root, "share/licenses/native-libxcb.txt").toPath(), "license".getBytes("UTF-8"));
        Files.write(new File(root, "share/build.properties").toPath(), ("componentId="+ID+"\narchitecture=aarch64\nlibc=glibc\nminimumGlibc=2.38\nsourceCommit=406c855703729224ee9eb2cbe9334f687167f99d\nversion=27.0.0-devel\ngalliumDrivers=zink\nllvm=disabled\nglvnd=enabled\negl=enabled\nglx=dri\nnativeXcbVersion=1.17.0\nnativeXcbSocketPrefix=/data/data/com.termux/files/usr/tmp/.X11-unix/X\nnativeXcbSourceSha256=2c69287424c9e2128cb47ffe92171e10417041ec2963bceafb65cb3fcf8f0b85\n").getBytes("UTF-8"));
        File egl = new File(root, "share/glvnd/egl_vendor.d/50_mesa.json"); egl.getParentFile().mkdirs();
        Files.write(egl.toPath(), "{}".getBytes("UTF-8"));
        manifest(root);
    }
    private static void manifest(File root) throws Exception {
        List<Path> paths = new ArrayList<>();
        try (java.util.stream.Stream<Path> stream = Files.walk(root.toPath())) {
            stream.filter(Files::isRegularFile).filter(p -> !p.getFileName().toString().equals("SHA256SUMS")).sorted().forEach(paths::add);
        }
        StringBuilder text = new StringBuilder();
        for (Path path : paths) {
            for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))) text.append(String.format(Locale.ROOT, "%02x", b & 255));
            text.append("  ").append(root.toPath().relativize(path)).append('\n');
        }
        Files.write(new File(root, "SHA256SUMS").toPath(), text.toString().getBytes("UTF-8"));
    }
}
