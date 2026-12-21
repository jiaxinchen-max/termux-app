package com.termux.ui.wine.service;

import com.termux.ui.components.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.*;
import com.termux.ui.service.RuntimeInstallationGate;
import com.termux.ui.wine.domain.TurnipComponents;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Real catalog/archive regression for the receipt-only Turnip installed on the Mi11. */
public class TurnipPreparationReadinessTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String ID = "native-turnip-mesa-27.0.0-20261129-r1";
    private static final String NESTED = "glibc/opt/libs/mesa/" + ID.substring(7) + ".7z";

    @Test public void receiptAndOriginalArchiveAreReextractedWithoutChangingOldFiles() throws Exception {
        Fixture f = new Fixture();
        byte[] original = Files.readAllBytes(new File(f.old, NESTED).toPath());
        f.prepare();
        File active = f.active();
        assertEquals(1, f.enqueued);
        assertNotEquals(f.old, active);
        assertTrue(active.getName().endsWith("-repair-1"));
        TurnipComponents.validatePayload(active);
        assertArrayEquals(original, Files.readAllBytes(new File(active, NESTED).toPath()));
        assertArrayEquals(original, Files.readAllBytes(new File(f.old, NESTED).toPath()));
        assertFalse(new File(f.old, "lib").exists());
        assertTrue(RuntimeInstallationGate.ownsDependency(f.files, "parent", "repair-1"));
        f.prepare();
        assertEquals("Complete active payload must be reused", 1, f.enqueued);
    }

    @Test public void corruptNormalizedLibraryTriggersFiniteNewExtraction() throws Exception {
        Fixture f = new Fixture();
        f.prepare();
        File broken = f.active();
        Files.write(new File(broken, "lib/libvulkan_freedreno.so").toPath(), new byte[]{0});
        f.prepare();
        assertEquals(2, f.enqueued);
        assertNotEquals(broken, f.active());
        TurnipComponents.validatePayload(f.active());
        assertArrayEquals(new byte[]{0}, Files.readAllBytes(new File(broken, "lib/libvulkan_freedreno.so").toPath()));
    }

    @Test(timeout=10000) public void installedTaskWithMissingFilesFailsImmediatelyInsteadOfWaitingThirtyMinutes() throws Exception {
        Fixture f = new Fixture();
        f.simulateInvalidSuccess = true;
        try { f.prepare(); fail("A durable success flag cannot replace actual files"); }
        catch (IOException expected) { assertEquals("component_prepare_payload_invalid:" + ID, expected.getMessage()); }
        assertEquals(1, f.enqueued);
        assertEquals(f.old, f.active());
    }

    private final class Fixture implements RootfsRuntimeComponentPreparer.Commands {
        final File files = temp.newFolder();
        final ComponentStoragePaths paths = new ComponentStoragePaths(files);
        final FileComponentTaskRepository tasks = new FileComponentTaskRepository(paths.getTasksDirectory());
        final ComponentInstaller installer;
        final ComponentIndex index;
        final ComponentDescriptor descriptor;
        final File archive, old;
        int enqueued;
        boolean simulateInvalidSuccess;

        Fixture() throws Exception {
            String downloads = System.getProperty("turnip.resources"), tools = System.getProperty("opengl.tools");
            assertNotNull("Real Turnip archives are required for this regression", downloads);
            assertNotNull(tools);
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
                index = new ComponentIndexParser().parse(in);
            }
            descriptor = index.find(ID).get();
            archive = new File(downloads, ID + ".tar.xz");
            assertEquals(descriptor.getSha256(), ComponentInstaller.sha256(archive));
            installer = new ComponentInstaller(tasks, paths.getInstallDirectory(), new ArchiveFileOperations() {
                public void createSymbolicLink(String target, File link) throws IOException { Files.createSymbolicLink(link.toPath(), Paths.get(target)); }
                public void createHardLink(File target, File link) throws IOException { Files.createLink(link.toPath(), target.toPath()); }
                public void applyMode(File file, int mode) { if ((mode & 0100) != 0) file.setExecutable(true); }
                public boolean isSymbolicLink(File file) { return Files.isSymbolicLink(file.toPath()); }
            });
            installer.setOpenGLToolsDirectory(new File(tools));
            String name = "v" + descriptor.getVersion() + "-" + descriptor.getSha256().substring(0,12);
            old = new File(paths.getInstallDirectory(), ID + "/versions/" + name);
            File nested = new File(old, NESTED);
            assertTrue(nested.getParentFile().mkdirs());
            Files.copy(new File(downloads, ID + "/" + NESTED).toPath(), nested.toPath());
            Files.write(new File(old, ".wine-component.properties").toPath(),
                ("schemaVersion=1\npackageName=" + ID + "\nversion=" + descriptor.getVersion() + "\nsha256=" + descriptor.getSha256() + "\n").getBytes("UTF-8"));
            Files.write(new File(paths.getInstallDirectory(), ID + "/active.properties").toPath(),
                ("schemaVersion=1\nactive=" + name + "\nprevious=\n").getBytes("UTF-8"));
        }
        File active() throws IOException { return installer.findActive(ID).get().getDirectory(); }
        void prepare() throws IOException {
            new RootfsRuntimeComponentPreparer(files, "parent", index, this).ensure(Collections.singleton(ID));
        }
        public String enqueue(String id) throws IOException {
            String taskId = "repair-" + ++enqueued;
            RuntimeInstallationGate.registerDependency(files, "parent", taskId);
            ComponentTask task = descriptor.createTask(taskId).transition(ComponentTaskState.VERIFIED,
                archive.length(), "", "", "", "");
            if (simulateInvalidSuccess) {
                tasks.save(task.transition(ComponentTaskState.INSTALLING, archive.length(), "", "", "", "")
                    .transition(ComponentTaskState.INSTALLED, archive.length(), "", "", "", ""));
            } else {
                tasks.save(task);
                installer.install(task, archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE);
            }
            return taskId;
        }
        public void resume(String id, boolean retry) { fail("No prior incomplete task in fixture"); }
        public void reconcile() { fail("No incomplete task in fixture"); }
    }
}
