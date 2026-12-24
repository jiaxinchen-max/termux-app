package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.*;
import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.domain.LaunchExecutionMode;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SharedDxvkComponentsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String SHA = String.join("", Collections.nCopies(64, "a"));

    @Test public void everySharedReleaseIsSelectableAndRequiredUnderBothBackends() throws Exception {
        ComponentIndex index;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
            index = new ComponentIndexParser().parse(in);
        }
        assertEquals(20, SharedDxvkComponents.ids().size());
        for (String id : SharedDxvkComponents.ids()) {
            ComponentDescriptor entry = index.find(id).get();
            assertFalse(entry.getSha256().isEmpty());
            assertNull(ComponentMaintenance.variantArchive(id));
            for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
                assertTrue(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.DXVK, backend, null));
                assertEquals(id, RuntimeComponentVersions.catalogSelectionId(entry, CustomRuntimeComponent.Kind.DXVK, backend));
                RuntimeProfile profile = profile(backend, id);
                GameRuntimeBackend runtime = backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX
                    ? new GlibcTermuxBoxBackend() : new RootfsProotBackend();
                assertTrue(runtime.requiredComponentIds(profile).contains(id));
            }
        }
        assertEquals("native-dxvk-gplasync-2.3", RuntimeProfilePresets.NATIVE_DEFAULT_DX);
        assertFalse(SharedDxvkComponents.isBuiltIn("shared-dxvk-9.9"));
        assertFalse(SharedDxvkComponents.isBuiltIn("shared-dxvk-2.0/../../x"));
    }

    @Test public void validatesBothPeArchitecturesAndRejectsMissing32BitBeforeUse() throws Exception {
        File root = temp.newFolder(); payload(root, 1);
        assertEquals(root, SharedDxvkComponents.payloadRoot(root));
        Files.delete(new File(root, "x32/d3d11.dll").toPath());
        expectInvalid(root);
    }

    @Test public void swappedArchitecturesAndAmbiguousArchivesAreRejected() throws Exception {
        File root = temp.newFolder(); payload(root, 1);
        pe(new File(root,"x32/d3d9.dll"), 0x8664, 2);
        expectInvalid(root);
        payload(root,1); payload(new File(root, "another"), 1);
        expectInvalid(root);
    }

    @Test public void externalSymlinkIsRejected() throws Exception {
        File root = temp.newFolder(); payload(root,1);
        File dll = new File(root,"x32/d3d9.dll"); Files.delete(dll.toPath());
        File outside = temp.newFile(); pe(outside,0x14c,1);
        Files.createSymbolicLink(dll.toPath(),outside.toPath()); expectInvalid(root);
    }

    @Test public void sharedReinstallRefreshesOnlyItsFrozenBindingsAndUninstallKeepsOtherVersions() throws Exception {
        File files = temp.newFolder();
        File install = new ComponentStoragePaths(files).getInstallDirectory();
        String id = "shared-dxvk-2.7.1", other = "shared-dxvk-gplasync-2.7.1-1";
        installed(install,id,"old",1); installed(install,other,"other",2);
        ProotBindingResolver resolver = new ProotBindingResolver(install);
        GameStoragePaths paths = new GameStoragePaths(files);
        for (String selected : new String[]{id,other}) {
            List<ProotComponentBinding> bindings = resolver.freeze(profile(GameRuntimeBackendType.ROOTFS_PROOT, selected), null);
            assertEquals(2,bindings.size()); resolver.validate(bindings);
            assertEquals("/opt/games-runtime/"+selected+"/system32",bindings.get(0).getGuestTarget());
            ProotPreparedRuntime.configurations(paths).write(selected,new ProotBindingSnapshot(
                "rootfs_hangover_11.16",selected,RuntimeTranslator.HANGOVER,"",SHA,bindings));
            payload(new File(files,"usr/glibc/components/"+selected),1);
        }
        File replacement = installed(install,id,"replacement",3);
        ComponentMaintenance maintenance = new ComponentMaintenance(files);
        maintenance.refreshProotBindings(id);
        assertEquals(replacement.getCanonicalPath(),ProotPreparedRuntime.configurations(paths).read(id)
            .getBindings().get(0).getVersionDirectory());
        assertTrue(ProotPreparedRuntime.configurations(paths).read(other).getBindings().get(0)
            .getVersionDirectory().endsWith("/other"));
        maintenance.uninstall(id);
        assertFalse(new File(install,id).exists());
        assertFalse(new File(files,"usr/glibc/components/"+id).exists());
        assertTrue(new File(install,other).exists());
        assertTrue(new File(files,"usr/glibc/components/"+other).exists());
    }

    @Test public void realPreparedUpstreamArchivesPassTheProductionValidator() throws Exception {
        String prepared = System.getProperty("shared.dxvk.prepared");
        Assume.assumeNotNull(prepared);
        for (String id : SharedDxvkComponents.ids()) {
            SharedDxvkComponents.payloadRoot(new File(prepared,id));
        }
    }

    @Test public void realPatchedDllsResolveForBothProotTranslators() throws Exception {
        String prepared = System.getProperty("dxvk.float.shared.payload");
        Assume.assumeNotNull(prepared);
        File directory = new File(prepared);
        File root = SharedDxvkComponents.payloadRoot(directory);
        for (RuntimeTranslator translator : RuntimeTranslator.values()) {
            File[] dlls = ProotDxvkPayload.resolve(directory, translator);
            assertEquals(new File(root, "x64"), dlls[0]);
            assertEquals(new File(root, "x32"), dlls[1]);
        }
        assertEquals("de6659c853cce60978a3e067b8456692780412b3f7527e536fe18fe8c51e152d",
            sha(new File(root, "x64/d3d9.dll")));
        assertEquals("52945367c8c966f152883851e5e0fcd450b1e4864c91b4dfbbecf1ff489f6e0c",
            sha(new File(root, "x32/d3d9.dll")));
    }

    private String sha(File file) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }

    private RuntimeProfile profile(GameRuntimeBackendType backend, String dx) {
        boolean nativeBackend = backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX;
        return new RuntimeProfile("game",nativeBackend?"glibc_wine_10.0":"rootfs_hangover_11.16",
            nativeBackend?"native-turnip-v4":"rootfs-llvmpipe",dx,"pulseaudio","1280x720","INTERMEDIATE",
            nativeBackend ? Collections.singletonMap(ZinkComponents.KEY, ZinkComponents.DEFAULT_ID) : Collections.emptyMap(),
            "xinput",LaunchExecutionMode.APP_SHELL,Collections.emptyMap(),backend,
            nativeBackend?"":"ubuntu-26.04-games-rootfs","container");
    }
    private File installed(File root, String id, String version, int marker) throws Exception {
        File dir = new File(root,id+"/versions/"+version); payload(new File(dir,"upstream"),marker);
        Files.write(new File(dir,".wine-component.properties").toPath(),
            ("schemaVersion=1\npackageName="+id+"\nversion=1\nsha256="+SHA+"\n").getBytes("UTF-8"));
        Files.write(new File(root,id+"/active.properties").toPath(),
            ("schemaVersion=1\nactive="+version+"\nprevious=\n").getBytes("UTF-8"));
        return dir;
    }
    private void payload(File dir, int marker) throws Exception {
        for (String name : new String[]{"d3d9.dll","d3d11.dll","dxgi.dll"}) {
            pe(new File(dir,"x64/"+name),0x8664,marker); pe(new File(dir,"x32/"+name),0x14c,marker);
        }
    }
    private void pe(File path,int machine,int marker) throws Exception {
        path.getParentFile().mkdirs(); byte[] data = new byte[160];
        data[0]='M';data[1]='Z';data[0x3c]=0x40; data[0x40]='P';data[0x41]='E';
        data[0x44]=(byte)machine;data[0x45]=(byte)(machine>>8); data[0x57]=0x20; data[150]=(byte)marker;
        Files.write(path.toPath(),data);
    }
    private void expectInvalid(File root) throws Exception {
        try { SharedDxvkComponents.payloadRoot(root); fail("accepted invalid payload"); }
        catch (IOException expected) { assertTrue(expected.getMessage().startsWith("shared_dxvk_")); }
    }
}
