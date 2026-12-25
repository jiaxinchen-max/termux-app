package com.termux.ui.components.install;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.FileCustomRuntimeComponentRepository;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.service.RuntimeInstallationGate;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.ProotBindingStore;
import com.termux.ui.wine.domain.*;
import com.termux.ui.wine.runtime.NativePrebuiltPrefixes;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import static org.junit.Assert.*;

public class WineComponentCleanupTest {
    @org.junit.Before public void permissionAdapter() { com.termux.ui.files.HostDirectoryPermissions.install(); }
    @org.junit.After public void resetPermissionAdapter() { com.termux.ui.files.HostDirectoryPermissions.reset(); }
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private void write(File file, String value) throws Exception {
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        Files.write(file.toPath(), value.getBytes(StandardCharsets.UTF_8));
    }
    private void write(File file) throws Exception { write(file, "sentinel"); }

    @Test public void restrictedPayloadIsRemovedAndPendingOnlyClearsOnFullSuccess() throws Exception {
        File files = temp.newFolder(); String wine = "glibc_wine_10.0";
        File payload = new File(files, "usr/glibc/" + wine + "/locked/deeper/wine"); write(payload);
        File locked = payload.getParentFile().getParentFile();
        Files.setPosixFilePermissions(locked.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("---------"));
        assertNull(locked.listFiles());
        File parent = new File(files, "usr/glibc");
        Files.setPosixFilePermissions(parent.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
        try {
            try { new ComponentMaintenance(files).uninstall(wine); fail(); }
            catch (IOException expected) { assertFalse(WineComponentCleanup.pendingIds(files).isEmpty()); }
        } finally { Files.setPosixFilePermissions(parent.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")); }
        new ComponentMaintenance(files).uninstall(wine);
        assertFalse(new File(parent, wine).exists()); assertTrue(WineComponentCleanup.pendingIds(files).isEmpty());
    }

    @Test public void everyNativeUninstallRemovesAllPrefixesTemplatesVersionsAndDownloads() throws Exception {
        for (String wine : NativePrebuiltPrefixes.WINES) {
            File files = temp.newFolder(), downloads = new File(files, "downloads");
            GameStoragePaths paths = new GameStoragePaths(files);
            String template = NativePrebuiltPrefixes.componentId(wine);
            File install = new ComponentStoragePaths(files, downloads).getInstallDirectory();
            File runtime = new File(files, "usr/glibc/" + wine + "/bin/wine");
            File templateV1 = new File(install, template + "/versions/v1-old/manifest.json");
            File templateV2 = new File(install, template + "/versions/v2-new/manifest.json");
            File active = new File(install, template + "/active.properties");
            File archive = new File(downloads, wine + "-2.archive");
            File partial = new File(downloads, template + "-1.part");
            for (File f : new File[]{runtime, templateV1, templateV2, active, archive, partial}) write(f);
            File a = paths.getNativePrefixDirectory("default", wine);
            File orphan = paths.getNativePrefixDirectory("unreferenced", wine);
            write(new File(a, "drive_c/users/root/save.dat"));
            write(new File(orphan, "drive_c/windows/syswow64/mmdevapi.dll"));
            File stage = new File(orphan + ".prebuilt-stage/drive_c/old.dll"); write(stage);
            File shared = new File(files, "usr/glibc/lib/libpulse.so.0"); write(shared);
            File other = paths.getNativePrefixDirectory("default", "glibc_wine_other"); write(new File(other, "save.dat"));
            File otherDownload = new File(downloads, template + "-notes.txt"); write(otherDownload);
            new ComponentMaintenance(files, downloads).uninstall(wine);
            for (File f : new File[]{runtime, templateV1, templateV2, active, archive, partial, a, orphan, stage})
                assertFalse(wine + ": " + f, f.exists());
            assertTrue(shared.exists()); assertTrue(new File(other, "save.dat").exists()); assertTrue(otherDownload.exists());
            assertTrue(WineComponentCleanup.pendingIds(files).isEmpty());
            // Repeated uninstall is valid even after the engine and all old templates are gone.
            new ComponentMaintenance(files, downloads).uninstall(wine);
        }
    }

    @Test public void prootCleansOwnedPrefixHomeBindingsAndRegenerableCachesButNotOtherEngines() throws Exception {
        for (String wine : new String[]{"rootfs_wine_10.0", "rootfs_proton_11.0", WineComponentCleanup.HANGOVER}) {
            File files = temp.newFolder(), downloads = new File(files, "downloads");
            GameStoragePaths paths = new GameStoragePaths(files);
            File prefix = paths.getContainerPrefixDirectory("old-container", GameRuntimeBackendType.ROOTFS_PROOT);
            write(new File(prefix, ".games-runtime/runtime"), "rootfs|" + wine);
            write(new File(prefix, "drive_c/save.dat"));
            File home = paths.getContainerHomeDirectory("old-container", GameRuntimeBackendType.ROOTFS_PROOT);
            write(new File(home, ".cache/wine/old"));
            File bindingRoot = new File(paths.getRuntimeDirectory(), "proot-bindings/configurations");
            String sha = String.join("", Collections.nCopies(64, "a"));
            java.util.List<ProotComponentBinding> dependencies = new java.util.ArrayList<>();
            if (!WineComponentCleanup.HANGOVER.equals(wine)) {
                dependencies.add(new ProotComponentBinding(wine, 1, sha, "/private/install/" + wine + "/versions/v1", "",
                    wine.equals("rootfs_proton_11.0") ? "/opt/box64-proton" : "/opt/box64-wine", ProotComponentBinding.Role.WINE));
                dependencies.add(new ProotComponentBinding("rootfs_box64_0.4.4", 1, sha, "/private/install/rootfs_box64_0.4.4/versions/v1", "",
                    "/opt/box64/rootfs_box64_0.4.4", ProotComponentBinding.Role.BOX64));
            }
            new ProotBindingStore(bindingRoot).write("old-container", new ProotBindingSnapshot(wine, "rootfs-wined3d",
                WineComponentCleanup.HANGOVER.equals(wine) ? RuntimeTranslator.HANGOVER : RuntimeTranslator.BOX64,
                "", sha, dependencies));
            File binding = new File(bindingRoot, "old-container.bindings");
            File template = new File(new ComponentStoragePaths(files, downloads).getInstallDirectory(),
                WineComponentCleanup.componentIds(wine).get(1) + "/versions/v1/delta.tgz"); write(template);
            File hashedCache = new File(paths.getTemplateArchiveCacheDirectory(), "v11/unknown-hash/prefix.tar.gz"); write(hashedCache);
            File sharedRecipe = new File(paths.getTemplateArchiveCacheDirectory(), "wine-rootfs-base.recipe"); write(sharedRecipe, "verified-shared-image");
            File other = paths.getContainerPrefixDirectory("other", GameRuntimeBackendType.ROOTFS_PROOT);
            write(new File(other, ".games-runtime/runtime"), "rootfs|rootfs_wine_other");
            File rootfs = new File(paths.getSharedRootfsDirectory(), "usr/bin/wine"); write(rootfs);
            File externalGame = new File(files, "external-games/game.exe"); write(externalGame);
            new ComponentMaintenance(files, downloads).uninstall(wine);
            for (File f : new File[]{prefix, home, binding, template, hashedCache}) assertFalse(f.toString(), f.exists());
            assertTrue(rootfs.exists()); assertTrue(externalGame.exists()); assertTrue(other.exists());
            assertEquals("verified-shared-image", new String(Files.readAllBytes(sharedRecipe.toPath()), StandardCharsets.UTF_8));
        }
    }

    @Test public void selectedContainerWithoutMarkersIsRemovedWithoutHistoryMigration() throws Exception {
        File files = temp.newFolder(); GameStoragePaths paths = new GameStoragePaths(files);
        String wine = "rootfs_wine_10.0";
        new FileGameContainerRepository(paths.getContainersDirectory()).save(new GameContainer("selected", "selected",
            GameRuntimeBackendType.ROOTFS_PROOT, GameContainer.ROOTFS_RUNTIME_PACKAGE, RuntimeTranslator.BOX64,
            wine, "turnip", "dxvk", "pulse", "1280x720", "compatibility", Collections.emptyMap()));
        File prefix = paths.getContainerPrefixDirectory("selected", GameRuntimeBackendType.ROOTFS_PROOT);
        write(new File(prefix, "drive_c/partial-install.dll"));
        new ComponentMaintenance(files, new File(files, "downloads")).uninstall(wine);
        assertFalse(prefix.exists());
        assertTrue(new FileGameContainerRepository(paths.getContainersDirectory()).find("selected").isPresent());
    }

    @Test public void customWineKeepsRegistrationForManualReinstallAndRemovesItsCDrive() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            File files = temp.newFolder(); GameStoragePaths paths = new GameStoragePaths(files);
            String wine = "custom-wine-test";
            CustomRuntimeComponent component = new CustomRuntimeComponent(wine, CustomRuntimeComponent.Kind.WINE,
                backend == GameRuntimeBackendType.ROOTFS_PROOT ? RuntimeTranslator.BOX64 : null, "Imported", 1,
                String.join("", Collections.nCopies(64, "a")), backend);
            FileCustomRuntimeComponentRepository registry = new FileCustomRuntimeComponentRepository(paths.getCustomRuntimeComponentsDirectory());
            registry.save(component);
            File payload = com.termux.ui.data.CustomComponentInstallation.directory(paths, component); write(new File(payload, "bin/wine"));
            File sharedRecipe = new File(paths.getTemplateArchiveCacheDirectory(), "wine-rootfs-base.recipe"); write(sharedRecipe);
            File prefix = paths.getContainerPrefixDirectory("custom", backend, wine);
            write(new File(prefix, ".games-runtime/runtime"), "custom|" + wine);
            write(new File(prefix, "drive_c/old-dependency.dll"));
            new ComponentMaintenance(files, new File(files, "downloads")).uninstall(wine);
            assertFalse(payload.exists()); assertFalse(prefix.exists()); assertTrue(registry.find(wine).isPresent());
            assertTrue(sharedRecipe.isFile());
        }
    }

    @Test public void linksAreUnlinkedWithoutTouchingExternalGamesAndSaves() throws Exception {
        File files = temp.newFolder(), outside = temp.newFolder();
        String wine = "glibc_wine_10.0";
        File prefix = new GameStoragePaths(files).getNativePrefixDirectory("default", wine);
        File target = new File(outside, "save.dat"); write(target);
        File link = new File(prefix, "dosdevices/g:"); link.getParentFile().mkdirs();
        Files.createSymbolicLink(link.toPath(), outside.toPath());
        Files.createSymbolicLink(new File(prefix, "dangling").toPath(), new File(outside, "missing").toPath());
        new ComponentMaintenance(files, new File(files, "downloads")).uninstall(wine);
        assertFalse(prefix.exists()); assertTrue(target.isFile());
    }

    @Test public void symlinkAncestorRejectsBeforeDeletingAnything() throws Exception {
        File files = temp.newFolder(), outside = temp.newFolder(); String wine = "glibc_wine_10.0";
        File payload = new File(files, "usr/glibc/" + wine + "/bin/wine"); write(payload);
        File container = new File(files, "front/wine/default"); container.mkdirs();
        Files.createSymbolicLink(new File(container, "native-prefixes").toPath(), outside.toPath());
        File victim = new File(outside, wine + "/save.dat"); write(victim);
        assertThrows(IOException.class, () -> new ComponentMaintenance(files, new File(files, "downloads")).uninstall(wine));
        assertTrue(payload.exists()); assertTrue(victim.exists());
    }

    @Test public void partialFailurePersistsBlockAcrossInstancesAndRetryFinishes() throws Exception {
        File files = temp.newFolder(), downloads = new File(files, "downloads"); String wine = "glibc_wine_10.0";
        write(downloads); // A cache path that is a regular file produces a deterministic I/O failure.
        File payload = new File(files, "usr/glibc/" + wine + "/bin/wine"); write(payload);
        assertThrows(IOException.class, () -> new ComponentMaintenance(files, downloads).uninstall(wine));
        assertFalse(payload.exists()); assertEquals(Collections.singletonList(wine), WineComponentCleanup.pendingIds(files));
        assertThrows(IOException.class, () -> WineComponentCleanup.requireAvailable(files));
        assertThrows(Exception.class, () -> RuntimeInstallationGate.requireComponentSlot(files, "new-install"));
        assertThrows(Exception.class, () -> RuntimeInstallationGate.requireRootfsSlot(files, "new-prefix"));
        assertThrows(Exception.class, () -> RuntimeInstallationGate.requireResetSlot(files, "reset"));
        RuntimeInstallationGate.requireWineUninstallSlot(files, null); // Recovery is allowed to finish.
        assertTrue(downloads.delete()); assertTrue(downloads.mkdirs());
        new ComponentMaintenance(files, downloads).uninstall(wine);
        WineComponentCleanup.requireAvailable(files);
    }

    @Test public void hiddenComponentsAndUnsafeIdsCannotBecomeIndependentDeletionTargets() {
        for (String id : new String[]{"native_prefix_wine_10.0", "glibc_wine_10.0/../../other", "..", "custom-box64-test"}) {
            assertFalse(id, WineComponentCleanup.isWine(id));
            assertThrows(IllegalArgumentException.class, () -> WineComponentCleanup.componentIds(id));
        }
    }

    @Test public void prefixComponentMappingsMatchTheHiddenCatalogForEveryBuiltInEngine() throws Exception {
        com.termux.ui.components.index.ComponentIndex index = new com.termux.ui.components.index.ComponentIndexParser().parse(
            getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json"));
        java.util.List<String> wines = new java.util.ArrayList<>(NativePrebuiltPrefixes.WINES);
        Collections.addAll(wines, "rootfs_wine_10.0", "rootfs_proton_11.0", WineComponentCleanup.HANGOVER);
        for (String wine : wines) {
            String hidden = WineComponentCleanup.componentIds(wine).get(1);
            assertTrue(hidden, index.find(hidden).isPresent());
            assertTrue(hidden, index.find(hidden).get().isHidden());
            assertThrows(IOException.class, () -> ComponentMaintenance.requireManageable(hidden));
        }
    }

    @Test public void uninstallAdmissionRejectsActiveResetAndBaseRestore() throws Exception {
        File files = temp.newFolder(); GameStoragePaths paths = new GameStoragePaths(files);
        com.termux.ui.wine.data.FileResetTaskRepository resets = new com.termux.ui.wine.data.FileResetTaskRepository(paths.getResetTasksDirectory());
        ResetTask reset = ResetTask.queued("reset", ResetTarget.values()[0], "", 1);
        resets.save(reset);
        assertThrows(Exception.class, () -> RuntimeInstallationGate.requireWineUninstallSlot(files, null));
        resets.save(reset.transition(ResetTaskState.SUCCEEDED, "", 2));
        new com.termux.ui.wine.data.FileRootfsBackupTaskRepository(paths.getBackupTasksDirectory()).save(
            RootfsBackupTask.queued("restore", RootfsBackupTask.Kind.RESTORE, 1));
        assertThrows(Exception.class, () -> RuntimeInstallationGate.requireWineUninstallSlot(files, null));
    }

    @Test public void orphanBindingIsDeletedEvenWhenItsContainerHasAlreadyGone() throws Exception {
        File files = temp.newFolder(); GameStoragePaths paths = new GameStoragePaths(files);
        String wine = WineComponentCleanup.HANGOVER;
        File bindingRoot = new File(paths.getRuntimeDirectory(), "proot-bindings/configurations");
        new ProotBindingStore(bindingRoot).write("gone", new ProotBindingSnapshot(wine, "rootfs-wined3d", RuntimeTranslator.HANGOVER,
            "", String.join("", Collections.nCopies(64, "a")), Collections.emptyList()));
        assertFalse(paths.getContainerDirectory("gone").exists());
        new ComponentMaintenance(files, new File(files, "downloads")).uninstall(wine);
        assertFalse(new File(bindingRoot, "gone.bindings").exists());
    }
}
