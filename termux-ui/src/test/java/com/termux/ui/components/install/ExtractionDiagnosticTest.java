package com.termux.ui.components.install;

import com.termux.ui.components.DownloadControl;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class ExtractionDiagnosticTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static final class Operations implements ArchiveFileOperations {
        boolean fail;
        public void createSymbolicLink(String target, File link) throws IOException {
            Files.createSymbolicLink(link.toPath(), new File(target).toPath());
        }
        public void createHardLink(File target, File link) throws IOException {
            Files.createLink(link.toPath(), target.toPath());
        }
        public boolean isSymbolicLink(File path) { return Files.isSymbolicLink(path.toPath()); }
        public void applyMode(File file, int mode) throws IOException {
            if (fail) throw new IOException("private /data/user/0/secret", new IOException("chmod failed: ENOSPC"));
        }
    }

    @Test public void identifiesBoundedCategoriesWithoutLeakingCauseText() {
        for (String[] example : new String[][] {
            {"ENOSPC", "no_space"}, {"EACCES", "permission_denied"}, {"EPERM", "permission_denied"},
            {"EROFS", "read_only"}, {"unrecognized /private/secret?token=value", "io_error"}
        }) {
            ComponentInstallException error = ExtractionDiagnostic.failure("write_file", "bin/runtime",
                new IOException("outer", new IOException(example[0])));
            assertEquals("extract_"+example[1], error.getErrorCode());
            assertTrue(error.getMessage().contains("phase=write_file"));
            assertTrue(error.getMessage().contains("entry=bin/runtime"));
            assertFalse(error.getMessage().contains("secret"));
        }
        assertEquals("extract_corrupt_or_truncated", ExtractionDiagnostic.failure("read_payload", "bin/a",
            new EOFException()).getErrorCode());
        ComponentInstallException bounded = ExtractionDiagnostic.failure("read_entry", "a\n"+new String(new char[1000]).replace('\0', 'b'), new IOException());
        assertTrue(bounded.getMessage().length() < 300);
        assertFalse(bounded.getMessage().contains("\n"));
        assertTrue(ExtractionDiagnostic.failure("read_entry", "/private/data", new IOException())
            .getMessage().contains("entry=<archive>"));
    }

    @Test public void actualFilesystemFailurePersistsDiagnosisRetainsOldActiveAndAllowsRetry() throws Exception {
        File root = temporary.newFolder();
        File archive = new File(root, "runtime.tar");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new FileOutputStream(archive))) {
            TarArchiveEntry entry = new TarArchiveEntry("bin/runtime");
            entry.setSize(3); entry.setMode(0755);
            tar.putArchiveEntry(entry); tar.write(new byte[]{1,2,3}); tar.closeArchiveEntry();
        }
        Operations operations = new Operations();
        FileComponentTaskRepository repository = new FileComponentTaskRepository(new File(root, "tasks"));
        ComponentInstaller installer = new ComponentInstaller(repository, new File(root, "install"), operations, 100, 10000);
        ComponentTask first = verified("first", 1, archive);
        repository.save(first);
        InstalledComponent old = installer.install(first, archive, ComponentInstallListener.NONE);
        ComponentTask second = verified("second", 2, archive);
        repository.save(second);
        operations.fail = true;
        try {
            installer.install(second, archive, ComponentInstallListener.NONE);
            fail("injected chmod error must fail");
        } catch (ComponentInstallException expected) {
            assertEquals("extract_no_space", expected.getErrorCode());
            assertTrue(expected.getMessage().contains("phase=apply_mode; entry=bin/runtime"));
            assertNotNull(expected.getCause());
        }
        assertEquals(old.getDirectory(), installer.findActive("runtime").get().getDirectory());
        assertEquals(ComponentTaskState.FAILED, repository.find("second").get().getState());
        assertEquals("extract_no_space", repository.find("second").get().getErrorCode());
        assertTrue(repository.find("second").get().getErrorMessage().contains("entry=bin/runtime"));
        assertTrue(archive.isFile());
        assertFalse(new File(root, "install/.staging/second").exists());
        operations.fail = false;
        ComponentTask retry = verified("retry", 2, archive);
        repository.save(retry);
        installer.install(retry, archive, ComponentInstallListener.NONE);
        assertEquals(2, installer.findActive("runtime").get().getVersion());
    }

    @Test public void truncatedCompressedInputReportsDecoderFailure() throws Exception {
        File archive = temporary.newFile("truncated.tar.xz");
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (org.tukaani.xz.XZOutputStream xz = new org.tukaani.xz.XZOutputStream(compressed,
                new org.tukaani.xz.LZMA2Options());
             TarArchiveOutputStream tar = new TarArchiveOutputStream(xz)) {
            TarArchiveEntry entry = new TarArchiveEntry("bin/runtime");
            byte[] data = new byte[10000]; new java.util.Random(42).nextBytes(data);
            entry.setSize(data.length); tar.putArchiveEntry(entry); tar.write(data); tar.closeArchiveEntry();
        }
        byte[] full = compressed.toByteArray();
        Files.write(archive.toPath(), java.util.Arrays.copyOf(full, full.length/2));
        try {
            new SafeTarXzExtractor(new Operations(), 100, 100000).extract(archive, temporary.newFolder(), DownloadControl.CONTINUE);
            fail("truncated payload must fail");
        } catch (ComponentInstallException error) {
            assertEquals("extract_corrupt_or_truncated", error.getErrorCode());
            assertTrue(error.getMessage().contains("phase=read_"));
        }
    }

    @Test public void parentDirectoryFailureIncludesEntryAndPhaseWithoutInventingItsCause() throws Exception {
        File destination = temporary.newFolder();
        Files.write(new File(destination, "bin").toPath(), new byte[]{1});
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(bytes)) {
            TarArchiveEntry entry = new TarArchiveEntry("bin/runtime");
            entry.setSize(1); tar.putArchiveEntry(entry); tar.write(1); tar.closeArchiveEntry();
        }
        try {
            SafeTarXzExtractor.extractTar(new ByteArrayInputStream(bytes.toByteArray()), destination,
                DownloadControl.CONTINUE, new Operations(), 10, 1000);
            fail("a regular file cannot be a parent directory");
        } catch (ComponentInstallException error) {
            assertEquals("extract_io_error", error.getErrorCode());
            assertTrue(error.getMessage().contains("phase=prepare_parent; entry=bin/runtime"));
            assertFalse(error.getMessage().contains(destination.getAbsolutePath()));
        }
    }

    private static ComponentTask verified(String task, int version, File archive) {
        return ComponentTask.queued(task, "runtime", version, "https://example.invalid/runtime.tar", archive.length(), "")
            .transition(ComponentTaskState.VERIFIED, archive.length(), "", "", "", "");
    }
}
