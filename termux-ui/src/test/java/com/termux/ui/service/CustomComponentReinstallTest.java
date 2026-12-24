package com.termux.ui.service;

import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.components.offline.OfflinePayloads;
import com.termux.ui.data.*;
import com.termux.ui.domain.*;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class CustomComponentReinstallTest {
    private CustomComponentInstallForegroundService service;
    private GameStoragePaths paths;
    private FileCustomComponentInstallTaskRepository tasks;
    private FileCustomRuntimeComponentRepository registry;
    private File source, old, cDrive;
    private String sha;
    private final String id = "custom-wine-reinstall";
    private final AtomicInteger starts = new AtomicInteger();

    @Before public void setup() throws Exception {
        service = Robolectric.buildService(CustomComponentInstallForegroundService.class).get();
        paths = new GameStoragePaths(service.getFilesDir());
        tasks = new FileCustomComponentInstallTaskRepository(paths.getCustomComponentInstallTasksDirectory());
        registry = new FileCustomRuntimeComponentRepository(paths.getCustomRuntimeComponentsDirectory());
        ReflectionHelpers.setField(service, "paths", paths);
        ReflectionHelpers.setField(service, "tasks", tasks);
        LocalGamesHost host = (LocalGamesHost) Proxy.newProxyInstance(LocalGamesHost.class.getClassLoader(),
            new Class<?>[]{LocalGamesHost.class}, (proxy, method, args) -> {
                if (method.getName().equals("startRuntimeSetup")) {
                    if (starts.incrementAndGet() == 1) {
                        assertFalse(old.exists()); assertFalse(cDrive.exists());
                        assertEquals(CustomComponentInstallTaskState.QUEUED, tasks.find("new-task").get().getState());
                    }
                    assertTrue(new File(paths.getCustomComponentStagingDirectory(), "new-task.payload").isFile());
                }
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class) return 0;
                if (method.getReturnType() == long.class) return 0L;
                return null;
            });
        ReflectionHelpers.setField(service, "host", host);
        source = new File(paths.getCustomComponentStagingDirectory(), "picked.archive"); write(source, "new verified input");
        sha = OfflinePayloads.digest(source, () -> {});
        CustomRuntimeComponent entry = new CustomRuntimeComponent(id, CustomRuntimeComponent.Kind.WINE,
            null, "test", 1, sha, GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        registry.save(entry);
        old = new File(CustomComponentInstallation.directory(paths, entry), "old-only"); write(old, "delete");
        cDrive = new File(paths.getContainersDirectory(), "test/native-prefixes/" + id + "/drive_c/save"); write(cDrive, "delete");
    }

    @Test public void wineCleanupPreservesNewInputAndDoesNotCancelItsOwnTask() throws Exception {
        enqueue(sha);
        assertEquals(1, starts.get());
        assertEquals(CustomComponentInstallTaskState.RUNNING, tasks.find("new-task").get().getState());
        File staged = new File(paths.getCustomComponentStagingDirectory(), "new-task.payload");
        assertEquals(sha, OfflinePayloads.digest(staged, () -> {}));
        // Simulate a process restart before the shell reports a result. The verified
        // transaction survives cleanup of task staging and does not remove the target again.
        write(old, "partial-new-payload"); Files.delete(staged.toPath());
        ReflectionHelpers.<java.util.Set<String>>getField(service, "submitted").clear();
        invoke("prepareAndStart", new Class<?>[]{CustomComponentInstallTask.class, File.class}, tasks.find("new-task").get(), staged);
        assertEquals(2, starts.get()); assertTrue(old.isFile());
        assertEquals(sha, OfflinePayloads.digest(staged, () -> {}));
    }

    @Test public void invalidReplacementDoesNotDeleteInstalledWineOrStartShell() throws Exception {
        try { enqueue(new String(new char[64]).replace('\0', '0')); fail(); }
        catch (IOException expected) { assertEquals("offline_payload_mismatch", expected.getMessage()); }
        assertEquals(0, starts.get()); assertTrue(old.isFile()); assertTrue(cDrive.isFile());
    }

    private void enqueue(String expectedSha) throws Exception {
        invoke("enqueue", new Class<?>[]{String.class, String.class, CustomRuntimeComponent.Kind.class,
            RuntimeTranslator.class, String.class, String.class, String.class, GameRuntimeBackendType.class},
            "new-task", id, CustomRuntimeComponent.Kind.WINE, null, "test", source.getAbsolutePath(), expectedSha,
            GameRuntimeBackendType.GLIBC_TERMUX_BOX);
    }
    private Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = service.getClass().getDeclaredMethod(name, types); method.setAccessible(true);
        try { return method.invoke(service, args); }
        catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception) throw (Exception) error.getCause();
            throw (Error) error.getCause();
        }
    }
    private void write(File file, String text) throws Exception {
        file.getParentFile().mkdirs(); Files.write(file.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
