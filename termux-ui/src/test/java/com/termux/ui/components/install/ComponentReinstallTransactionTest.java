package com.termux.ui.components.install;

import com.termux.ui.components.*;
import com.termux.ui.components.offline.*;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ComponentReinstallTransactionTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final byte[] bytes = "new verified raw component payload".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private File archive() throws Exception { File file = temp.newFile(); Files.write(file.toPath(), bytes); return file; }
    private String sha(File archive) throws Exception { return OfflinePayloads.digest(archive, () -> {}); }
    private void write(File file) throws Exception { file.getParentFile().mkdirs(); Files.write(file.toPath(), bytes); }

    @Test public void sameVersionDeletesActualOldTreeBeforeNewWriteAndHasNoRollback() throws Exception {
        File files = temp.newFolder(), source = archive();
        File root = new ComponentStoragePaths(files).getInstallDirectory();
        File old = new File(root, "rootfs_box64_0.4.4/versions/old/old-only"); write(old);
        File other = new File(root, "rootfs_box64_0.3.8/versions/keep/payload"); write(other);
        FileComponentTaskRepository tasks = new FileComponentTaskRepository(new ComponentStoragePaths(files).getTasksDirectory());
        ComponentInstaller installer = new ComponentInstaller(tasks, root, operations());
        ComponentReinstallTransaction transaction = new ComponentReinstallTransaction(files, "replace", "replace");
        AtomicInteger removals = new AtomicInteger();
        installer.setReplacement(new ComponentInstaller.Replacement() {
            public File beforeInstall(ComponentTask task, File archive, DownloadControl control) throws IOException {
                return transaction.prepare(task.getPackageName(), task.getExpectedSize(), task.getSha256(), archive, () -> {}, () -> {
                    removals.incrementAndGet(); new ComponentMaintenance(files).uninstall(task.getPackageName());
                    assertFalse(old.exists());
                });
            }
            public void installed(ComponentTask task, File directory) throws IOException { assertFalse(old.exists()); transaction.installed(directory); }
        });
        ComponentTask task = ComponentTask.queued("replace", "rootfs_box64_0.4.4", 1, "https://example.invalid/box.deb", source.length(), sha(source))
            .transition(ComponentTaskState.VERIFIED, source.length(), "", "", "", "");
        tasks.save(task);
        InstalledComponent installed = installer.install(task, source, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true);
        assertEquals(1, removals.get()); assertTrue(other.isFile()); assertFalse(old.exists());
        assertArrayEquals(bytes, Files.readAllBytes(new File(installed.getDirectory(), "box.deb").toPath()));
        try { installer.rollback(task.getPackageName()); fail(); } catch (ComponentInstallException expected) { assertEquals("rollback_unavailable", expected.getErrorCode()); }
    }

    @Test public void failedUninstallNeverActivatesOrPublishesAndCanRetry() throws Exception {
        File files = temp.newFolder(), source = archive(); AtomicInteger installed = new AtomicInteger();
        ComponentReinstallTransaction transaction = new ComponentReinstallTransaction(files, "failure", "failure");
        try { transaction.prepare("rootfs_wine_10.0", source.length(), sha(source), source, () -> {}, () -> { throw new IOException("delete_failed"); }); fail(); }
        catch (IOException expected) { assertEquals("delete_failed", expected.getMessage()); }
        ComponentReinstallTransaction resumed = new ComponentReinstallTransaction(files, "failure", "failure");
        File input = resumed.prepare("rootfs_wine_10.0", source.length(), sha(source), source, () -> {}, installed::incrementAndGet);
        assertTrue(input.isFile()); assertEquals(1, installed.get());
    }

    @Test public void badInputAndFailedPreflightLeaveOldFilesIntact() throws Exception {
        File files = temp.newFolder(), source = archive(); AtomicInteger deleted = new AtomicInteger();
        ComponentReinstallTransaction transaction = new ComponentReinstallTransaction(files, "input", "input");
        try { transaction.prepare("rootfs_wine_10.0", source.length(), new String(new char[64]).replace((char) 0, '0'), source, () -> {}, deleted::incrementAndGet); fail(); }
        catch (IOException expected) { assertEquals("offline_payload_mismatch", expected.getMessage()); }
        ComponentReinstallTransaction preflight = new ComponentReinstallTransaction(files, "missing-tool", "missing-tool");
        try { preflight.prepare("rootfs_wine_10.0", source.length(), sha(source), source, () -> { throw new IOException("missing_tool"); }, deleted::incrementAndGet); fail(); }
        catch (IOException expected) { assertEquals("missing_tool", expected.getMessage()); }
        assertEquals(0, deleted.get());
    }

    @Test public void installerNeverExtractsOrActivatesWhenRemovalFails() throws Exception {
        File files = temp.newFolder(), source = archive(); AtomicInteger activations = new AtomicInteger();
        ComponentStoragePaths paths = new ComponentStoragePaths(files);
        FileComponentTaskRepository tasks = new FileComponentTaskRepository(paths.getTasksDirectory());
        ComponentInstaller installer = new ComponentInstaller(tasks, paths.getInstallDirectory(), operations());
        installer.setRuntimeComponentActivator((task, directory) -> activations.incrementAndGet());
        ComponentReinstallTransaction tx = new ComponentReinstallTransaction(files, "blocked", "blocked");
        installer.setReplacement(new ComponentInstaller.Replacement() {
            public File beforeInstall(ComponentTask task, File archive, DownloadControl control) throws IOException {
                return tx.prepare(task.getPackageName(), task.getExpectedSize(), task.getSha256(), archive,
                    () -> {}, () -> { throw new IOException("uninstall_failed"); });
            }
            public void installed(ComponentTask task, File directory) { fail("installation must not complete"); }
        });
        ComponentTask task = ComponentTask.queued("blocked", "rootfs_box64_0.4.4", 1, "https://example.invalid/box.deb", source.length(), sha(source))
            .transition(ComponentTaskState.VERIFIED, source.length(), "", "", "", ""); tasks.save(task);
        try { installer.install(task, source, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true); fail(); }
        catch (IOException expected) { assertEquals("uninstall_failed", expected.getMessage()); }
        assertEquals(0, activations.get()); assertFalse(installer.findActive(task.getPackageName()).isPresent());
        assertEquals(ComponentTaskState.FAILED, tasks.find("blocked").get().getState());
    }

    @Test public void failedNewPublicationRemainsUninstalledAndRetryDoesNotRestoreOldFiles() throws Exception {
        File files = temp.newFolder(), source = archive();
        ComponentStoragePaths paths = new ComponentStoragePaths(files);
        File old = new File(paths.getInstallDirectory(), "rootfs_box64_0.4.4/versions/old/old-only"); write(old);
        FileComponentTaskRepository tasks = new FileComponentTaskRepository(paths.getTasksDirectory());
        ComponentInstaller installer = new ComponentInstaller(tasks, paths.getInstallDirectory(), operations());
        ComponentReinstallTransaction tx = new ComponentReinstallTransaction(files, "new-failure", "new-failure");
        installer.setReplacement(new ComponentInstaller.Replacement() {
            public File beforeInstall(ComponentTask task, File archive, DownloadControl control) throws IOException {
                return tx.prepare(task.getPackageName(), task.getExpectedSize(), task.getSha256(), archive, () -> {},
                    () -> new ComponentMaintenance(files).uninstall(task.getPackageName()));
            }
            public void installed(ComponentTask task, File directory) throws IOException { throw new IOException("new_receipt_failed"); }
            public void failed(ComponentTask task) throws IOException { new ComponentMaintenance(files).uninstall(task.getPackageName()); }
        });
        ComponentTask task = ComponentTask.queued("new-failure", "rootfs_box64_0.4.4", 1, "https://example.invalid/box.deb", source.length(), sha(source))
            .transition(ComponentTaskState.VERIFIED, source.length(), "", "", "", ""); tasks.save(task);
        try { installer.install(task, source, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true); fail(); }
        catch (IOException expected) { assertEquals("new_receipt_failed", expected.getMessage()); }
        assertFalse(old.exists()); assertFalse(installer.findActive(task.getPackageName()).isPresent());
        assertEquals(ComponentTaskState.FAILED, tasks.find("new-failure").get().getState());
    }

    @Test public void verifiedInputSurvivesOldCacheDeletionAndRemovalIsNotRepeatedAfterRestart() throws Exception {
        File files = temp.newFolder(), source = archive(); String sha = sha(source); AtomicInteger removals = new AtomicInteger();
        ComponentReinstallTransaction transaction = new ComponentReinstallTransaction(files, "restart", "restart");
        File input = transaction.prepare("rootfs_wine_10.0", source.length(), sha, source, () -> {}, () -> { removals.incrementAndGet(); Files.delete(source.toPath()); });
        File again = new ComponentReinstallTransaction(files, "restart", "restart").prepare("rootfs_wine_10.0", bytes.length, sha, source, () -> {}, removals::incrementAndGet);
        assertEquals(input, again); assertEquals(1, removals.get()); assertArrayEquals(bytes, Files.readAllBytes(again.toPath()));
    }

    @Test public void clearingAnOwnerAlsoReclaimsInputsLeftBeforeRemoval() throws Exception {
        File files = temp.newFolder(), source = archive();
        ComponentReinstallTransaction tx = new ComponentReinstallTransaction(files, "preflight", "batch");
        try { tx.prepare("rootfs_wine_10.0", source.length(), sha(source), source,
            () -> { throw new IOException("preflight_failed"); }, () -> fail()); fail(); }
        catch (IOException expected) { assertEquals("preflight_failed", expected.getMessage()); }
        File input = new File(new ComponentStoragePaths(files).getRoot(), "reinstall/preflight/payload.archive");
        assertTrue(input.isFile());
        ComponentReinstallTransaction.discardOwnedInputs(files, "unrelated"); assertTrue(input.isFile());
        ComponentReinstallTransaction.discardOwnedInputs(files, "batch"); assertFalse(input.exists());
        assertTrue(source.isFile());
    }

    @Test public void committedContentIsSkippedButDamagedContentIsRemovedAgain() throws Exception {
        File files = temp.newFolder(), source = archive(), installed = new File(files, "new/payload/content"); write(installed);
        AtomicInteger removals = new AtomicInteger(); String sha = sha(source);
        ComponentReinstallTransaction transaction = new ComponentReinstallTransaction(files, "done", "done");
        transaction.prepare("rootfs_wine_10.0", bytes.length, sha, source, () -> {}, removals::incrementAndGet);
        transaction.installed(installed.getParentFile());
        transaction.prepare("rootfs_wine_10.0", bytes.length, sha, source, () -> {}, removals::incrementAndGet); assertEquals(1, removals.get());
        Files.write(installed.toPath(), new byte[1]);
        transaction.prepare("rootfs_wine_10.0", bytes.length, sha, source, () -> {}, removals::incrementAndGet); assertEquals(2, removals.get());
    }

    @Test public void offlineOwnerCanCleanButUnrelatedMutatorAndClosedLeaseCannot() throws Exception {
        File files = temp.newFolder(); String id = "rootfs_box64_0.4.4";
        File old = new File(new ComponentStoragePaths(files).getInstallDirectory(), id + "/versions/old/file"); write(old);
        OfflineBundleLease lease = OfflineBundleLease.acquire(files);
        ComponentMaintenance owned = new ComponentMaintenance(files, null, lease);
        try {
            try { new ComponentMaintenance(files).uninstall(id); fail(); } catch (IOException expected) { assertEquals("offline_installation_busy", expected.getMessage()); }
            owned.uninstall(id); assertFalse(old.exists());
        } finally { lease.close(); }
        try { owned.uninstall(id); fail(); } catch (IOException expected) { assertEquals("offline_lease_not_owned", expected.getMessage()); }
    }

    private static ArchiveFileOperations operations() {
        return new ArchiveFileOperations() {
            public void createSymbolicLink(String target, File link) throws IOException { Files.createSymbolicLink(link.toPath(), Paths.get(target)); }
            public void createHardLink(File target, File link) throws IOException { Files.createLink(link.toPath(), target.toPath()); }
            public void applyMode(File file, int mode) { file.setExecutable((mode & 0111) != 0, false); }
            public boolean isSymbolicLink(File file) { return Files.isSymbolicLink(file.toPath()); }
        };
    }
}
