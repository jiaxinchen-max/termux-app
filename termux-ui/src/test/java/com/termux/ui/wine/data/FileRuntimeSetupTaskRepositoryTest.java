package com.termux.ui.wine.data;

import com.termux.ui.wine.domain.RuntimeSetupTask;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FileRuntimeSetupTaskRepositoryTest {
    private static final String SHA =
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void offlineBaseIntentSurvivesRestartAndEveryTransition() throws Exception {
        java.io.File directory=temporary.newFolder("offline-setup");
        FileRuntimeSetupTaskRepository store=new FileRuntimeSetupTaskRepository(directory);
        RuntimeSetupTask task=new RuntimeSetupTask("setup-1","ubuntu-26.04-games-rootfs",13,SHA,
            "rootfs_ubuntu2604_hangover_pdb2_minimal","offline-base","offline-base",true,true,
            RuntimeSetupTaskState.QUEUED,"",10,10);
        for(RuntimeSetupTaskState state:new RuntimeSetupTaskState[]{RuntimeSetupTaskState.PREPARING,
            RuntimeSetupTaskState.BUILDING,RuntimeSetupTaskState.VERIFYING,RuntimeSetupTaskState.SUCCEEDED}) {
            task=task.transition(state,"",task.getUpdatedAt()+1);store.save(task);
            task=new FileRuntimeSetupTaskRepository(directory).find(task.getTaskId()).get();
            assertTrue(task.isOfflineOnly());assertTrue(task.isBaseOnly());assertEquals(state,task.getState());
        }
    }

    @Test
    public void persistsBuildStateAcrossRepositoryInstances() throws Exception {
        java.io.File directory = temporary.newFolder("setup-tasks");
        FileRuntimeSetupTaskRepository first =
            new FileRuntimeSetupTaskRepository(directory);
        RuntimeSetupTask queued = RuntimeSetupTask.queued("task-1",
            "ubuntu-26.04-games-rootfs", 1, SHA, "rootfs_hangover_11.16",
            "container-game-a", "container-game-a", false, 10);
        first.save(queued.transition(RuntimeSetupTaskState.BUILDING, "", 20));

        RuntimeSetupTask restored = new FileRuntimeSetupTaskRepository(directory)
            .find("task-1").get();

        assertEquals(RuntimeSetupTaskState.BUILDING, restored.getState());
        assertEquals(SHA, restored.getRecipeSha256());
        assertEquals("rootfs_hangover_11.16", restored.getSourceComponentId());
        assertEquals("container-game-a", restored.getContainerId());
        assertEquals("container-game-a", restored.getContainerName());
        assertTrue(new java.io.File(directory, "task-1.properties").isFile());
    }
}
