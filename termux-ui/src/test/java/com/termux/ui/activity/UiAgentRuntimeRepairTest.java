package com.termux.ui.activity;

import android.content.Context;
import android.content.ContextWrapper;

import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.RuntimeSetupRequest;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.desktop.api.DesktopTasks;
import com.termux.ui.desktop.data.FileDesktopDistroRepository;
import com.termux.ui.desktop.domain.DesktopDe;
import com.termux.ui.desktop.domain.DesktopDistro;
import com.termux.ui.desktop.domain.DesktopGlMode;
import com.termux.ui.desktop.domain.DesktopGuestGlMode;
import com.termux.ui.desktop.domain.DesktopRunMode;
import com.termux.ui.desktop.domain.DesktopUsbStorageMode;
import com.termux.ui.service.SetupPreparationLog;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FilePrefixSetupTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.PrefixSetupTask;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.runtime.GameContainerFactory;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UiAgentRuntimeRepairTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void winePlanKeepsTheProfileUntilApplicationAndReportsPreparationFailure() throws Exception {
        Context app = isolatedContext();
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        String gameId = "repair-game";
        new FileGameRepository(paths.getLibraryDirectory()).save(new Game(gameId, "Wine fixture", "file:///fixture",
            "fixture.exe", ".", Collections.emptyList(), "", 0));
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        RuntimeProfile profile = RuntimeProfilePresets.create(gameId, RuntimeProfilePreset.COMPATIBILITY).withContainerId("fixture-prefix");
        profiles.save(profile);
        new FileGameContainerRepository(paths.getContainersDirectory()).save(GameContainerFactory.fromProfile(profile, paths));
        String originalResolution = profiles.find(gameId).get().getResolution();
        UiAgentRuntimeRepair repair = repair(app, "wine", "LocalGamesActivity");
        JSONObject plan = repair.execute(action("runtime_plan", gameId).put("resolution", "960x540"), () -> {});
        assertTrue(plan.getString("confirmation").contains("native_prefix_wine_10.0 r"));
        assertEquals(originalResolution, profiles.find(gameId).get().getResolution());
        JSONObject apply = apply(gameId, plan);
        assertThrows(IOException.class, () -> repair.execute(new JSONObject(apply.toString())
            .put("confirmation", "fabricated confirmation"), () -> {}));
        assertEquals(originalResolution, profiles.find(gameId).get().getResolution());

        JSONObject accepted = repair.execute(apply, () -> {});
        assertEquals("submitted", accepted.getString("state"));
        assertEquals("960x540", profiles.find(gameId).get().getResolution());
        String id = accepted.getString("task_id");
        FilePrefixSetupTaskRepository tasks = new FilePrefixSetupTaskRepository(paths.getPrefixSetupTasksDirectory());
        PrefixSetupTask task = tasks.find(id).get();
        assertEquals(gameId, task.getGameId());
        tasks.save(task.transition(RuntimeSetupTaskState.FAILED, "component_prepare_failed", System.currentTimeMillis()));
        new SetupPreparationLog(app.getFilesDir(), id).append("Pinned Wine download unavailable");
        JSONObject failed = repair.execute(action("runtime_status", gameId).put("task_id", id), () -> {});
        assertEquals("failed", failed.getString("state"));
        assertEquals("component_prepare_failed", failed.getString("error"));
        assertTrue(failed.getString("preparation_log").contains("Pinned Wine download unavailable"));
    }

    @Test public void desktopRepairUsesItsOwnInstallerReceiptAndPreservesTheDistributionId() throws Exception {
        Context app = isolatedContext();
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        FileDesktopDistroRepository desktops = new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory());
        String desktopId = "repair-desktop";
        String alias = "ubuntu-xfce4-fixture";
        desktops.save(new DesktopDistro(desktopId, "Desktop fixture", DesktopRunMode.PROOT, alias,
            DesktopDe.XFCE4, DesktopGlMode.SYSTEM, DesktopGuestGlMode.DEFAULT, "1280x720", 60, DesktopUsbStorageMode.OFF));
        AtomicReference<RuntimeSetupRequest> request = new AtomicReference<>();
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(java.util.List<String> paths) { }
            @Override public void startTermuxPackageInstall(RuntimeSetupRequest candidate) { request.set(candidate); }
        });
        UiAgentRuntimeRepair repair = repair(app, "desktop", "DesktopActivity");
        JSONObject plan = repair.execute(action("runtime_plan", desktopId).put("refresh_rate", 30), () -> {});
        assertTrue(plan.getString("confirmation").contains("ubuntu:resolute"));
        assertEquals(60, desktops.find(desktopId).get().getRefreshRate());
        assertNull(request.get());
        String taskId = repair.execute(apply(desktopId, plan), () -> {}).getString("task_id");
        assertEquals(taskId, request.get().getTaskId());
        assertEquals(alias, desktops.find(desktopId).get().getProotDistro());
        assertEquals(30, desktops.find(desktopId).get().getRefreshRate());

        DesktopTasks installer = new DesktopTasks(app);
        assertTrue(new String(Files.readAllBytes(new File(request.get().getSpecPath()).toPath()), StandardCharsets.UTF_8)
            .contains(installer.repairResult(taskId).getPath()));
        Files.createDirectories(installer.repairResult(taskId).getParentFile().toPath());
        Files.write(installer.repairResult(taskId).toPath(), "exit:17\n".getBytes(StandardCharsets.UTF_8));
        Files.write(installer.repairLog(taskId).toPath(), "fixture package error\n".getBytes(StandardCharsets.UTF_8));
        JSONObject failed = repair.execute(action("runtime_status", desktopId).put("task_id", taskId), () -> {});
        assertEquals("failed", failed.getString("state"));
        assertEquals("exit:17", failed.getString("error"));
        assertTrue(failed.getString("log").contains("fixture package error"));
    }

    private Context isolatedContext() throws IOException {
        File files = temporary.newFolder().getCanonicalFile();
        return new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return files; }
        };
    }

    private static UiAgentRuntimeRepair repair(Context app, String kind, String page) throws Exception {
        return new UiAgentRuntimeRepair(app, UiAgentScope.of(new JSONObject().put("kind", kind).put("page", page)));
    }

    private static JSONObject action(String action, String id) throws Exception {
        return new JSONObject().put("action", action).put("entity_id", id);
    }

    private static JSONObject apply(String id, JSONObject plan) throws Exception {
        return action("runtime_apply", id).put("plan_id", plan.getString("plan_id"))
            .put("confirmation", plan.getString("confirmation"));
    }
}
