package com.termux.ui.components.install;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.termux.ui.components.DownloadControl;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.XZOutputStream;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;

public class ComponentInstallerTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void vortekReplacementStopsConsumerAndRetriesARealForceStopFailure() throws Exception {
        Fixture fixture = fixture();
        com.termux.ui.data.GameStoragePaths paths = new com.termux.ui.data.GameStoragePaths(fixture.root);
        com.termux.ui.wine.data.FileRuntimeProfileRepository profiles =
            new com.termux.ui.wine.data.FileRuntimeProfileRepository(paths.getProfilesDirectory());
        com.termux.ui.wine.domain.RuntimeProfile profile = com.termux.ui.wine.domain.RuntimeProfilePresets.create(
            "game", com.termux.ui.wine.domain.RuntimeProfilePreset.RECOMMENDED);
        profiles.save(profile);
        File record = new File(paths.getProfilesDirectory(), "game.properties");
        java.util.Properties data = new java.util.Properties();
        try (InputStream input = new FileInputStream(record)) { data.load(input); }
        for (String key : data.stringPropertyNames())
            if (key.startsWith("environment.") && key.endsWith(".key") &&
                    com.termux.ui.wine.domain.ZinkComponents.KEY.equals(data.getProperty(key)))
                data.setProperty(key.substring(0, key.length() - 3) + "value", "invalid-test-selection");
        try (OutputStream output = new FileOutputStream(record)) { data.store(output, null); }
        String id = com.termux.ui.wine.domain.VortekComponents.ID;
        java.util.List<File> publications = new java.util.ArrayList<>();
        java.util.List<String> stopped = new java.util.ArrayList<>();
        boolean[] stopFails = {false};
        com.termux.ui.api.LocalGamesHost host = new com.termux.ui.api.LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public void forceStopRuntimeProcesses(java.util.List<String> scopes) throws com.termux.ui.api.LaunchHostException {
                stopped.addAll(scopes);
                if (stopFails[0]) throw new com.termux.ui.api.LaunchHostException("runtime_force_stop_failed", true, null);
            }
        };
        fixture.installer.setRuntimeComponentActivator(new RuntimeComponentActivator() {
            @Override public void beforeReplace(ComponentTask task) throws IOException {
                com.termux.ui.service.ComponentMutationStop.stop(fixture.root, host, task.getPackageName());
            }
            @Override public void activate(ComponentTask task, File directory) throws IOException {
                com.termux.ui.service.ComponentMutationStop.stop(fixture.root, host, task.getPackageName());
                publications.add(directory);
            }
        });
        // Synthetic payload exercises extraction, the production maintenance gate, and pointer publication.
        File archive = vortekArchive();
        ComponentTask first = ComponentTask.queued("first", id, 1, "https://example.invalid/vortek.tar.xz",
            archive.length(), sha256(archive)).transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(first);
        InstalledComponent installed = fixture.installer.install(first, archive, ComponentInstallListener.NONE);
        assertEquals(ComponentTaskState.INSTALLED, fixture.repository.find("first").get().getState());
        assertEquals(1, publications.size());

        data.setProperty("graphicsDriver", id);
        try (OutputStream output = new FileOutputStream(record)) { data.store(output, null); }
        com.termux.ui.wine.data.FileLaunchTaskRepository launches =
            new com.termux.ui.wine.data.FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        com.termux.ui.wine.domain.LaunchTask active = com.termux.ui.wine.domain.LaunchTask.queued("active", "game", 1);
        launches.save(active);
        ComponentTask second = ComponentTask.queued("second", id, 1, first.getUrl(), archive.length(), sha256(archive))
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(second);
        stopFails[0] = true;
        try { fixture.installer.install(second, archive, com.termux.ui.components.DownloadControl.CONTINUE,
                ComponentInstallListener.NONE, true); fail("failed force stop must prevent publication"); }
        catch (IOException expected) { assertEquals("runtime_force_stop_failed", expected.getMessage()); }
        assertEquals(com.termux.ui.wine.domain.LaunchTaskState.CANCELLED, launches.find("active").get().getState());
        assertTrue(stopped.contains(new File(paths.getLaunchSpecsDirectory(), "active.launchspec").getAbsolutePath()));
        assertEquals(1, publications.size());
        com.termux.ui.wine.domain.OpenGLComponents.validatePayload(installed.getDirectory(), id);
        assertEquals(installed.getDirectory(), fixture.installer.findActive(id).get().getDirectory());
        assertEquals(ComponentTaskState.FAILED, fixture.repository.find("second").get().getState());

        stopFails[0] = false;
        ComponentTask retry = ComponentTask.queued("retry", id, 1, first.getUrl(), archive.length(), sha256(archive))
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(retry);
        InstalledComponent retried = fixture.installer.install(retry, archive, com.termux.ui.components.DownloadControl.CONTINUE,
            ComponentInstallListener.NONE, true);
        assertEquals(2, publications.size());
        assertEquals(ComponentTaskState.INSTALLED, fixture.repository.find("retry").get().getState());
        assertEquals(retried.getDirectory(), fixture.installer.findActive(id).get().getDirectory());
    }

    @Test public void contentDigestDifferenceDoesNotBlockInstallation() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("different-digest.tar.xz", "bin/runtime", "runtime");
        ComponentTask task = fixture.verified("different-digest", 1, archive).withVerifiedSha256(
            "0000000000000000000000000000000000000000000000000000000000000000");
        fixture.repository.save(task);
        InstalledComponent installed = fixture.installer.install(task, archive, ComponentInstallListener.NONE);
        assertEquals("runtime", text(new File(installed.getDirectory(), "bin/runtime")));
        assertEquals(sha256(archive), installed.getSha256());
    }

    @Test public void explicitSameRevisionReinstallExtractsFreshBytesEvenWhenOldTreeIsDamaged() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("same-version.tar.xz", "bin/runtime", "original");
        InstalledComponent first = fixture.installer.install(fixture.verified("first", 1, archive), archive,
            ComponentInstallListener.NONE);
        Files.write(new File(first.getDirectory(), "bin/runtime").toPath(), "damaged".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(first.getDirectory(), "old-only").toPath(), new byte[]{1});
        InstalledComponent second = fixture.installer.install(fixture.verified("explicit", 1, archive), archive,
            DownloadControl.CONTINUE, ComponentInstallListener.NONE, true);
        assertEquals(first.getDirectory(), second.getDirectory());
        assertEquals("v1", second.getDirectory().getName());
        assertFalse(new File(second.getDirectory(), "old-only").exists());
        assertEquals("original", text(new File(second.getDirectory(), "bin/runtime")));
        assertEquals(second.getDirectory(), fixture.installer.findActive("runtime").get().getDirectory());
    }

    @Test public void onlineAndOfflineInstallUseTheSamePathWithoutPublishingOfflineRuntime() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("online-offline.tar.xz", "bin/runtime", "original");
        InstalledComponent online = fixture.installer.install(fixture.verified("online", 1, archive), archive,
            ComponentInstallListener.NONE);
        Files.write(new File(online.getDirectory(), "old-only").toPath(), new byte[]{1});
        fixture.installer.setRuntimeComponentActivator((task, dir) -> fail("offline must not activate host runtime"));
        fixture.installer.setInstallationPublisher((task, dir) -> fail("offline must not publish host runtime"));
        InstalledComponent offline = fixture.installer.installLocal(fixture.verified("offline.current", 1, archive), archive,
            DownloadControl.CONTINUE, ComponentInstallListener.NONE);
        assertEquals(online.getDirectory(), offline.getDirectory());
        assertFalse(new File(offline.getDirectory(), "old-only").exists());
        assertTrue(new ComponentInstallationReader(fixture.installRoot).isInstalledBy(offline, "offline.current"));
    }

    @Test public void failedSameVersionPublicationLeavesNoConsumableInstallation() throws Exception {
        Fixture fixture = fixture(); File archive = archive("failed-replacement.tar.xz", "bin/runtime", "original");
        InstalledComponent old = fixture.installer.install(fixture.verified("old", 1, archive), archive, ComponentInstallListener.NONE);
        fixture.installer.setInstallationPublisher((task, directory) -> { throw new IOException("injected publication failure"); });
        try {
            fixture.installer.install(fixture.verified("new", 1, archive), archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true);
            fail("publication must fail");
        } catch (IOException expected) { assertEquals("injected publication failure", expected.getMessage()); }
        assertEquals(ComponentTaskState.FAILED, fixture.repository.find("new").get().getState());
        assertFalse(fixture.installer.findActive("runtime").isPresent()); assertFalse(old.getDirectory().exists());
    }

    @Test public void interruptedBatchCleanupUsesReceiptOwnershipAndProtectsActiveAndLaterInstalls() throws Exception {
        Fixture fixture = fixture(); File archive = archive("cleanup.tar.xz", "bin/runtime", "original");
        String batch = "12345678-1234-1234-1234-123456789abc", owner = "offline." + batch + ".one";
        InstalledComponent old = fixture.installer.installLocal(fixture.verified(owner, 1, archive), archive,
            DownloadControl.CONTINUE, ComponentInstallListener.NONE);
        ComponentTask interrupted = fixture.verified(owner, 1, archive).transition(ComponentTaskState.INSTALLING,
            archive.length(), "", "", "", "");
        fixture.repository.save(interrupted);
        fixture.installer.cleanupLocalBatch(batch); assertTrue(old.getDirectory().isDirectory());
        // A different task can later install into the same path. An old batch may not reclaim it.
        InstalledComponent later = fixture.installer.installLocal(fixture.verified("offline.later", 1, archive), archive,
            DownloadControl.CONTINUE, ComponentInstallListener.NONE);
        File pointer = new File(fixture.installRoot, "runtime/active.properties");
        Files.write(pointer.toPath(), "schemaVersion=1\nactive=\nprevious=\n".getBytes(StandardCharsets.UTF_8));
        fixture.repository.save(interrupted);
        fixture.installer.cleanupLocalBatch(batch); assertTrue(later.getDirectory().isDirectory());
        // A directory genuinely published by the interrupted task, with no references, is reclaimed.
        fixture.installer.installLocal(fixture.verified(owner, 1, archive), archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE);
        Files.write(pointer.toPath(), "schemaVersion=1\nactive=\nprevious=\n".getBytes(StandardCharsets.UTF_8));
        fixture.repository.save(interrupted);
        fixture.installer.cleanupLocalBatch(batch); assertFalse(old.getDirectory().exists());
        assertEquals(ComponentTaskState.CANCELLED, fixture.repository.find(owner).get().getState());
    }

    @Test public void interruptedBatchCleanupPreservesPreviousVersionForRollback() throws Exception {
        Fixture fixture = fixture(); File archive = archive("previous.tar.xz", "bin/runtime", "original");
        String batch = "12345678-1234-1234-1234-123456789abc", owner = "offline." + batch + ".previous";
        fixture.installer.installLocal(fixture.verified(owner, 1, archive), archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE);
        ComponentTask interrupted = fixture.verified(owner, 1, archive).transition(ComponentTaskState.INSTALLING,
            archive.length(), "", "", "", ""); fixture.repository.save(interrupted);
        fixture.installer.install(fixture.verified("other-version", 2, archive), archive, ComponentInstallListener.NONE);
        fixture.installer.cleanupLocalBatch(batch);
        assertEquals(1, fixture.installer.rollback("runtime").getVersion());
    }

    @Test
    public void stagesTwoImmutableVersionsAndRollsBackPointer() throws Exception {
        Fixture fixture = fixture();
        File firstArchive = archive("first.tar.xz", "bin/runtime", "v1");
        ComponentTask first = fixture.verified("task-1", 1, firstArchive);

        InstalledComponent firstInstalled = fixture.installer.install(first, firstArchive,
            ComponentInstallListener.NONE);

        assertEquals("v1", text(new File(firstInstalled.getDirectory(), "bin/runtime")));
        assertEquals(ComponentTaskState.INSTALLED,
            fixture.repository.find("task-1").get().getState());

        File secondArchive = archive("second.tar.xz", "bin/runtime", "v2");
        ComponentTask second = fixture.verified("task-2", 2, secondArchive);
        InstalledComponent secondInstalled = fixture.installer.install(second, secondArchive,
            ComponentInstallListener.NONE);
        assertEquals(2, fixture.installer.findActive("runtime").get().getVersion());
        assertFalse(firstInstalled.getDirectory().equals(secondInstalled.getDirectory()));

        InstalledComponent rolledBack = fixture.installer.rollback("runtime");

        assertEquals(1, rolledBack.getVersion());
        assertEquals(1, fixture.installer.findActive("runtime").get().getVersion());
        assertTrue(secondInstalled.getDirectory().isDirectory());
    }

    /** Covers a component described without a pre-known sha256. The archive is still hashed and
     *  the computed digest both becomes the receipt's sha256 and lets a later "is this already
     *  installed" check succeed. */
    @Test
    public void installsWithoutAPreknownSha256TrustsTheComputedDigest() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("hangover.tar.xz", "bin/runtime", "hangover-contents");
        ComponentTask task = ComponentTask.queued("task-tofu", "rootfs_hangover_11.16",
                1, "https://example.invalid/hangover.tar.xz", archive.length(), "")
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(task);
        String expectedSha256 = sha256(archive);

        InstalledComponent installed = fixture.installer.install(task, archive,
            ComponentInstallListener.NONE);

        assertEquals(expectedSha256, installed.getSha256());
        InstalledComponent active = fixture.installer.findActive("rootfs_hangover_11.16")
            .get();
        assertEquals(expectedSha256, active.getSha256());
        assertFalse(active.getSha256().isEmpty());
    }

    @Test
    public void installsVerifiedPlainTarSourceComponent() throws Exception {
        Fixture fixture = fixture();
        File archive = plainTar("upstream.tar", "packages/runtime.deb", "deb");
        ComponentTask task = fixture.verified("task-source", 1, archive);

        InstalledComponent installed = fixture.installer.install(task, archive,
            ComponentInstallListener.NONE);

        assertEquals("deb", text(new File(installed.getDirectory(), "packages/runtime.deb")));
        assertEquals(ComponentTaskState.INSTALLED,
            fixture.repository.find("task-source").get().getState());
    }

    @Test
    public void publishesRawNonArchivePayloadVerbatim() throws Exception {
        Fixture fixture = fixture();
        // An ar archive (Debian .deb) is not a tar, so the installer must publish it as-is for a
        // shell step to install -- named from the download URL's basename.
        File deb = rawArchive("box64.deb", "box64 package bytes");
        ComponentTask task = ComponentTask.queued("task-deb", "rootfs_box64_0.4.4", 1,
                "https://example.invalid/box64-android_0.4.5_arm64.deb", deb.length(), sha256(deb))
            .transition(ComponentTaskState.VERIFIED, deb.length(), "", "", "", "");
        fixture.repository.save(task);

        InstalledComponent installed = fixture.installer.install(task, deb,
            ComponentInstallListener.NONE);

        File published = new File(installed.getDirectory(), "box64-android_0.4.5_arm64.deb");
        assertTrue(published.isFile());
        assertEquals("!<arch>\nbox64 package bytes", text(published));
        assertEquals(ComponentTaskState.INSTALLED,
            fixture.repository.find("task-deb").get().getState());
    }

    @Test
    public void keepsZstdImageCompressedAndReusesItsImmutableVersion() throws Exception {
        Fixture fixture = fixture();
        File archive = temporaryFolder.newFile("rootfs.tar.zst");
        byte[] payload = {0x28, (byte) 0xb5, 0x2f, (byte) 0xfd, 0x20, 0x00, 0x01, 0x00, 0x00};
        Files.write(archive.toPath(), payload);
        String image = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT;
        String name = "rootfs-ubuntu2604-hangover-pdb2-minimal-v1.tar.zst";
        ComponentTask task = ComponentTask.queued("image-1", image, 1,
                "https://example.invalid/" + name, archive.length(), sha256(archive))
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(task);
        InstalledComponent first = fixture.installer.install(task, archive, ComponentInstallListener.NONE);
        org.junit.Assert.assertArrayEquals(payload, Files.readAllBytes(new File(first.getDirectory(), name).toPath()));
        assertFalse(new File(first.getDirectory(), "usr").exists());
        ComponentTask retry = ComponentTask.queued("image-2", image, 1,
                "https://example.invalid/" + name, archive.length(), sha256(archive))
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
        fixture.repository.save(retry);
        InstalledComponent second = fixture.installer.install(retry, archive, ComponentInstallListener.NONE);
        assertEquals(first.getDirectory(), second.getDirectory());
        assertEquals(sha256(archive), second.getSha256());
    }

    @Test
    public void publishesRawPayloadWithPercentEncodedUrlBasenamePreservingExtension() throws Exception {
        Fixture fixture = fixture();
        // Regression test: a release asset basename containing a percent-encoded character (here
        // "%2B" for a literal "+", as GitHub release URLs produce) must still be decoded to a safe
        // name that keeps its ".deb" extension -- not fall back to "<packageName>.payload", which
        // setup-container.sh's "find ... -name '*.deb'" dispatch would silently never match.
        File deb = rawArchive("box64.deb", "box64 package bytes");
        ComponentTask task = ComponentTask.queued("task-deb-encoded", "rootfs_box64_0.4.4", 1,
                "https://example.invalid/box64-android_0.4.5%2B20260908T103809.4e5f180-1_arm64.deb",
                deb.length(), sha256(deb))
            .transition(ComponentTaskState.VERIFIED, deb.length(), "", "", "", "");
        fixture.repository.save(task);

        InstalledComponent installed = fixture.installer.install(task, deb,
            ComponentInstallListener.NONE);

        File published = new File(installed.getDirectory(),
            "box64-android_0.4.5+20260908T103809.4e5f180-1_arm64.deb");
        assertTrue(published.isFile());
        assertEquals(ComponentTaskState.INSTALLED,
            fixture.repository.find("task-deb-encoded").get().getState());
    }

    @Test
    public void traversalFailurePreservesPreviousActiveVersion() throws Exception {
        Fixture fixture = fixture();
        File firstArchive = archive("first.tar.xz", "bin/runtime", "v1");
        fixture.installer.install(fixture.verified("task-1", 1, firstArchive), firstArchive,
            ComponentInstallListener.NONE);
        File malicious = archive("malicious.tar.xz", "../escape", "owned");
        ComponentTask second = fixture.verified("task-2", 2, malicious);

        try {
            fixture.installer.install(second, malicious, ComponentInstallListener.NONE);
            fail("path traversal must fail");
        } catch (ComponentInstallException expected) {
            assertEquals("path_traversal", expected.getErrorCode());
        }

        assertEquals(1, fixture.installer.findActive("runtime").get().getVersion());
        assertEquals(ComponentTaskState.FAILED,
            fixture.repository.find("task-2").get().getState());
        assertFalse(new File(fixture.root, "escape").exists());
    }

    @Test
    public void changedArchiveFailsBeforePointerMutation() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("runtime.tar.xz", "bin/runtime", "v1");
        ComponentTask task = fixture.verified("task-1", 1, archive);
        try (FileOutputStream output = new FileOutputStream(archive, true)) {
            output.write(1);
        }

        try {
            fixture.installer.install(task, archive, ComponentInstallListener.NONE);
            fail("changed verified archive must fail");
        } catch (ComponentInstallException expected) {
            assertEquals("archive_size_mismatch", expected.getErrorCode());
        }

        assertFalse(fixture.installer.findActive("runtime").isPresent());
        assertEquals(ComponentTaskState.FAILED,
            fixture.repository.find("task-1").get().getState());
    }

    @Test
    public void pauseDuringStagingCleansStagingAndPersistsPause() throws Exception {
        Fixture fixture = fixture();
        File archive = archive("runtime.tar.xz", "bin/runtime", "v1");
        ComponentTask task = fixture.verified("task-1", 1, archive);

        try {
            fixture.installer.install(task, archive, () -> DownloadControl.Decision.PAUSE,
                ComponentInstallListener.NONE);
            fail("pause must interrupt staging");
        } catch (InstallInterruptedException expected) {
            assertEquals(DownloadControl.Decision.PAUSE, expected.getDecision());
        }

        assertEquals(ComponentTaskState.PAUSED,
            fixture.repository.find("task-1").get().getState());
        assertFalse(new File(fixture.installRoot, ".staging/task-1").exists());
        assertFalse(fixture.installer.findActive("runtime").isPresent());
    }

    private Fixture fixture() throws Exception {
        File root = temporaryFolder.newFolder();
        FileComponentTaskRepository repository = new FileComponentTaskRepository(
            new File(root, "tasks"));
        File installRoot = new File(root, "install");
        ComponentInstaller installer = new ComponentInstaller(repository, installRoot,
            new JvmArchiveFileOperations(), 100, 1024 * 1024);
        return new Fixture(root, installRoot, repository, installer);
    }

    private File vortekArchive() throws Exception {
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        byte[] elf = new byte[64];
        elf[0] = 0x7f; elf[1] = 'E'; elf[2] = 'L'; elf[3] = 'F'; elf[4] = 2; elf[5] = 1; elf[18] = (byte) 183;
        files.put("lib/libvulkan_vortek.so", elf);
        files.put("bin/vortek-probe", elf);
        files.put("build.properties", ("commit=" + com.termux.ui.wine.domain.VortekComponents.SOURCE_COMMIT +
            "\nprotocol=termux-v1\narchitecture=aarch64\nlibc=glibc\n").getBytes(StandardCharsets.UTF_8));
        files.put("LICENSE", "LGPL-2.1".getBytes(StandardCharsets.UTF_8));
        StringBuilder sums = new StringBuilder();
        for (java.util.Map.Entry<String, byte[]> entry : files.entrySet()) {
            for (byte value : MessageDigest.getInstance("SHA-256").digest(entry.getValue()))
                sums.append(String.format(Locale.ROOT, "%02x", value & 255));
            sums.append("  ").append(entry.getKey()).append('\n');
        }
        files.put("SHA256SUMS", sums.toString().getBytes(StandardCharsets.US_ASCII));
        File archive = new File(temporaryFolder.getRoot(), "vortek-gate.tar.xz");
        try (OutputStream output = new FileOutputStream(archive);
             XZOutputStream xz = new XZOutputStream(output, new LZMA2Options());
             TarArchiveOutputStream tar = new TarArchiveOutputStream(xz)) {
            for (java.util.Map.Entry<String, byte[]> entry : files.entrySet()) {
                TarArchiveEntry item = new TarArchiveEntry(entry.getKey());
                item.setSize(entry.getValue().length); item.setMode(0755);
                tar.putArchiveEntry(item); tar.write(entry.getValue()); tar.closeArchiveEntry();
            }
            tar.finish();
        }
        return archive;
    }

    private File archive(String name, String path, String value) throws Exception {
        File file = new File(temporaryFolder.getRoot(), name);
        byte[] content = value.getBytes(StandardCharsets.UTF_8);
        try (OutputStream fileOutput = new FileOutputStream(file);
             XZOutputStream xz = new XZOutputStream(fileOutput, new LZMA2Options());
             TarArchiveOutputStream tar = new TarArchiveOutputStream(xz)) {
            TarArchiveEntry entry = new TarArchiveEntry(path);
            entry.setMode(0755);
            entry.setSize(content.length);
            tar.putArchiveEntry(entry);
            tar.write(content);
            tar.closeArchiveEntry();
            tar.finish();
        }
        return file;
    }

    private File plainTar(String name, String path, String value) throws Exception {
        File file = new File(temporaryFolder.getRoot(), name);
        byte[] content = value.getBytes(StandardCharsets.UTF_8);
        try (OutputStream fileOutput = new FileOutputStream(file);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(fileOutput)) {
            TarArchiveEntry entry = new TarArchiveEntry(path);
            entry.setMode(0644);
            entry.setSize(content.length);
            tar.putArchiveEntry(entry);
            tar.write(content);
            tar.closeArchiveEntry();
            tar.finish();
        }
        return file;
    }

    private File rawArchive(String name, String value) throws Exception {
        File file = new File(temporaryFolder.getRoot(), name);
        try (OutputStream output = new FileOutputStream(file)) {
            output.write("!<arch>\n".getBytes(StandardCharsets.US_ASCII));
            output.write(value.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    private static String text(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder();
        for (byte item : digest.digest()) {
            result.append(String.format(Locale.US, "%02x", item & 0xff));
        }
        return result.toString();
    }

    private static final class Fixture {
        final File root;
        final File installRoot;
        final FileComponentTaskRepository repository;
        final ComponentInstaller installer;

        Fixture(File root, File installRoot, FileComponentTaskRepository repository,
                ComponentInstaller installer) {
            this.root = root;
            this.installRoot = installRoot;
            this.repository = repository;
            this.installer = installer;
        }

        ComponentTask verified(String taskId, int version, File archive) throws Exception {
            ComponentTask task = ComponentTask.queued(taskId, "runtime", version,
                "https://example.invalid/runtime.tar.xz", archive.length(), sha256(archive))
                .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
            repository.save(task);
            return task;
        }
    }

    private static final class JvmArchiveFileOperations implements ArchiveFileOperations {
        @Override
        public void createSymbolicLink(String target, File link) throws IOException {
            Files.createSymbolicLink(link.toPath(), new File(target).toPath());
        }

        @Override
        public void createHardLink(File target, File link) throws IOException {
            Files.createLink(link.toPath(), target.toPath());
        }

        @Override
        public void applyMode(File file, int mode) {
            // JVM tests validate content and paths; Android Os.chmod owns mode fidelity.
        }

        @Override
        public boolean isSymbolicLink(File file) {
            return Files.isSymbolicLink(file.toPath());
        }
    }
}
