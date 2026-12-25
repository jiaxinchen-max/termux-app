package com.termux.ui.components.offline;

import android.content.Context;
import android.os.Environment;
import com.termux.ui.components.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class OfflineBundleRunnerTest {
    private static final String A="glibc_scripts_29", B="glibc_fonts_1";
    private Context app; private ComponentIndex index; private OfflineBundleStore store;
    private byte[] zip; private boolean failNext; private boolean corruptB;
    private int runtimeStarts, runtimeCancels;
    private boolean runtimeFail, runtimeCancel;
    private final OfflineBundleRunner.RuntimePreparation runtime = new OfflineBundleRunner.RuntimePreparation() {
        public void start(String id) throws IOException {
            runtimeStarts++;
            // Deployment is handed to the normal setup slot, not nested under the offline lease.
            try (OfflineBundleLease lease = OfflineBundleLease.acquire(app.getFilesDir())) { }
            OfflineBundleStore.Job j = store.latest();
            assertEquals(id, j.runtimeSetupId);
            assertEquals(OfflineBundleStore.ItemPhase.DEPLOYING, j.items.get(com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT).phase);
            assertEquals(j.total - 1, j.completed);
        }
        public void await(String id, OfflineBundleRunner.Check control) throws IOException {
            assertEquals(OfflineBundleStore.Phase.INSTALLING, store.latest().phase);
            if (runtimeCancel) OfflineBundleRunner.cancel(store.latest().id);
            control.check();
            if (runtimeFail) throw new IOException("offline_rootfs_image_restore_failed");
        }
        public void cancel(String id) { runtimeCancels++; }
    };
    private final byte[] original="opaque original component archive\n".getBytes(StandardCharsets.UTF_8);
    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        Shadows.shadowOf((android.app.Application)app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        Environment.getExternalStorageDirectory().mkdirs(); store=new OfflineBundleStore(app.getFilesDir()); bundle(A,B);
    }
    private void bundle(String... ids) throws Exception {
        JSONArray rows=new JSONArray(), entries=new JSONArray();
        for(String id:ids) {
            String sha=OfflineBundleArchive.hex(OfflineBundleArchive.sha256().digest(original));
            rows.put(new JSONObject().put("id",id).put("category","runtime").put("version",1).put("url","https://example.invalid/"+id+".deb")
                .put("size",original.length).put("sha256",sha).put("type","runtime_support").put("displayName",id).put("versionName","1")
                .put("summary",id).put("framework","test").put("base",false).put("recommended",false).put("hidden",false).put("profileValue","")
                .put("runtimeBackends",new JSONArray().put("rootfs_proot")));
        }
        index=new ComponentIndexParser().parse(new ByteArrayInputStream(new JSONObject().put("schemaVersion",2).put("generatedAt","2026-01-01")
            .put("packages",rows).toString().getBytes(StandardCharsets.UTF_8)));
        for(ComponentDescriptor d:index.getComponents()) entries.put(new JSONObject().put("id",d.getId()).put("version",1).put("size",d.getSize())
            .put("sha256",d.getSha256()).put("path",OfflineBundleManifest.path(d)));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream output=new ZipOutputStream(bytes)) {
            entry(output,"bundle.json",new JSONObject().put("schemaVersion",2).put("components",entries).toString().getBytes(StandardCharsets.UTF_8));
            for(ComponentDescriptor d:index.getComponents()) entry(output,OfflineBundleManifest.path(d),corruptB&&d.getId().equals(B)?new byte[original.length]:original);
        }
        zip=bytes.toByteArray();
    }
    private static void entry(ZipOutputStream output,String path,byte[] bytes)throws Exception {
        ZipEntry e=new ZipEntry(path);e.setMethod(ZipEntry.STORED);e.setSize(bytes.length);CRC32 crc=new CRC32();crc.update(bytes);e.setCrc(crc.getValue());
        output.putNextEntry(e);output.write(bytes);output.closeEntry();
    }
    private void run(String id,File source,boolean install,boolean clear,OfflineBundleRunner.Observer observer)throws Exception {
        assertTrue(OfflineBundleRunner.reserve(id));
        new OfflineBundleRunner(app,state->{
            if(failNext&&state.phase==OfflineBundleStore.Phase.INSTALLING&&B.equals(state.component)) {
                failNext=false;
                try { Files.write(new File(store.payloads(id),B+".archive").toPath(),new byte[original.length]); }
                catch(IOException e) { throw new AssertionError(e); }
            }
            observer.update(state);
        },index,OfflineBundleTest.operations(),runtime).execute(id,source,install,clear);
    }
    private File source() throws Exception {
        File file=new File(Environment.getExternalStorageDirectory(),UUID.randomUUID()+".zip");Files.write(file.toPath(),zip);return file;
    }
    @After public void releaseWork() { OfflineBundleRunner.cancelAll(); }
    private OfflineBundleStore.Job prepare()throws Exception {
        OfflineBundleStore.Job job=store.create();File source=source();run(job.id,source,false,false,s->{});
        assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.READY,store.load(job.id).phase);return store.load(job.id);
    }
    private OfflineBundleStore.Job ready()throws Exception {
        OfflineBundleStore.Job job=prepare();List<String> ids=new ArrayList<>();for(ComponentDescriptor d:index.getComponents())ids.add(d.getId());
        store.updateSelection(job.id,ids,"");return store.load(job.id);
    }
    private InstalledComponent installed(String id)throws Exception {
        return new ComponentInstallationReader(new ComponentStoragePaths(app.getFilesDir()).getInstallDirectory()).read(id).getActive().orElse(null);
    }
    @Test public void selectedImageMustFinishBaseDeploymentBeforeBatchSucceeds() throws Exception {
        String image = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT;
        bundle(image,B); OfflineBundleStore.Job job=ready(); run(job.id,null,true,false,s->{});
        OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(result.error,OfflineBundleStore.Phase.COMPLETE,result.phase);
        assertEquals(2,result.completed);assertEquals(1,runtimeStarts);
        assertEquals(OfflineBundleStore.ItemPhase.COMPLETE,result.items.get(image).phase);
        assertFalse(result.runtimeSetupId.isEmpty());assertFalse(store.hasTemporaryFiles());
    }
    @Test public void deploymentFailureCannotReportAllComponentsInstalled() throws Exception {
        String image = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT;
        bundle(image,B); OfflineBundleStore.Job job=ready();runtimeFail=true;run(job.id,null,true,false,s->{});
        OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.FAILED,result.phase);assertEquals(1,result.completed);
        assertEquals("offline_rootfs_image_restore_failed",result.error);
        assertEquals(OfflineBundleStore.ItemPhase.FAILED,result.items.get(image).phase);
        assertTrue(runtimeCancels>0);assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);
        runtimeFail=false;run(job.id,null,true,false,s->{});
        assertEquals(OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertEquals(2,runtimeStarts);
    }
    @Test public void cancellationStopsBaseDeploymentAndKeepsBatchUnsuccessful() throws Exception {
        String image = com.termux.ui.wine.runtime.RootfsSetupRecipe.IMAGE_COMPONENT;
        bundle(image,B);OfflineBundleStore.Job job=ready();runtimeCancel=true;run(job.id,null,true,false,s->{});
        OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.CANCELLED,result.phase);assertEquals(1,result.completed);
        assertEquals(OfflineBundleStore.ItemPhase.CANCELLED,result.items.get(image).phase);
        assertTrue(runtimeCancels>0);assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);
    }
    @Test public void selectionWithoutImageDoesNotTouchSharedEnvironment() throws Exception {
        OfflineBundleStore.Job job=ready();run(job.id,null,true,false,s->{});
        assertEquals(OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertEquals(0,runtimeStarts);
    }
    @Test public void preparationOnlyInspectsCatalogAndDefaultsToEmptySelection()throws Exception {
        OfflineBundleStore.Job job=prepare();assertTrue(job.selected.isEmpty());assertFalse(store.payloads(job.id).exists());
        assertEquals(1,store.catalog(job.id).listFiles().length);assertNull(installed(A));
        assertFalse(new File(store.work(job.id),"snapshot").exists());assertEquals(1,store.work(job.id).listFiles().length);
        assertArrayEquals(zip,Files.readAllBytes(new File(job.sourcePath).toPath()));
        run(job.id,null,true,false,s->{});assertEquals("offline_selection_empty",store.load(job.id).error);assertNull(installed(A));
    }
    @Test public void installsActualReceiptsDirectlyAndPreservesSharedSource()throws Exception {
        OfflineBundleStore.Job job=ready();run(job.id,null,true,false,s->{});job=store.load(job.id);
        assertEquals(job.error,OfflineBundleStore.Phase.COMPLETE,job.phase);assertEquals(2,job.completed);assertFalse(store.work(job.id).exists());
        for(String id:Arrays.asList(A,B))assertArrayEquals(original,Files.readAllBytes(new File(installed(id).getDirectory(),id+".deb").toPath()));
        assertArrayEquals(zip,Files.readAllBytes(new File(job.sourcePath).toPath()));
        String saved=new String(Files.readAllBytes(new File(store.root(),"tasks/"+job.id+".properties").toPath()),StandardCharsets.UTF_8);
        assertTrue(saved.contains("sourcePath="));assertFalse(saved.contains("sha256="));
    }
    @Test public void progressShowsVerificationRemovalAndInstallationAndSurvivesCleanup() throws Exception {
        OfflineBundleStore.Job job=ready();Set<OfflineBundleStore.ItemPhase> seen=EnumSet.noneOf(OfflineBundleStore.ItemPhase.class);
        run(job.id,null,true,false,state->{for(OfflineBundleStore.Item item:state.items.values()) {
            seen.add(item.phase);
            if(item.phase==OfflineBundleStore.ItemPhase.VERIFYING) { assertTrue(item.bytes<=item.totalBytes);assertEquals(original.length,item.totalBytes); }
            if(item.phase==OfflineBundleStore.ItemPhase.INSTALLING || item.phase==OfflineBundleStore.ItemPhase.REMOVING) {
                assertTrue(item.indeterminate());assertEquals(0,item.percent());
            }
        }});
        assertTrue(seen.containsAll(Arrays.asList(OfflineBundleStore.ItemPhase.VERIFYING,OfflineBundleStore.ItemPhase.VERIFIED,
            OfflineBundleStore.ItemPhase.REMOVING,OfflineBundleStore.ItemPhase.INSTALLING,OfflineBundleStore.ItemPhase.COMPLETE)));
        OfflineBundleStore.Job result=store.load(job.id);assertEquals(2,result.items.size());
        assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);assertFalse(store.hasTemporaryFiles());
        assertFalse(store.catalog(job.id).exists());assertEquals(100,result.items.get(A).percent());
        assertEquals(OfflineBundleStore.ItemPhase.COMPLETE,result.items.get(B).phase);
    }
    @Test public void finalIntegrityFailureDoesNotLeaveComponentMarkedSuccessful() throws Exception {
        OfflineBundleStore.Job job=ready();java.util.concurrent.atomic.AtomicBoolean changed=new java.util.concurrent.atomic.AtomicBoolean();
        run(job.id,null,true,false,state->{if(state.completed==2 && state.phase==OfflineBundleStore.Phase.INSTALLING && changed.compareAndSet(false,true)) {
            try {Files.write(new File(installed(A).getDirectory(),"corrupted-after-install").toPath(),original);}
            catch(Exception e) {throw new AssertionError(e);}
        }});
        OfflineBundleStore.Job result=store.load(job.id);assertTrue(changed.get());
        assertEquals(OfflineBundleStore.Phase.FAILED,result.phase);assertEquals("offline_completed_component_changed",result.error);
        assertEquals(OfflineBundleStore.ItemPhase.FAILED,result.items.get(A).phase);assertEquals(1,result.completed);
        assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);
    }
    @Test public void firstFailureCleansAllInputsAndMarksFollowingItemsNotRun() throws Exception {
        String c="glibc_box64_0.4.4";bundle(A,B,c);OfflineBundleStore.Job job=ready();failNext=true;
        run(job.id,null,true,false,state->{});OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.FAILED,result.phase);assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);
        assertFalse(store.work(job.id).exists());assertFalse(store.hasTemporaryFiles());
        assertEquals(OfflineBundleStore.ItemPhase.COMPLETE,result.items.get(A).phase);
        assertEquals(OfflineBundleStore.ItemPhase.FAILED,result.items.get(B).phase);
        assertEquals(OfflineBundleStore.ItemPhase.NOT_RUN,result.items.get(c).phase);
        assertTrue(new File(result.sourcePath).isFile());assertNotNull(installed(A));assertNull(installed(c));
        File reinstall=new File(new ComponentStoragePaths(app.getFilesDir()).getRoot(),"reinstall");
        if(reinstall.isDirectory())for(File operation:reinstall.listFiles())assertFalse(new File(operation,"payload.archive").exists());
    }
    @Test public void explicitSubsetReinstallsOnlyChosenVersion()throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=new File(installed(A).getDirectory(),"keep");Files.write(keep.toPath(),original);
        File oldB=installed(B).getDirectory();Files.write(new File(oldB,"old-only").toPath(),original);OfflineBundleStore.Job second=prepare();store.updateSelection(second.id,Collections.singleton(B),"environment/glibc/fonts");
        run(second.id,null,true,false,s->{});assertEquals(OfflineBundleStore.Phase.COMPLETE,store.load(second.id).phase);
        assertEquals(Collections.singleton(B),store.load(second.id).effective);assertTrue(keep.exists());assertEquals(oldB,installed(B).getDirectory());assertFalse(new File(oldB,"old-only").exists());assertEquals(1,store.load(second.id).completed);
    }
    @Test public void sameVersionReallyRemovesOldFilesBeforeInstalling()throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File old=installed(A).getDirectory();Files.write(new File(old,"old-only").toPath(),original);
        OfflineBundleStore.Job second=ready();java.util.concurrent.atomic.AtomicBoolean observed=new java.util.concurrent.atomic.AtomicBoolean();
        run(second.id,null,true,false,s->{if(A.equals(s.component)&&s.items.get(A).phase==OfflineBundleStore.ItemPhase.INSTALLING){
            observed.set(true);assertFalse("old version must be removed before extraction",old.exists());
        }});assertTrue(observed.get());assertEquals(old,installed(A).getDirectory());assertFalse(new File(old,"old-only").exists());
    }
    @Test public void corruptSelectedPayloadFailsBeforeAnyUninstall()throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=new File(installed(A).getDirectory(),"keep");Files.write(keep.toPath(),original);
        corruptB=true;bundle(A,B);OfflineBundleStore.Job job=ready();run(job.id,null,true,false,s->{});
        assertEquals("offline_payload_sha256:"+B,store.load(job.id).error);assertEquals(0,store.load(job.id).completed);assertTrue(keep.exists());
    }
    @Test public void corruptUnselectedZipPayloadIsNeverStagedOrInstalled()throws Exception {
        corruptB=true;bundle(A,B);OfflineBundleStore.Job job=prepare();store.updateSelection(job.id,Collections.singleton(A),"");run(job.id,null,true,false,s->{});
        assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertNotNull(installed(A));assertNull(installed(B));
    }
    @Test public void failuresAndInterruptionAlwaysRestartFrozenSelectionFromBeginning()throws Exception {
        OfflineBundleStore.Job job=ready();File old=null;
        for(int i=0;i<3;i++) {
            failNext=true;run(job.id,null,true,false,s->{});assertEquals(OfflineBundleStore.Phase.FAILED,store.load(job.id).phase);assertEquals(1,store.load(job.id).completed);
            File current=installed(A).getDirectory();if(old!=null){assertEquals(old,current);assertFalse(new File(current,"old-only").exists());}old=current;Files.write(new File(current,"old-only").toPath(),original);
            OfflineBundleStore.Job interrupted=store.load(job.id);interrupted.phase=OfflineBundleStore.Phase.INSTALLING;store.save(interrupted);
        }
        run(job.id,null,false,false,s->{});assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertEquals(old,installed(A).getDirectory());assertFalse(new File(old,"old-only").exists());assertNotNull(installed(B));
    }
    @Test public void frozenSelectionCannotBeChangedByServiceRequest()throws Exception {
        OfflineBundleStore.Job job=ready();failNext=true;run(job.id,null,true,false,s->{});File keep=installed(A).getDirectory();
        assertTrue(OfflineBundleRunner.reserve(job.id));new OfflineBundleRunner(app,s->{},index,OfflineBundleTest.operations()).execute(job.id,null,true,false,Collections.singleton(B));
        assertEquals("offline_selection_frozen",store.load(job.id).error);assertTrue(keep.exists());
        try { store.updateSelection(job.id,Collections.singleton(B),"");fail(); }catch(IOException expected) { assertEquals("offline_selection_frozen",expected.getMessage()); }
    }
    @Test public void unknownSelectionCannotReachInstaller()throws Exception {
        OfflineBundleStore.Job job=prepare();assertTrue(OfflineBundleRunner.reserve(job.id));
        new OfflineBundleRunner(app,s->{},index,OfflineBundleTest.operations()).execute(job.id,null,true,false,Collections.singleton("unknown"));
        assertEquals("offline_selection_unknown:unknown",store.load(job.id).error);assertNull(installed(A));
    }
    @Test public void cancelDuringPreparationCleansPrivateWorkAndKeepsSource()throws Exception {
        OfflineBundleStore.Job job=store.create();File source=source();
        run(job.id,source,false,false,s->{if(s.phase==OfflineBundleStore.Phase.VERIFYING)OfflineBundleRunner.cancel(s.id);});
        assertArrayEquals(zip,Files.readAllBytes(source.toPath()));
        assertEquals(OfflineBundleStore.Phase.CANCELLED,store.load(job.id).phase);assertFalse(store.work(job.id).exists());assertNull(installed(A));
    }
    @Test public void cancelDuringInstallPreservesOnlyCommittedItem()throws Exception {
        OfflineBundleStore.Job job=ready();run(job.id,null,true,false,s->{if(s.phase==OfflineBundleStore.Phase.INSTALLING&&s.completed==1)OfflineBundleRunner.cancel(s.id);});
        assertEquals(OfflineBundleStore.Phase.CANCELLED,store.load(job.id).phase);assertNotNull(installed(A));assertNull(installed(B));assertFalse(store.work(job.id).exists());
    }
    @Test public void sourceChangeStopsRetryAndClearPreservesCommittedAndExternalFiles()throws Exception {
        OfflineBundleStore.Job job=ready();failNext=true;run(job.id,null,true,false,s->{});Files.write(new File(job.sourcePath).toPath(),new byte[]{1,2,3});run(job.id,null,false,false,s->{});
        assertEquals("offline_source_changed_reselect",store.load(job.id).error);File keep=new File(app.getFilesDir(),"keep.archive");Files.write(keep.toPath(),original);
        run(job.id,null,false,true,s->{});assertTrue(keep.exists());assertNotNull(installed(A));assertFalse(store.work(job.id).exists());
        assertTrue(new File(job.sourcePath).isFile());
    }
    @Test public void missingSourceStopsBeforeReplacingInstalledComponents() throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=installed(A).getDirectory();
        OfflineBundleStore.Job next=ready();assertTrue(new File(next.sourcePath).delete());run(next.id,null,true,false,s->{});
        assertEquals("offline_source_unreadable_reselect",store.load(next.id).error);assertTrue(keep.exists());
    }
    @Test public void sourceChangesDuringStagingCannotReachUninstall() throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=installed(A).getDirectory();
        OfflineBundleStore.Job next=ready();java.util.concurrent.atomic.AtomicBoolean changed=new java.util.concurrent.atomic.AtomicBoolean();
        run(next.id,null,true,false,s->{if(s.frozen&&s.phase==OfflineBundleStore.Phase.VERIFYING&&changed.compareAndSet(false,true))
            assertTrue(new File(s.sourcePath).setLastModified(s.sourceModified+10000));});
        assertTrue(changed.get());assertEquals("offline_source_changed_reselect",store.load(next.id).error);assertTrue(keep.exists());
    }
    @Test public void sourceRemovedDuringCatalogReadReportsReselectAndPreservesInstallation() throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=installed(A).getDirectory();
        OfflineBundleStore.Job next=ready();java.util.concurrent.atomic.AtomicBoolean removed=new java.util.concurrent.atomic.AtomicBoolean();
        run(next.id,null,true,false,s->{if(s.phase==OfflineBundleStore.Phase.VERIFYING&&removed.compareAndSet(false,true))
            assertTrue(new File(s.sourcePath).delete());});
        assertTrue(removed.get());assertEquals("offline_source_unreadable_reselect",store.load(next.id).error);assertTrue(keep.exists());
    }
    @Test public void payloadHashStillProtectsInstallWhenSourceMetadataIsUnchanged() throws Exception {
        OfflineBundleStore.Job first=ready();run(first.id,null,true,false,s->{});File keep=installed(A).getDirectory();
        OfflineBundleStore.Job next=ready();corruptB=true;bundle(A,B);File file=new File(next.sourcePath);
        assertEquals(next.sourceBytes,zip.length);Files.write(file.toPath(),zip);assertTrue(file.setLastModified(next.sourceModified));
        run(next.id,null,true,false,s->{});assertEquals("offline_payload_sha256:"+B,store.load(next.id).error);assertTrue(keep.exists());
    }
    @Test public void revokedStoragePermissionStopsBeforeAnyUninstall() throws Exception {
        OfflineBundleStore.Job next=ready();
        Shadows.shadowOf((android.app.Application)app).denyPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE,android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        run(next.id,null,true,false,s->{});assertEquals("offline_source_unreadable_reselect",store.load(next.id).error);
        assertNull(installed(A));assertTrue(new File(next.sourcePath).isFile());
    }
    @Test public void wineSelectionAutomaticallyRestoresOwnedTemplateInCorrectOrder()throws Exception {
        String wine="rootfs_wine_10.0",prefix="rootfs_prefix_wine10_wow64_ubuntu2604";bundle(prefix,wine);
        com.termux.ui.api.LocalGames.install(context->(com.termux.ui.api.LocalGamesHost)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{com.termux.ui.api.LocalGamesHost.class},(p,m,a)->{
            if(m.getReturnType()==boolean.class)return false;if(m.getReturnType()==int.class)return 0;if(m.getReturnType()==long.class)return 0L;return null;}));
        try {
            OfflineBundleStore.Job job=prepare();store.updateSelection(job.id,Collections.singleton(wine),"");run(job.id,null,true,false,s->{});
            assertEquals(store.load(job.id).error,OfflineBundleStore.Phase.COMPLETE,store.load(job.id).phase);assertNotNull(installed(wine));assertNotNull(installed(prefix));
            bundle(wine);OfflineBundleStore.Job missing=ready();File keep=installed(wine).getDirectory();run(missing.id,null,true,false,s->{});
            assertEquals("offline_selection_requires:"+prefix,store.load(missing.id).error);assertTrue(keep.exists());
        } finally { org.robolectric.util.ReflectionHelpers.setStaticField(com.termux.ui.api.LocalGames.class,"hostFactory",null); }
    }
}
