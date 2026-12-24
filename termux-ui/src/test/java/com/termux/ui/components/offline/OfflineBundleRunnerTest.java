package com.termux.ui.components.offline;

import android.content.Context;
import android.net.Uri;
import com.termux.ui.components.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.*;
import com.termux.ui.domain.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class OfflineBundleRunnerTest {
    private Context app;
    private ComponentIndex index;
    private OfflineBundleStore store;
    private byte[] zip;
    private final byte[] original = "opaque original component archive\n".getBytes(StandardCharsets.UTF_8);
    @Before public void prepare() throws Exception {
        app = RuntimeEnvironment.getApplication(); store = new OfflineBundleStore(app.getFilesDir());
        JSONArray rows = new JSONArray(); JSONArray entries = new JSONArray();
        for (String id : Arrays.asList("test-a", "test-b")) {
            String sha = OfflineBundleArchive.hex(OfflineBundleArchive.sha256().digest(original));
            rows.put(new JSONObject().put("id", id).put("category", "runtime").put("version", 1).put("url", "https://example.invalid/"+id+".deb")
                .put("size", original.length).put("sha256", sha).put("type", "runtime_support").put("displayName", id).put("versionName", "1")
                .put("summary", id).put("framework", "test").put("base", false).put("recommended", false).put("hidden", false).put("profileValue", "")
                .put("runtimeBackends", new JSONArray().put("rootfs_proot")));
            entries.put(new JSONObject().put("id", id).put("version", 1).put("size", original.length).put("sha256", sha).put("path", "artifacts/"+id+"-1.archive"));
        }
        index = new ComponentIndexParser().parse(new ByteArrayInputStream(new JSONObject().put("schemaVersion", 2)
            .put("generatedAt", "2026-01-01T00:00:00Z").put("packages", rows).toString().getBytes(StandardCharsets.UTF_8)));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream archive = new ZipOutputStream(bytes)) {
            entry(archive, "bundle.json", new JSONObject().put("schemaVersion", 1).put("components", entries).toString().getBytes(StandardCharsets.UTF_8));
            entry(archive, "artifacts/test-a-1.archive", original); entry(archive, "artifacts/test-b-1.archive", original);
        }
        zip = bytes.toByteArray();
    }
    private static void entry(ZipOutputStream output, String path, byte[] bytes) throws IOException {
        ZipEntry entry=new ZipEntry(path); entry.setMethod(ZipEntry.STORED); entry.setSize(bytes.length); CRC32 crc=new CRC32();crc.update(bytes);entry.setCrc(crc.getValue());
        output.putNextEntry(entry);output.write(bytes);output.closeEntry();
    }
    private OfflineBundleRunner runner(OfflineBundleRunner.Observer observer) { return new OfflineBundleRunner(app, observer, index, OfflineBundleTest.operations()); }
    private void run(String id, Uri source, boolean install, boolean clear, OfflineBundleRunner.Observer observer) {
        assertTrue(OfflineBundleRunner.reserve(id)); runner(observer).execute(id, source, install, clear);
    }
    private OfflineBundleStore.Job ready() throws Exception {
        OfflineBundleStore.Job job=store.create(); Uri uri=Uri.parse("content://offline-test/bundle?token=must-not-persist");
        Shadows.shadowOf(app.getContentResolver()).registerInputStream(uri, new ByteArrayInputStream(zip)); run(job.id, uri, false, false, state->{});
        assertEquals(store.load(job.id).error, OfflineBundleStore.Phase.READY, store.load(job.id).phase); return store.load(job.id);
    }
    private InstalledComponent installed(String id) throws Exception {
        return new ComponentInstallationReader(new ComponentStoragePaths(app.getFilesDir()).getInstallDirectory()).read(id).getActive().orElse(null);
    }
    @Test public void prepareThenInstallCommitsActualReceiptsAndDeletesPrivateSnapshot() throws Exception {
        OfflineBundleStore.Job job=ready(); assertNull(installed("test-a"));
        run(job.id,null,true,false,state->{}); job=store.load(job.id);
        assertEquals(job.error, OfflineBundleStore.Phase.COMPLETE,job.phase); assertEquals(2,job.completed); assertFalse(store.work(job.id).exists());
        for(String id:Arrays.asList("test-a","test-b"))assertArrayEquals(original,Files.readAllBytes(new File(installed(id).getDirectory(),id+".deb").toPath()));
        File task=new File(store.root(),"tasks/"+job.id+".properties"); assertFalse(new String(Files.readAllBytes(task.toPath()),StandardCharsets.UTF_8).contains("token"));
    }
    @Test public void partialFailureRetriesFromSnapshotAndRepairsDamagedCommittedContent() throws Exception {
        OfflineBundleStore.Job job=ready();
        Files.write(new File(store.payloads(job.id),"test-b.archive").toPath(),new byte[original.length]);
        run(job.id,null,true,false,state->{});job=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.FAILED,job.phase);assertEquals(1,job.completed); assertEquals("test-b",job.component);
        File first=installed("test-a").getDirectory(); Files.write(new File(first,"test-a.deb").toPath(),new byte[original.length]);
        run(job.id,null,false,false,state->{}); assertEquals(OfflineBundleStore.Phase.READY,store.load(job.id).phase);
        run(job.id,null,true,false,state->{});assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);
        assertNotEquals(first,installed("test-a").getDirectory());assertNotNull(installed("test-b"));
    }
    @Test public void unchangedCompletedContentIsVerifiedAndSkippedOnRetry() throws Exception {
        OfflineBundleStore.Job job=ready(); Files.write(new File(store.payloads(job.id),"test-b.archive").toPath(),new byte[original.length]);
        run(job.id,null,true,false,state->{});File first=installed("test-a").getDirectory();
        run(job.id,null,false,false,state->{});run(job.id,null,true,false,state->{});
        assertEquals(OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertEquals(first,installed("test-a").getDirectory());
    }
    @Test public void cancelDuringPreparationCleansSnapshotAndDoesNotInstall() throws Exception {
        OfflineBundleStore.Job job=store.create(); Uri uri=Uri.parse("content://offline-test/cancel"); Shadows.shadowOf(app.getContentResolver()).registerInputStream(uri,new ByteArrayInputStream(zip));
        run(job.id,uri,false,false,state->{if(state.phase==OfflineBundleStore.Phase.VERIFYING)OfflineBundleRunner.cancel(state.id);});
        assertEquals(OfflineBundleStore.Phase.CANCELLED,store.load(job.id).phase);assertFalse(store.work(job.id).exists());assertNull(installed("test-a"));
    }
    @Test public void interruptedBatchRestagesAndCleansOwnedAbandonedChildWithoutNetworkRecovery() throws Exception {
        OfflineBundleStore.Job job=ready();job.phase=OfflineBundleStore.Phase.INSTALLING;store.save(job);
        String child="offline."+job.id+".interrupted";ComponentStoragePaths paths=new ComponentStoragePaths(app.getFilesDir());
        FileComponentTaskRepository tasks=new FileComponentTaskRepository(paths.getTasksDirectory());
        tasks.save(index.getComponents().get(0).createTask(child).transition(ComponentTaskState.INSTALLING,original.length,"","","",""));
        File abandoned=new File(paths.getInstallDirectory(),".staging/"+child);assertTrue(abandoned.mkdirs());Files.write(new File(abandoned,"partial").toPath(),new byte[]{1});
        run(job.id,null,false,false,state->{}); run(job.id,null,true,false,state->{});
        assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertFalse(abandoned.exists());
        assertEquals(ComponentTaskState.CANCELLED,tasks.find(child).get().getState());
    }
    @Test public void alteredSnapshotFailsAndClearPreservesSuccessfulComponentsAndExternalFile() throws Exception {
        OfflineBundleStore.Job job=ready();Files.write(new File(store.payloads(job.id),"test-b.archive").toPath(),new byte[original.length]);run(job.id,null,true,false,state->{});
        Files.write(store.snapshot(job.id).toPath(),new byte[]{1,2,3}); run(job.id,null,false,false,state->{});
        assertEquals("offline_snapshot_changed_reselect",store.load(job.id).error);
        File unrelated=new File(app.getFilesDir(),"keep.archive");Files.write(unrelated.toPath(),original);
        run(job.id,null,false,true,state->{});assertFalse(store.work(job.id).exists());assertNotNull(installed("test-a"));assertTrue(unrelated.exists());
    }
}
