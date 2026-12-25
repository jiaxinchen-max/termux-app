package com.termux.ui.service;

import android.os.*;
import com.termux.ui.api.*;
import com.termux.ui.components.*;
import com.termux.ui.components.delivery.ComponentDeliveryCoordinator;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTaskState;
import java.io.*;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static com.termux.ui.components.install.RestoredComponentFixture.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class ComponentLocalReuseTest {
    private ComponentTaskForegroundService service;
    private ComponentDeliveryCoordinator delivery;
    private File source;
    private final String id = "shared-dxvk-gplasync-2.7.1-1";
    private int publications;
    private boolean ready, reject, publishWithoutFiles;

    @Before public void setup() throws Exception {
        service = Robolectric.buildService(ComponentTaskForegroundService.class).get();
        source = restore(service.getFilesDir(), id); dxvkPayload(source);
        ComponentStoragePaths paths = new ComponentStoragePaths(service.getFilesDir());
        FileComponentTaskRepository tasks = new FileComponentTaskRepository(paths.getTasksDirectory());
        delivery = new ComponentDeliveryCoordinator(tasks,
            new ComponentDownloader(tasks, paths.getDownloadsDirectory(), url -> { throw new AssertionError("No network for restored components"); }),
            new ComponentInstaller(tasks, paths.getInstallDirectory(), new AndroidArchiveFileOperations()), paths.getDownloadsDirectory());
        ReflectionHelpers.setField(service, "coordinator", delivery);
        ReflectionHelpers.setField(service, "componentIndex", index());
        LocalGames.install(context -> new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public boolean isRuntimeComponentAvailable(String selected, int version, String sha) { return ready; }
            public boolean activateRuntimeComponent(RuntimeComponentActivation request) {
                assertEquals(id, request.getComponentId()); assertEquals(source, request.getPreparedDirectory());
                publications++; if (reject) return false;
                ready = !publishWithoutFiles; return true;
            }
        });
    }

    @Test public void ordinaryInstallPublishesRestoredSharedComponentWithoutDownloadOrReplacement() throws Exception {
        handle(ComponentTasks.ACTION_INSTALL, "local-install", null);
        assertEquals(1, publications);
        assertEquals(ComponentTaskState.INSTALLED, delivery.find("local-install").get().getState());
        assertEquals(source, new ComponentInstallationReader(new ComponentStoragePaths(service.getFilesDir())
            .getInstallDirectory()).read(id).getActive().get().getDirectory());
        assertFalse(new File(new ComponentStoragePaths(service.getFilesDir()).getTasksDirectory(), "local-install.fresh").exists());
    }

    @Test public void alreadyPublishedOrdinaryInstallDoesNotPublishAgain() throws Exception {
        ready = true; handle(ComponentTasks.ACTION_INSTALL, "local-ready", null);
        assertEquals(0, publications);
        assertEquals(ComponentTaskState.INSTALLED, delivery.find("local-ready").get().getState());
    }

    @Test public void rejectedLocalActivationFailsDurablyInsteadOfLeavingDownloadRecoveryQueued() throws Exception {
        reject = true; handle(ComponentTasks.ACTION_INSTALL, "local-failed", null);
        assertEquals(1, publications);
        assertEquals(ComponentTaskState.FAILED, delivery.find("local-failed").get().getState());
        assertTrue(delivery.recoverableTaskIds().isEmpty());
        assertTrue(new File(source, "x32/d3d11.dll").isFile());
    }

    @Test public void dependencyActivationAcknowledgesCompletionAndPropagatesPublicationError() throws Exception {
        AtomicInteger result = new AtomicInteger(-1);
        ResultReceiver receiver = new ResultReceiver(null) {
            protected void onReceiveResult(int code, Bundle data) { result.set(code); }
        };
        handle(ComponentTasks.ACTION_ACTIVATE, "activate-success", receiver);
        assertEquals(0, result.get()); assertEquals(1, publications);
        reject = true; result.set(-1);
        handle(ComponentTasks.ACTION_ACTIVATE, "activate-failed", receiver);
        assertEquals(1, result.get());
    }

    @Test public void ordinaryInstallDoesNotReportSuccessUntilHostPublicationIsActuallyAvailable() throws Exception {
        publishWithoutFiles = true; handle(ComponentTasks.ACTION_INSTALL, "local-not-ready", null);
        assertEquals(1, publications);
        assertEquals(ComponentTaskState.FAILED, delivery.find("local-not-ready").get().getState());
    }

    private void handle(String action, String task, ResultReceiver receiver) throws Exception {
        Method method = ComponentTaskForegroundService.class.getDeclaredMethod("handleCommand",
            String.class, String.class, String.class, ResultReceiver.class);
        method.setAccessible(true); method.invoke(service, action, task, id, receiver);
    }
}
