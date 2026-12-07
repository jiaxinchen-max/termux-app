package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeWorkspaceCloseServiceTest {
    private Context app;
    private IdeJobStore store;
    private ServiceController<IdeBuildService> controller;
    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication(); store = new IdeJobStore(app);
        reset(); controller = Robolectric.buildService(IdeBuildService.class).create();
    }
    private void reset() {
        ReflectionHelpers.setStaticField(IdeBuildService.class, "owned", false);
        ((Map<?, ?>)ReflectionHelpers.getStaticField(IdeBuildService.class,"PROJECT_EPOCHS")).clear();
        ((Set<?>)ReflectionHelpers.getStaticField(IdeBuildService.class,"CLOSING_PROJECTS")).clear();
    }
    @After public void destroy() { reset(); controller.destroy(); }
    private Properties task(String project, String operation, String state) throws Exception {
        Properties p = new Properties(); p.setProperty("id", UUID.randomUUID().toString());
        p.setProperty("project", project); p.setProperty("operation", operation); p.setProperty("state", state);
        store.write(p); return p;
    }
    @Test public void projectCloseCancelsAndroidBuildActionsAndSyncByTaskIdentity() throws Exception {
        for (String operation : Arrays.asList("build", "gradle", "build-action", "sync", "linux")) {
            Properties original = task("a", operation, "running");
            IdeBuildService.beginWorkspaceClose("a");
            IdeBuildService.finishWorkspace(app,"a",System.nanoTime()+TimeUnit.SECONDS.toNanos(2));
            Intent cancel = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
            assertNotNull(operation, cancel);
            assertEquals("cancel", cancel.getStringExtra("operation"));
            assertEquals(original.getProperty("id"), cancel.getStringExtra("jobId"));
            assertEquals("a", cancel.getStringExtra("cancelProject"));
            assertFalse(IdeJobStore.active(store.read()));
        }
    }
    @Test public void closingAnotherProjectOrIndependentJobDoesNotCancelIt() throws Exception {
        for (String operation : Arrays.asList("clone", "prepare", "sync")) {
            Properties original = task(operation.equals("sync") ? "b" : "a", operation, "running");
            IdeBuildService.finishWorkspace(app,"a",System.nanoTime()+TimeUnit.SECONDS.toNanos(1));
            assertEquals(original, store.read());
            assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        }
    }
    @Test public void terminalStateStillWaitsForServiceOwnershipToBeReleased() throws Exception {
        Properties p = task("a", "build-action", "succeeded");
        ReflectionHelpers.setStaticField(IdeBuildService.class, "owned", true);
        ReflectionHelpers.setStaticField(IdeBuildService.class, "ownedProject", "a");
        ReflectionHelpers.setStaticField(IdeBuildService.class, "ownedOperation", "build-action");
        ReflectionHelpers.setStaticField(IdeBuildService.class, "ownedTask", p.getProperty("id"));
        FutureTask<Void> closing = new FutureTask<>(() -> {
            IdeBuildService.finishWorkspace(app,"a",System.nanoTime()+TimeUnit.SECONDS.toNanos(3)); return null;
        });
        new Thread(closing).start();
        try { closing.get(120,TimeUnit.MILLISECONDS); fail("slot is still owned"); }
        catch (TimeoutException expected) { }
        ReflectionHelpers.setStaticField(IdeBuildService.class,"owned",false);
        closing.get(2,TimeUnit.SECONDS);
    }
    @Test public void queuedOldLaunchIsRejectedEvenAfterProjectIsOpenedAgain() throws Exception {
        IdeBuildService.startBuildAction(app,"a","BUILD",null,0);
        Intent old = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertNotNull(old); assertTrue(old.hasExtra("projectEpoch"));
        IdeBuildService.beginWorkspaceClose("a"); IdeBuildService.openWorkspace("a");
        Properties before = store.read(); controller.get().onStartCommand(old,0,1);
        assertEquals(before,store.read());
        assertFalse(ReflectionHelpers.getStaticField(IdeBuildService.class,"owned"));
        IdeBuildService.beginWorkspaceClose("a");
        try { IdeBuildService.start(app,"sync","a"); fail(); }
        catch (IllegalStateException expected) { assertEquals("Project is closing",expected.getMessage()); }
    }
    @Test public void delayedCancellationCannotTouchReplacementTask() throws Exception {
        Properties old = task("a","sync","running");
        Intent cancel = new Intent(app,IdeBuildService.class).putExtra("operation","cancel")
            .putExtra("jobId",old.getProperty("id")).putExtra("cancelProject","a");
        Properties replacement = task("b","build-action","running");
        ReflectionHelpers.setField(controller.get(),"cancelled",false);
        controller.get().onStartCommand(cancel,0,2);
        assertEquals(replacement,store.read());
        assertFalse(ReflectionHelpers.getField(controller.get(),"cancelled"));
    }
    @Test public void expiredCleanupDoesNotPretendTheServiceReleasedItsSlot() throws Exception {
        task("a","sync","succeeded");
        ReflectionHelpers.setStaticField(IdeBuildService.class,"owned",true);
        ReflectionHelpers.setStaticField(IdeBuildService.class,"ownedProject","a");
        ReflectionHelpers.setStaticField(IdeBuildService.class,"ownedOperation","sync");
        try {
            IdeBuildService.finishWorkspace(app,"a",System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(80));fail();
        } catch(TimeoutException expected) { assertTrue(ReflectionHelpers.getStaticField(IdeBuildService.class,"owned")); }
    }
}
