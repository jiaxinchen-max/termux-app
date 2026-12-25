package com.termux.ui.components.offline;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class OfflineBundleSourceTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File root, source;
    private OfflineBundleStore.Job job;
    @Before public void setup() throws Exception {
        root = temp.newFolder("shared"); source = new File(root, "bundle.7z");
        Files.write(source.toPath(), new byte[]{1,2,3,4,5,6});
        job = new OfflineBundleStore.Job(UUID.randomUUID().toString());
    }
    private void reject(Action action, String expected) throws Exception {
        try { action.run(); fail(expected); } catch (IOException error) { assertEquals(expected, error.getMessage()); }
    }
    private interface Action { void run() throws Exception; }

    @Test public void capturesOnlySourceMetadataWithoutCreatingACopy() throws Exception {
        assertEquals(source.getCanonicalFile(), OfflineBundleSource.capture(root, source, 100, job));
        assertEquals(source.getCanonicalPath(), job.sourcePath); assertEquals(6, job.sourceBytes);
        assertEquals(source.getCanonicalFile(), OfflineBundleSource.verify(root, 100, job));
        assertEquals(1, root.listFiles().length);
    }
    @Test public void boundaryRejectsTraversalDirectoriesAndExternalSymlinks() throws Exception {
        File outside = temp.newFile("outside.7z"); Files.write(outside.toPath(), new byte[6]);
        File link = new File(root, "linked.7z"); Files.createSymbolicLink(link.toPath(), outside.toPath());
        for (File file : new File[]{outside, root, link, new File(root, "../outside.7z")})
            reject(() -> OfflineBundleSource.capture(root, file, 100, job), "offline_source_unreadable_reselect");
    }
    @Test public void removedSourceRequiresReselection() throws Exception {
        OfflineBundleSource.capture(root, source, 100, job); assertTrue(source.delete());
        reject(() -> OfflineBundleSource.verify(root, 100, job), "offline_source_unreadable_reselect");
    }
    @Test public void truncatedOrModifiedSourceRequiresReselection() throws Exception {
        OfflineBundleSource.capture(root, source, 100, job); Files.write(source.toPath(), new byte[]{1});
        reject(() -> OfflineBundleSource.verify(root, 100, job), "offline_source_changed_reselect");
        Files.write(source.toPath(), new byte[6]); OfflineBundleSource.capture(root, source, 100, job);
        assertTrue(source.setLastModified(job.sourceModified+10000));
        reject(() -> OfflineBundleSource.verify(root, 100, job), "offline_source_changed_reselect");
    }
    @Test public void replacedParentCannotRedirectTheSourceOutsideSharedStorage() throws Exception {
        File nested = new File(root, "nested"); assertTrue(nested.mkdir());
        File file = new File(nested, "bundle.7z"); Files.write(file.toPath(), new byte[6]);
        OfflineBundleSource.capture(root, file, 100, job);
        assertTrue(file.delete()); assertTrue(nested.delete());
        File outside = temp.newFolder("other"); Files.write(new File(outside,"bundle.7z").toPath(),new byte[6]);
        Files.createSymbolicLink(nested.toPath(), outside.toPath());
        reject(() -> OfflineBundleSource.verify(root, 100, job), "offline_source_unreadable_reselect");
    }
    @Test public void sourceSizeLimitIsEnforcedWithoutReadingTheWholeFile() throws Exception {
        reject(() -> OfflineBundleSource.capture(root, source, 5, job), "offline_archive_limit");
    }
}
