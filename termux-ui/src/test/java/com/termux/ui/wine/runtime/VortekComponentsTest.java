package com.termux.ui.wine.runtime;

import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.components.install.ComponentMaintenance;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.runtime.XServerBackendSelection;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class VortekComponentsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String ID = VortekComponents.ID;
    private static final String SHA = String.join("", Collections.nCopies(64, "a"));

    @Test public void candidateCatalogOffersTheBuiltPayloadForBothRuntimeScopes() throws Exception {
        com.termux.ui.components.index.ComponentIndex index;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
            index = new com.termux.ui.components.index.ComponentIndexParser().parse(input);
        }
        com.termux.ui.components.index.ComponentDescriptor entry = index.find(ID).get();
        assertEquals(131796L, entry.getSize());
        assertEquals("c6d2ed99cdda14d85f021db48195dacb79347c377dae443935ea7e58420e39ad", entry.getSha256());
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (RuntimeTranslator translator : RuntimeTranslator.values()) {
                assertTrue(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.VORTEK, backend, translator));
                assertFalse(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.TURNIP, backend, translator));
                assertFalse(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.ZINK, backend, translator));
                assertEquals(ID, RuntimeComponentVersions.catalogSelectionId(entry, CustomRuntimeComponent.Kind.VORTEK, backend));
            }
        }
    }

    @Test public void selectionRoundTripsAndDependsOnVortekAndZinkWithoutTurnip() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (boolean hangover : new boolean[]{false,true}) {
                if (hangover && backend != GameRuntimeBackendType.ROOTFS_PROOT) continue;
                RuntimeProfile profile = profile(backend, hangover, "shared-dxvk-2.7.1", Collections.emptyMap());
                FileRuntimeProfileRepository store = new FileRuntimeProfileRepository(temp.newFolder());
                store.save(profile);
                assertEquals(ID, store.find("game").get().getGraphicsDriver());
                Set<String> ids = backend == GameRuntimeBackendType.ROOTFS_PROOT
                    ? new ProotDependencyResolver().requiredComponentIds(profile, null)
                    : new GlibcTermuxBoxBackend().requiredComponentIds(profile);
                assertTrue(ids.contains(ID));
                assertFalse(ids.stream().anyMatch(x -> x.contains("turnip")));
                assertTrue(ids.contains(ZinkComponents.VORTEK_ID));
                assertEquals(!hangover, ids.stream().anyMatch(x -> x.startsWith("rootfs_box64_") || x.startsWith("glibc_box64_")));
                assertTrue(RuntimeComponentVersions.supports(CustomRuntimeComponent.Kind.VORTEK, backend));
                assertFalse(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.VORTEK, backend,
                    hangover ? RuntimeTranslator.HANGOVER : RuntimeTranslator.BOX64));
            }
        }
    }

    @Test public void openglAndUnpreparedLibxserverAreRejectedBeforePreparingAnything() throws Exception {
        for (String dx : new String[]{"wined3d", "rootfs-wined3d", "shared-wined3d-10.0"}) {
            RuntimeProfile profile = profile(GameRuntimeBackendType.GLIBC_TERMUX_BOX, false, dx, Collections.emptyMap());
            assertEquals("runtime_combination_unsupported:vortek_opengl", assertThrows(IllegalArgumentException.class,
                () -> new FileRuntimeProfileRepository(temp.newFolder()).save(profile)).getMessage());
        }
        GameStoragePaths paths = new GameStoragePaths(temp.newFolder());
        XServerBackendSelection.write(paths, XServerBackendType.LIBXSERVER_EXTERNAL);
        assertEquals("libxserver_components_missing", assertThrows(IllegalArgumentException.class,
            () -> VortekRuntime.requireHost(profile(GameRuntimeBackendType.ROOTFS_PROOT, true,
                "shared-dxvk-2.7.1", Collections.emptyMap()), paths)).getMessage());
    }

    @Test public void internalSocketAndClientStateCannotBeInjectedInProfiles() {
        for (String key : new String[]{"TERMUX_VULKAN_BROKER_SOCKET", "VORTEK_RUNTIME_CLIENT_SOCKET", "vr_library"})
            assertThrows(IllegalArgumentException.class, () -> profile(GameRuntimeBackendType.GLIBC_TERMUX_BOX,
                false, "shared-dxvk-2.7.1", Collections.singletonMap(key,"/forged")));
    }

    @Test public void frozenVortekBindingUsesOnlyItsWholePrivateVersionDirectory() {
        ProotComponentBinding binding = new ProotComponentBinding(ID, 1, SHA, "/private/versions/r1", "",
            VortekComponents.guestDirectory(), ProotComponentBinding.Role.VORTEK);
        assertEquals("", binding.getContentRelativePath());
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding(ID, 1, SHA,
            "/private/versions/r1", "lib", VortekComponents.guestDirectory(), ProotComponentBinding.Role.VORTEK));
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding("native-turnip-v6.5", 1, SHA,
            "/private/versions/r1", "", VortekComponents.guestDirectory(), ProotComponentBinding.Role.VORTEK));
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding(ID, 1, SHA,
            "/private/versions/r1", "", "/usr/lib", ProotComponentBinding.Role.VORTEK));
    }

    @Test public void actualBuiltPayloadHasTheSameContractAsInstallationAndUninstall() throws Exception {
        String built = System.getProperty("vortek.payload");
        Assume.assumeNotNull(built);
        VortekComponents.validatePayload(new File(built));
        File files = temp.newFolder();
        File root = OpenGLComponents.publishedDirectory(files, ID);
        payload(root);
        VortekComponents.validatePayload(root);
        File keep = new File(root.getParentFile(),"native-turnip-v6.5/keep");
        keep.getParentFile().mkdirs(); Files.write(keep.toPath(),new byte[]{1});
        new ComponentMaintenance(files).uninstall(ID);
        assertFalse(root.exists()); assertTrue(keep.isFile());
    }

    @Test public void digestAbiMetadataManifestAndSymlinkTamperingAreRejected() throws Exception {
        File root = temp.newFolder(); payload(root);
        File lib = new File(root,"lib/libvulkan_vortek.so");
        byte[] valid = Files.readAllBytes(lib.toPath());
        Files.write(lib.toPath(),new byte[]{1});
        assertThrows(IOException.class, () -> VortekComponents.validatePayload(root));
        byte[] wrong = valid.clone(); wrong[18]=62; Files.write(lib.toPath(),wrong); manifest(root);
        assertThrows(IOException.class, () -> VortekComponents.validatePayload(root));
        Files.write(lib.toPath(),valid); manifest(root);
        File extra = new File(root,"unexpected"); Files.write(extra.toPath(),valid);
        assertThrows(IOException.class, () -> VortekComponents.validatePayload(root)); extra.delete();
        lib.delete(); Files.createSymbolicLink(lib.toPath(),new File(root,"bin/vortek-probe").toPath());
        assertThrows(IOException.class, () -> VortekComponents.validatePayload(root));
    }

    private RuntimeProfile profile(GameRuntimeBackendType backend, boolean hangover, String dx, Map<String,String> env) {
        boolean proot = backend == GameRuntimeBackendType.ROOTFS_PROOT;
        Map<String,String> environment = new LinkedHashMap<>();
        environment.put(ZinkComponents.KEY, ZinkComponents.VORTEK_ID);
        environment.putAll(env);
        return new RuntimeProfile("game", proot ? (hangover ? "rootfs_hangover_11.16" : "rootfs_wine_10.0") : "glibc_wine_10.0",
            ID, dx, "pulseaudio", "1280x720", "INTERMEDIATE", environment, "xinput", LaunchExecutionMode.APP_SHELL,
            Collections.emptyMap(), backend, proot ? "ubuntu-26.04-games-rootfs" : "", "container");
    }
    private static void payload(File root) throws Exception {
        for (String name : new String[]{"lib/libvulkan_vortek.so","bin/vortek-probe"}) {
            File file = new File(root,name); file.getParentFile().mkdirs();
            byte[] elf = new byte[64]; elf[0]=0x7f; elf[1]='E';elf[2]='L';elf[3]='F';elf[4]=2;elf[5]=1;elf[18]=(byte)183;
            Files.write(file.toPath(),elf);
        }
        Files.write(new File(root,"LICENSE").toPath(),"LGPL-2.1".getBytes("UTF-8"));
        Files.write(new File(root,"build.properties").toPath(),("commit="+VortekComponents.SOURCE_COMMIT+"\nprotocol=termux-v1\nclientRevision=4\nloaderInterface=5\narchitecture=aarch64\nlibc=glibc\n").getBytes("UTF-8"));
        manifest(root);
    }
    private static void manifest(File root) throws Exception {
        StringBuilder text = new StringBuilder();
        for (String name : new String[]{"lib/libvulkan_vortek.so","bin/vortek-probe","build.properties","LICENSE"}) {
            for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(new File(root,name).toPath())))
                text.append(String.format(Locale.ROOT,"%02x",b&255));
            text.append("  ").append(name).append('\n');
        }
        Files.write(new File(root,"SHA256SUMS").toPath(),text.toString().getBytes("UTF-8"));
    }
}
