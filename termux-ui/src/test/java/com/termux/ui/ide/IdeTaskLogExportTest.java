package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeTaskLogExportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File jobs, directory, cache;
    private Properties task;
    private IdeTaskLogExport export;
    @Before public void setup() throws Exception {
        File root = temporary.getRoot().getCanonicalFile();
        jobs = new File(root, "jobs"); assertTrue(jobs.mkdir()); cache = new File(root, "cache"); assertTrue(cache.mkdir());
        task = new Properties(); task.setProperty("id", UUID.randomUUID().toString()); task.setProperty("state", "failed");
        task.setProperty("operation", "build"); task.setProperty("project", "sample");
        directory = new File(jobs, task.getProperty("id")); assertTrue(directory.mkdir()); export = new IdeTaskLogExport(cache);
    }
    @Test public void snapshotIncludesRotatedBytesInOrderAndRemainsBoundToSelectedTask() throws Exception {
        byte[] bytes = "before 😀 after\n".getBytes(StandardCharsets.UTF_8);
        int split = "before ".length() + 2;
        Files.write(new File(directory, "output.previous.log").toPath(), Arrays.copyOfRange(bytes, 0, split));
        Files.write(new File(directory, "output.log").toPath(), Arrays.copyOfRange(bytes, split, bytes.length));
        File snapshot = export.create(jobs, task);
        assertEquals(snapshot, export.checked(snapshot.getPath()));
        String text = new String(Files.readAllBytes(snapshot.toPath()), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("id: " + task.getProperty("id"))); assertTrue(text, text.endsWith("before 😀 after\n"));
        Files.write(new File(directory, "output.log").toPath(), "changed".getBytes(StandardCharsets.UTF_8));
        assertEquals(text, new String(Files.readAllBytes(snapshot.toPath()), StandardCharsets.UTF_8));
        export.remove(snapshot.getPath()); assertFalse(snapshot.exists());
    }
    @Test public void oversizedLogDoesNotLeavePartialSnapshot() throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(new File(directory, "output.log"), "rw")) { file.setLength(IdeTaskLogExport.LOG_LIMIT + 1); }
        try { export.create(jobs, task); fail(); } catch (IOException expected) { }
        assertEquals(0, new File(cache, "ide-log-exports").list().length);
    }
    @Test public void redirectedDirectoriesLogsAndExternalCleanupPathsAreRejected() throws Exception {
        File outside = new File(temporary.getRoot().getCanonicalFile(), "outside.txt"); Files.write(outside.toPath(), new byte[]{42});
        File log = new File(directory, "output.log"); Files.createSymbolicLink(log.toPath(), outside.toPath());
        try { export.create(jobs, task); fail(); } catch (IOException expected) { }
        export.remove(outside.getPath()); assertTrue(outside.exists());
        try { export.checked(outside.getPath()); fail(); } catch (IOException expected) { }
        assertTrue(log.delete()); assertTrue(directory.delete()); Files.createSymbolicLink(directory.toPath(), outside.getParentFile().toPath());
        try { export.create(jobs, task); fail(); } catch (IOException expected) { }
        finally { assertTrue(directory.delete()); }
    }
    @Test public void activeMissingAndInvalidTasksCannotBeExported() throws Exception {
        for (String state : Arrays.asList("queued", "running", "cancelling")) {
            task.setProperty("state", state);
            try { export.create(jobs, task); fail(); } catch (IdeTaskLogExport.RunningException expected) { }
        }
        task.setProperty("state", "idle");
        try { export.create(jobs, task); fail(); } catch (IdeTaskLogExport.UnavailableException expected) { }
        task.setProperty("state", "succeeded"); task.setProperty("id", "../bad");
        try { export.create(jobs, task); fail(); } catch (IdeTaskLogExport.UnavailableException expected) { }
    }
    @Test public void cacheIsBoundedAndExpiresOnlyOwnedOldSnapshots() throws Exception {
        File[] snapshots = new File[IdeTaskLogExport.MAX_SNAPSHOTS];
        for (int i = 0; i < snapshots.length; i++) snapshots[i] = export.create(jobs, task);
        try { export.create(jobs, task); fail(); } catch (IdeTaskLogExport.CapacityException expected) { }
        assertTrue(snapshots[0].setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000L));
        File foreign = new File(snapshots[0].getParentFile(), "keep.txt"); Files.write(foreign.toPath(), new byte[]{7});
        assertTrue(foreign.setLastModified(1)); File newest = export.create(jobs, task);
        assertFalse(snapshots[0].exists()); assertTrue(foreign.exists()); assertTrue(newest.exists());
    }
    @Test public void terminalStateWithoutOutputStillExportsTaskFailureMetadata() throws Exception {
        File snapshot = export.create(jobs, task);
        assertTrue(new String(Files.readAllBytes(snapshot.toPath()), StandardCharsets.UTF_8).contains("state: failed\n"));
    }
    @Test public void destructionBeforeOrAfterPreparationCleansUndeliveredSnapshots() throws Exception {
        IdeTaskLogExport.Pending early = new IdeTaskLogExport.Pending(export); early.cancel();
        File first = export.create(jobs, task); early.complete(first); assertFalse(first.exists()); assertNull(early.take());
        IdeTaskLogExport.Pending queued = new IdeTaskLogExport.Pending(export);
        File second = export.create(jobs, task); queued.complete(second); queued.cancel(); assertFalse(second.exists()); assertNull(queued.take());
    }
    @Test public void deliveredSnapshotSurvivesPreparationCleanupUntilPickerCompletes() throws Exception {
        IdeTaskLogExport.Pending pending = new IdeTaskLogExport.Pending(export);
        File snapshot = export.create(jobs, task); pending.complete(snapshot);
        assertEquals(snapshot, pending.take()); pending.cancel(); assertTrue(snapshot.exists());
        export.remove(snapshot.getPath()); assertFalse(snapshot.exists());
    }
}
