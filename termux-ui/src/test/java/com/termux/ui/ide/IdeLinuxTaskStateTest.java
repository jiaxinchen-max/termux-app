package com.termux.ui.ide;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import java.util.*;
import java.util.concurrent.ExecutorService;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxTaskStateTest {
    private IdeBuildService service;
    private IdeJobStore store;
    private Properties task;

    @Before public void setup()throws Exception {
        service=Robolectric.buildService(IdeBuildService.class).get();
        store=new IdeJobStore(service);ReflectionHelpers.setField(service,"store",store);
        task=new Properties();task.setProperty("id",UUID.randomUUID().toString());
        task.setProperty("operation","linux");task.setProperty("linuxRequest",UUID.randomUUID().toString());
        task.setProperty("state","running");store.write(task);
    }
    @After public void cleanup() {
        ((ExecutorService)ReflectionHelpers.getField(service,"worker")).shutdownNow();
    }
    @Test public void runAndDebugRemainRunningAfterEachCompletedPreflightCleanup()throws Exception {
        for(String action:Arrays.asList("run","debug")) {
            task.setProperty("linuxAction",action);
            for(int phase=0;phase<3;phase++) {
                Properties receipt=store.read();receipt.setProperty("state","cleaning");store.write(receipt);
                service.resumeLinuxTask(task);
                assertEquals("running",store.read().getProperty("state"));
                assertEquals(action,store.read().getProperty("linuxAction"));
            }
            task.setProperty("linuxPhase",action.equals("debug")?"debugging":"running");
            service.resumeLinuxTask(task);
            assertEquals("running",store.read().getProperty("state"));
            assertEquals(task.getProperty("linuxPhase"),store.read().getProperty("linuxPhase"));
        }
    }
    @Test public void cancellationDuringCleanupCannotBeReplacedByLatePreflightCompletion()throws Exception {
        Properties receipt=store.read();receipt.setProperty("state","cleaning");store.write(receipt);
        ReflectionHelpers.setField(service,"cancelled",true);
        assertThrows(InterruptedException.class,()->service.resumeLinuxTask(task));
        assertEquals(receipt,store.read());
    }
    @Test public void cancellingPendingCleanupAndTerminalReceiptsCannotBeResumed()throws Exception {
        for(String state:Arrays.asList("cancelling","cleanup-pending","succeeded","failed","cancelled","interrupted")) {
            Properties receipt=new Properties();receipt.putAll(task);receipt.setProperty("state",state);store.write(receipt);
            assertThrows(state,InterruptedException.class,()->service.resumeLinuxTask(task));
            assertEquals(receipt,store.read());
        }
    }
    @Test public void lateCompletionCannotOverwriteAnotherJobOrRequest()throws Exception {
        for(String key:Arrays.asList("id","linuxRequest")) {
            Properties replacement=new Properties();replacement.putAll(task);
            replacement.setProperty(key,UUID.randomUUID().toString());store.write(replacement);
            assertThrows(InterruptedException.class,()->service.resumeLinuxTask(task));
            assertEquals(replacement,store.read());
        }
    }
    @Test public void targetSelectionIsTerminalAndDoesNotReportProgramSuccess()throws Exception {
        service.recordTargetFailure(task,new IdeLinuxProject.TargetException(IdeLinuxProject.TargetProblem.SELECTION_REQUIRED));
        assertEquals("needs-target",task.getProperty("state"));assertFalse(IdeJobStore.active(task));
        assertEquals("cmake_selection_required",task.getProperty("errorCode"));assertFalse(task.containsKey("linuxProgramStarted"));
        store.write(task);assertThrows(InterruptedException.class,()->service.resumeLinuxTask(task));
    }
    @Test public void noTargetsAndChangedTargetsAreDistinctFailures() {
        for(IdeLinuxProject.TargetProblem problem:Arrays.asList(IdeLinuxProject.TargetProblem.NO_EXECUTABLES,
                IdeLinuxProject.TargetProblem.TARGET_CHANGED,IdeLinuxProject.TargetProblem.INVALID_NAME,IdeLinuxProject.TargetProblem.MODEL_INVALID)) {
            service.recordTargetFailure(task,new IdeLinuxProject.TargetException(problem));
            assertEquals("failed",task.getProperty("state"));assertFalse(IdeJobStore.active(task));
            assertEquals("cmake_"+problem.name().toLowerCase(Locale.ROOT),task.getProperty("errorCode"));
            assertFalse(task.getProperty("message").isEmpty());
        }
    }
}
