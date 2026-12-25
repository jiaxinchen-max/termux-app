package com.termux.ui.components.offline;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class OfflineBundleCleanupTest {
    private Context app;
    private OfflineBundleStore store;
    @Before public void setup() { app = RuntimeEnvironment.getApplication(); store = new OfflineBundleStore(app.getFilesDir()); }
    @After public void cleanup() { OfflineBundleRunner.cancelAll(); }
    private File write(File file, String text) throws IOException {
        file.getParentFile().mkdirs(); Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); return file;
    }
    private void reject(Action action, String code) throws Exception {
        try { action.run(); fail(code); } catch (IOException expected) { assertEquals(code, expected.getMessage()); }
    }
    private interface Action { void run() throws Exception; }

    @Test public void corruptCurrentTaskDoesNotBlockImportOrDeleteInstalledFiles() throws Exception {
        OfflineBundleStore.Job old = store.create();
        write(new File(store.work(old.id), "partial.archive"), "orphan payload");
        write(new File(store.root(), "tasks/" + old.id + ".properties"), "schemaVersion=3\ninvalid-record=true\n");
        File installed = write(new File(app.getFilesDir(), "front/components/install/keep/receipt"), "installed");
        File source = write(new File(app.getFilesDir(), "source.7z"), "source");
        assertNull(store.latest());
        OfflineBundleStore.Job next = OfflineBundleRunner.prepare(app);
        try {
            assertNotEquals(old.id, next.id); assertFalse(store.work(old.id).exists());
            assertTrue(installed.isFile()); assertTrue(source.isFile());
            assertTrue(OfflineBundleRunner.active(next.id));
            reject(() -> OfflineBundleRunner.prepare(app), "offline_installation_busy");
            reject(() -> OfflineBundleRunner.clearIdle(app), "offline_installation_busy");
            reject(() -> OfflineBundleLease.acquireWork(app.getFilesDir()), "offline_installation_busy");
            assertTrue(OfflineBundleRunner.accept(app.getFilesDir(), next.id, true));
            assertFalse(OfflineBundleRunner.accept(app.getFilesDir(), next.id, true));
        } finally { OfflineBundleRunner.release(next.id); }
        OfflineBundleRunner.clearIdle(app);
        assertFalse(store.hasTemporaryFiles()); assertTrue(installed.isFile()); assertTrue(source.isFile());
    }
    @Test public void readySelectionSurvivesRecoveryButNewSourceAutomaticallyReplacesIt() throws Exception {
        OfflineBundleStore.Job job = store.create(); job.phase = OfflineBundleStore.Phase.READY;
        job.selected.add("glibc_box64_0.4.4"); store.save(job);
        File old = write(new File(store.work(job.id), "catalog/bundle.json"), "catalog");
        OfflineBundleRunner.recoverIdle(app);
        assertTrue(old.isFile()); assertEquals(job.selected, store.load(job.id).selected);
        OfflineBundleStore.Job next = OfflineBundleRunner.prepare(app);
        assertFalse(old.exists()); assertNotEquals(job.id, next.id);
        OfflineBundleRunner.release(next.id);
    }
    @Test public void interruptedRecoveryRetainsResultAndReclaimsWorkWithoutResuming() throws Exception {
        OfflineBundleStore.Job job=store.create(); job.phase=OfflineBundleStore.Phase.INSTALLING;
        OfflineBundleStore.Item done=new OfflineBundleStore.Item("one","One");done.phase=OfflineBundleStore.ItemPhase.COMPLETE;
        OfflineBundleStore.Item pending=new OfflineBundleStore.Item("two","Two");pending.phase=OfflineBundleStore.ItemPhase.INSTALLING;
        job.items.put(done.id,done);job.items.put(pending.id,pending);job.component=pending.id;job.completed=1;job.total=2;
        store.save(job);write(new File(store.work(job.id),"partial.archive"),"partial");
        OfflineBundleRunner.recoverIdle(app);OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.INTERRUPTED,result.phase);assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);
        assertEquals(OfflineBundleStore.ItemPhase.COMPLETE,result.items.get("one").phase);
        assertEquals(OfflineBundleStore.ItemPhase.CANCELLED,result.items.get("two").phase);
        assertFalse(store.work(job.id).exists());assertFalse(store.hasTemporaryFiles());
        OfflineBundleRunner.recoverIdle(app);assertEquals(job.id,store.latest().id);
    }
    @Test public void cleanupFailureKeepsOriginalErrorAndRetriesWhenLeaseBecomesAvailable() throws Exception {
        OfflineBundleStore.Job job=store.create();job.phase=OfflineBundleStore.Phase.FAILED;job.error="offline_payload_sha256:one";store.save(job);
        File temporary=write(new File(store.work(job.id),"partial.archive"),"partial");
        try(OfflineBundleLease ignored=OfflineBundleLease.acquire(app.getFilesDir())) {
            OfflineBundleRunner.recoverIdle(app);OfflineBundleStore.Job result=store.load(job.id);
            assertEquals(job.error,result.error);assertEquals(OfflineBundleStore.Cleanup.FAILED,result.cleanup);
            assertEquals("offline_cleanup_failed",result.cleanupError);assertTrue(temporary.isFile());
        }
        OfflineBundleRunner.recoverIdle(app);OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(job.error,result.error);assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);assertFalse(temporary.exists());
    }
    @Test public void recoveryDoesNotTouchQueuedBatch() throws Exception {
        OfflineBundleStore.Job job=OfflineBundleRunner.prepare(app);File keep=write(new File(store.work(job.id),"queued"),"keep");
        OfflineBundleRunner.recoverIdle(app);assertTrue(keep.isFile());assertTrue(OfflineBundleRunner.active(job.id));
        OfflineBundleRunner.release(job.id);
    }
    @Test public void interruptedOrFailedCurrentTaskCanBeReplaced() throws Exception {
        for (OfflineBundleStore.Phase phase : new OfflineBundleStore.Phase[]{OfflineBundleStore.Phase.VERIFYING, OfflineBundleStore.Phase.FAILED}) {
            OfflineBundleStore.Job old = store.latest();
            if (old == null) old = store.create();
            old.phase = phase; store.save(old); write(new File(store.work(old.id), "partial.archive"), "partial");
            OfflineBundleStore.Job next = OfflineBundleRunner.prepare(app);
            assertFalse(store.work(old.id).exists()); assertTrue(store.work(next.id).isDirectory());
            OfflineBundleRunner.release(next.id);
        }
    }
    @Test public void workWithoutAnyRecordIsClearableAndSymlinksDoNotEscape() throws Exception {
        File outside = write(new File(app.getFilesDir(), "outside/keep"), "keep");
        File orphan = store.work(UUID.randomUUID().toString()); orphan.mkdirs();
        Files.createSymbolicLink(new File(orphan, "external").toPath(), outside.getParentFile().toPath());
        Files.createSymbolicLink(new File(store.root(), "tasks").toPath(), outside.getParentFile().toPath());
        assertTrue(store.hasTemporaryFiles()); assertNull(store.latest());
        OfflineBundleRunner.clearIdle(app);
        assertTrue(outside.isFile()); assertFalse(store.hasTemporaryFiles());
        assertTrue(new File(store.root(), "work.lock").isFile());
        assertTrue(new File(store.root(), "installation.lock").isFile());
    }
    @Test public void failedCleanupKeepsPrivateWorkAndCanBeRetried() throws Exception {
        OfflineBundleStore.Job job = store.create(); write(new File(store.work(job.id), "partial.archive"), "keep until safe");
        try (OfflineBundleLease ignored = OfflineBundleLease.acquire(app.getFilesDir())) {
            reject(() -> OfflineBundleRunner.clearIdle(app), "offline_installation_busy");
            assertTrue(new File(store.work(job.id), "partial.archive").isFile());
        }
        OfflineBundleRunner.clearIdle(app); assertFalse(store.hasTemporaryFiles());
    }
    @Test public void crossProcessWorkLeaseRejectsImportBeforeDeletingAnything() throws Exception {
        OfflineBundleStore.Job job = store.create(); write(new File(store.work(job.id), "partial.archive"), "keep");
        Process process = new ProcessBuilder("python3", "-u", "-c",
            "import fcntl,sys\nf=open(sys.argv[1],'a+')\nfcntl.lockf(f,fcntl.LOCK_EX)\nprint('ready',flush=True)\nsys.stdin.read()",
            new File(store.root(), "work.lock").getPath()).start();
        try {
            assertEquals("ready", new BufferedReader(new InputStreamReader(process.getInputStream())).readLine());
            reject(() -> OfflineBundleRunner.prepare(app), "offline_installation_busy");
            reject(() -> OfflineBundleRunner.clearIdle(app), "offline_installation_busy");
            assertTrue(new File(store.work(job.id), "partial.archive").isFile());
        } finally { process.getOutputStream().close(); assertEquals(0, process.waitFor()); }
        OfflineBundleRunner.clearIdle(app); assertFalse(store.hasTemporaryFiles());
    }
    @Test public void cancelledQueuedAdmissionReleasesLeaseWithoutStartingWork() throws Exception {
        OfflineBundleStore.Job job = OfflineBundleRunner.prepare(app);
        OfflineBundleRunner.cancelAll(); assertFalse(OfflineBundleRunner.active(job.id));
        assertFalse("A late service intent must not revive cancelled admission",
            OfflineBundleRunner.accept(app.getFilesDir(), job.id, true));
        try (OfflineBundleLease ignored = OfflineBundleLease.acquireWork(app.getFilesDir())) { }
        OfflineBundleRunner.clearIdle(app); assertFalse(store.hasTemporaryFiles());
    }
    @Test public void foregroundStartupFailureReleasesAdmissionAndAllowsNewImport() throws Exception {
        Context failing = new android.content.ContextWrapper(app) {
            @Override public android.content.ComponentName startForegroundService(android.content.Intent intent) {
                throw new IllegalStateException("service startup rejected");
            }
        };
        try {
            Shadows.shadowOf((android.app.Application)app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE,android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            File shared=android.os.Environment.getExternalStorageDirectory();shared.mkdirs();
            com.termux.ui.api.OfflineComponentBundles.prepare(failing, write(new File(shared,"source.7z"),"source archive"));
            fail("Service rejection should reach caller");
        } catch (IllegalStateException expected) { assertEquals("service startup rejected", expected.getMessage()); }
        OfflineBundleStore.Job failed = store.latest();
        assertEquals(OfflineBundleStore.Phase.FAILED, failed.phase);
        assertFalse(OfflineBundleRunner.active(failed.id));
        assertEquals(OfflineBundleStore.Cleanup.COMPLETE, failed.cleanup);assertFalse(store.work(failed.id).exists());
        OfflineBundleStore.Job next = OfflineBundleRunner.prepare(app);
        assertFalse(store.work(failed.id).exists()); OfflineBundleRunner.release(next.id);
    }
    @Test public void deniedAccessDoesNotDeleteRetainedWorkOrQueueAnImport() throws Exception {
        OfflineBundleStore.Job old = store.create(); File keep = write(new File(store.work(old.id), "partial.archive"), "keep");
        Shadows.shadowOf((android.app.Application)app).denyPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE,android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        reject(() -> com.termux.ui.api.OfflineComponentBundles.prepare(app,new File(android.os.Environment.getExternalStorageDirectory(),"source.7z")),
            "offline_source_unreadable_reselect");
        assertEquals(old.id,store.latest().id);assertTrue(keep.isFile());assertFalse(OfflineBundleRunner.active(old.id));
    }
}
