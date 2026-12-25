package com.termux.ui.components.offline;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.service.RuntimeInstallationGate;
import com.termux.ui.wine.api.RuntimeSetupTasks;
import com.termux.ui.wine.data.FileRuntimeSetupTaskRepository;
import com.termux.ui.wine.domain.RuntimeSetupTask;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.runtime.RootfsSetupRecipe;
import com.termux.ui.wine.runtime.RuntimeEditingStop;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class OfflineRootfsSetupTest {
    private Context app;
    private FileRuntimeSetupTaskRepository tasks;
    private int stops;
    @Before public void setup() {
        app=RuntimeEnvironment.getApplication();
        Shadows.shadowOf((Application)app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        tasks=new FileRuntimeSetupTaskRepository(new GameStoragePaths(app.getFilesDir()).getRuntimeSetupTasksDirectory());
        LocalGames.install(context -> new LocalGamesHost() {
            public boolean isRuntimeAvailable() {return true;}
            public void forceStopRuntimeProcesses(List<String> scopes) {
                assertEquals(1,scopes.size());String path=scopes.get(0);
                String id=new java.io.File(path).getName().replace(".setupspec","");
                assertTrue(RuntimeEditingStop.shellCancelled(app.getFilesDir(),"games-runtime-setup-"+id));
                stops++;
            }
        });
    }
    private String id() {return "setup-"+UUID.randomUUID();}
    @Test public void submissionPersistsOfflinePolicyBeforeServiceDispatchAndOwnsMutationSlot() throws Exception {
        String id=id();new OfflineRootfsSetup(app).start(id);
        RuntimeSetupTask task=tasks.find(id).get();
        assertTrue(task.isOfflineOnly());assertTrue(task.isBaseOnly());
        Intent request=Shadows.shadowOf((Application)app).getNextStartedService();
        assertEquals(RuntimeSetupTasks.ACTION_ENQUEUE,request.getAction());
        assertEquals(id,request.getStringExtra(RuntimeSetupTasks.EXTRA_TASK_ID));
        assertThrows(Exception.class,()->RuntimeInstallationGate.requireComponentSlot(app.getFilesDir(),"unrelated"));
    }
    @Test public void liveOfflineLeasePreventsServiceSubmission() throws Exception {
        String id=id();
        try(OfflineBundleLease lease=OfflineBundleLease.acquire(app.getFilesDir())) {
            assertEquals("offline_rootfs_dispatch_failed",assertThrows(IOException.class,
                ()->new OfflineRootfsSetup(app).start(id)).getMessage());
            assertFalse(tasks.find(id).isPresent());
        }
    }
    @Test public void interruptedParentStopsPersistedChildBeforeCleaningWork() throws Exception {
        OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());OfflineBundleStore.Job job=store.create();
        job.runtimeSetupId=id();job.phase=OfflineBundleStore.Phase.INSTALLING;job.component=RootfsSetupRecipe.IMAGE_COMPONENT;
        OfflineBundleStore.Item item=new OfflineBundleStore.Item(job.component,"Ubuntu");
        item.phase=OfflineBundleStore.ItemPhase.DEPLOYING;job.items.put(item.id,item);job.total=1;store.save(job);
        new OfflineRootfsSetup(app).start(job.runtimeSetupId);
        OfflineBundleRunner.recoverIdle(app);
        assertEquals(1,stops);assertEquals(RuntimeSetupTaskState.CANCELLED,tasks.find(job.runtimeSetupId).get().getState());
        OfflineBundleStore.Job result=store.load(job.id);
        assertEquals(OfflineBundleStore.Phase.INTERRUPTED,result.phase);
        assertEquals(OfflineBundleStore.Cleanup.COMPLETE,result.cleanup);assertFalse(store.work(job.id).exists());
        RuntimeInstallationGate.requireComponentSlot(app.getFilesDir(),"next-task");
    }
    @Test public void successEventWithoutDeployedFilesCannotCompleteOfflineRestore() throws Exception {
        String id=id();OfflineRootfsSetup setup=new OfflineRootfsSetup(app);setup.start(id);
        tasks.save(tasks.find(id).get().transition(RuntimeSetupTaskState.SUCCEEDED,"",System.currentTimeMillis()));
        assertEquals("offline_rootfs_not_ready",assertThrows(IOException.class,()->setup.await(id,()->{})).getMessage());
    }
    @Test public void unrelatedSetupCannotBeAwaitedOrCancelledByOfflineParent() throws Exception {
        String id=id();
        tasks.save(RuntimeSetupTask.queued(id,RootfsSetupRecipe.DEFAULT_PACKAGE,RootfsSetupRecipe.DEFAULT_VERSION,
            new String(new char[64]).replace('\0','a'),RootfsSetupRecipe.IMAGE_COMPONENT,
            "normal-base","normal-base",true,System.currentTimeMillis()));
        OfflineRootfsSetup setup=new OfflineRootfsSetup(app);
        assertEquals("offline_rootfs_task_owner_mismatch",assertThrows(IOException.class,()->setup.cancel(id)).getMessage());
        assertEquals("offline_rootfs_task_owner_mismatch",assertThrows(IOException.class,()->setup.await(id,()->{})).getMessage());
        assertEquals(0,stops);
        assertEquals(RuntimeSetupTaskState.QUEUED,tasks.find(id).get().getState());
        assertFalse(RuntimeEditingStop.shellCancelled(app.getFilesDir(),"games-runtime-setup-"+id));
    }
}
