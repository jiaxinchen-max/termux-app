package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.*;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.components.install.*;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.components.ComponentStoragePaths;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ProotTurnipTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    static final String SHA = String.join("", Collections.nCopies(64, "a"));
    RuntimeProfile profile(String wine, String driver, String dx) {
        return new RuntimeProfile("game", wine, driver, dx, "pulseaudio", "1280x720", "INTERMEDIATE",
            TurnipComponents.uses(driver) ? Collections.singletonMap(ZinkComponents.KEY, ZinkComponents.DEFAULT_ID) : Collections.emptyMap(),
            "xinput", LaunchExecutionMode.APP_SHELL, Collections.emptyMap(),
            GameRuntimeBackendType.ROOTFS_PROOT, RootfsSetupRecipe.DEFAULT_PACKAGE, "container");
    }
    @Test public void hangoverTurnipDoesNotDependOnExternalBox64OrX64Wine() {
        Set<String> deps = new ProotDependencyResolver().requiredComponentIds(
            profile("rootfs_hangover_11.16", NativeTurnipVersions.MESA_27, "rootfs-wined3d"), null);
        assertEquals(new LinkedHashSet<>(Arrays.asList(RootfsSetupRecipe.IMAGE_COMPONENT, ZinkComponents.DEFAULT_ID, NativeTurnipVersions.MESA_27)), deps);
    }
    @Test public void ordinaryWineAndProtonRetainTheirOwnTranslatorAndDxvk() {
        for (String wine : Arrays.asList("rootfs_wine_10.0", "rootfs_proton_11.0")) {
            Set<String> deps = new ProotDependencyResolver().requiredComponentIds(
                profile(wine, "native-turnip-v6.5", "shared-dxvk-2.7.1"), null);
            assertTrue(deps.containsAll(Arrays.asList(wine, "rootfs_box64_0.4.4", "shared-dxvk-2.7.1", "native-turnip-v6.5")));
        }
    }
    @Test public void hangoverAcceptsDxvkWithoutExternalBox64ButStillRejectsForeignWineD3d() {
        for (String dx : Arrays.asList("shared-dxvk-2.7.1", "rootfs_dxvk_3.1", "shared-dxvk-gplasync-2.7.1-1")) {
            Set<String> deps = new ProotDependencyResolver().requiredComponentIds(
                profile("rootfs_hangover_11.16", "native-turnip-v6.5", dx), null);
            assertTrue(deps.contains(dx));
            assertFalse(deps.contains("rootfs_box64_0.4.4"));
            assertFalse(deps.contains("rootfs_wine_10.0"));
        }
        assertThrows(IllegalArgumentException.class, () -> new ProotDependencyResolver().requiredComponentIds(
            profile("rootfs_hangover_11.16", "native-turnip-v6.5", "shared-wined3d-10.0"), null));
    }
    @Test public void allReviewedVersionsAreSelectableWithBothWineArchitectures() throws Exception {
        try (InputStream input = new FileInputStream("src/main/assets/termux-app-packages/index-v1.json")) {
            com.termux.ui.components.index.ComponentIndex index = new com.termux.ui.components.index.ComponentIndexParser().parse(input);
            for (String id : NativeTurnipVersions.IDS)
                for (RuntimeTranslator translator : Arrays.asList(RuntimeTranslator.HANGOVER, RuntimeTranslator.BOX64))
                    assertTrue(com.termux.ui.activity.RuntimeComponentVersions.accepts(index.find(id).get(),
                        com.termux.ui.domain.CustomRuntimeComponent.Kind.TURNIP, GameRuntimeBackendType.ROOTFS_PROOT, translator));
            assertTrue(com.termux.ui.activity.RuntimeComponentVersions.accepts(index.find("shared-dxvk-2.7.1").get(),
                com.termux.ui.domain.CustomRuntimeComponent.Kind.DXVK, GameRuntimeBackendType.ROOTFS_PROOT, RuntimeTranslator.HANGOVER));
        }
    }
    @Test public void frozenDriverIsValidatedAndCannotBeSubstitutedByAnotherSelection() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(temp.newFolder());
        File install = new ComponentStoragePaths(paths.getTermuxPrefixDirectory().getParentFile()).getInstallDirectory();
        String id = "native-turnip-v6.5";
        File version = new File(install, id + "/versions/one"), lib = new File(version, "lib/libvulkan_freedreno.so");
        lib.getParentFile().mkdirs();
        byte[] elf = new byte[64]; elf[0]=0x7f;elf[1]='E';elf[2]='L';elf[3]='F';elf[4]=2;elf[5]=1;elf[16]=3;elf[18]=(byte)183;
        Files.write(lib.toPath(), elf);
        Files.write(new File(version, "lib/vulkan-api-version").toPath(), "1.3.255\n".getBytes("US-ASCII"));
        Properties receipt = new Properties();receipt.setProperty("schemaVersion","1");receipt.setProperty("packageName",id);
        receipt.setProperty("version","1");receipt.setProperty("sha256",SHA);
        try (OutputStream out = new FileOutputStream(new File(version,".wine-component.properties"))) { receipt.store(out, ""); }
        ProotBindingResolver resolver = new ProotBindingResolver(install);
        List<ProotComponentBinding> bindings = new ArrayList<>(resolver.bind(new ComponentInstallationReader(install).readFrozen(id,version,1,SHA)));
        assertEquals(ProotComponentBinding.Role.TURNIP,bindings.get(0).getRole());
        assertEquals("/opt/games-runtime/"+id+"/lib",bindings.get(0).getGuestTarget());
        File zink = new File(install, ZinkComponents.DEFAULT_ID + "/versions/one");
        ZinkComponentsTest.payload(zink);
        receipt.setProperty("packageName", ZinkComponents.DEFAULT_ID);
        try (OutputStream out = new FileOutputStream(new File(zink,".wine-component.properties"))) { receipt.store(out, ""); }
        bindings.addAll(resolver.bind(new ComponentInstallationReader(install).readFrozen(ZinkComponents.DEFAULT_ID,zink,1,SHA)));
        ProotBindingSnapshot snapshot = new ProotBindingSnapshot("rootfs_hangover_11.16","rootfs-wined3d",RuntimeTranslator.HANGOVER,"",SHA,bindings);
        File manifest = new File(paths.getSharedRootfsDirectory(), "etc/wine-runtime.properties");
        manifest.getParentFile().mkdirs();
        Files.write(manifest.toPath(), "schemaVersion=3\nlayout=external-components-v1\nbaseImage=ubuntu:resolute\nrecipeVersion=13\n".getBytes("US-ASCII"));
        ProotPreparedRuntime.configurations(paths).write("container", snapshot);
        File prefixReceipt = new File(paths.getContainerPrefixDirectory("container", GameRuntimeBackendType.ROOTFS_PROOT),
            ".games-runtime/preparation-recipe");
        prefixReceipt.getParentFile().mkdirs(); Files.write(prefixReceipt.toPath(), (SHA + "\n").getBytes("US-ASCII"));
        ProotPreparedRuntime.require(paths,profile("rootfs_hangover_11.16",id,"rootfs-wined3d"));
        assertThrows(IOException.class, () -> ProotPreparedRuntime.require(paths,
            profile("rootfs_hangover_11.16","native-turnip-v5","rootfs-wined3d")));
        assertThrows(IOException.class, () -> ProotPreparedRuntime.require(paths,
            profile("rootfs_hangover_11.16","rootfs-llvmpipe","rootfs-wined3d")));
        resolver.validate(bindings);
        elf[18]=62; Files.write(lib.toPath(),elf);
        assertThrows(IOException.class, () -> resolver.validate(bindings));
        assertThrows(IllegalArgumentException.class, () -> new ProotComponentBinding(id,1,SHA,version.getCanonicalPath(),"lib","/usr/lib",ProotComponentBinding.Role.TURNIP));
    }
}
