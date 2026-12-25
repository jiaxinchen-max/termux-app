package com.termux.ui.service;

import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.*;
import com.termux.ui.wine.runtime.NativeBox64Versions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

public class ComponentMutationStopTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void unrelatedInvalidZinkDoesNotBlockVortekOrRewriteTheProfile() throws Exception {
        File files = temp.newFolder();
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile profile = RuntimeProfilePresets.create("unrelated", RuntimeProfilePreset.RECOMMENDED);
        File record = saveWithInvalidZink(paths, profile);
        byte[] before = java.nio.file.Files.readAllBytes(record.toPath());
        List<String> stopped = new ArrayList<>();
        ComponentMutationStop.stop(files, host(stopped), VortekComponents.ID);
        assertTrue(stopped.contains(new File(files, "usr/glibc/components/" + VortekComponents.ID).getAbsolutePath()));
        assertFalse(stopped.contains(paths.getContainerPrefixDirectory(profile.getContainerId(),
            profile.getRuntimeBackendType(), profile.getWinePackage()).getAbsolutePath()));
        assertArrayEquals(before, java.nio.file.Files.readAllBytes(record.toPath()));
        try { new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(profile.getId()); fail(); }
        catch (java.io.IOException expected) { assertTrue(expected.getMessage().contains("zink_selection_invalid")); }
    }

    @Test public void invalidLaunchSettingsCannotHideAnActiveVortekConsumer() throws Exception {
        File files = temp.newFolder();
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile profile = profile("vortek-game", "glibc_wine_10.0", VortekComponents.ID,
            GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        saveWithInvalidZink(paths, profile);
        new com.termux.ui.wine.data.FileLaunchTaskRepository(paths.getLaunchTasksDirectory())
            .save(LaunchTask.queued("active", profile.getId(), System.currentTimeMillis()));
        List<String> stopped = new ArrayList<>();
        try { ComponentMutationStop.stop(files, host(stopped), VortekComponents.ID); fail(); }
        catch (java.io.IOException expected) {
            assertEquals("component_in_use_stop_session:" + VortekComponents.ID, expected.getMessage());
        }
        assertTrue(stopped.isEmpty());
    }

    @Test public void relatedWineStillStopsItsConsumerWithInvalidLaunchSettings() throws Exception {
        File files = temp.newFolder();
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile profile = RuntimeProfilePresets.create("wine-game", RuntimeProfilePreset.RECOMMENDED);
        saveWithInvalidZink(paths, profile);
        com.termux.ui.wine.data.FileLaunchTaskRepository launches =
            new com.termux.ui.wine.data.FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        launches.save(LaunchTask.queued("active", profile.getId(), System.currentTimeMillis()));
        List<String> stopped = new ArrayList<>();
        ComponentMutationStop.stop(files, host(stopped), profile.getWinePackage());
        assertTrue(stopped.contains(paths.getContainerPrefixDirectory(profile.getContainerId(),
            profile.getRuntimeBackendType(), profile.getWinePackage()).getAbsolutePath()));
        assertEquals(LaunchTaskState.CANCELLED, launches.find("active").get().getState());
    }

    @Test public void unknownComponentOwnershipFailsBeforeStoppingOrPublishing() throws Exception {
        File files = temp.newFolder();
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile profile = RuntimeProfilePresets.create("unknown-owner", RuntimeProfilePreset.RECOMMENDED);
        File record = saveWithInvalidZink(paths, profile);
        java.util.Properties data = load(record);
        data.remove("graphicsDriver");
        store(record, data);
        new com.termux.ui.wine.data.FileLaunchTaskRepository(paths.getLaunchTasksDirectory())
            .save(LaunchTask.queued("active", profile.getId(), System.currentTimeMillis()));
        List<String> stopped = new ArrayList<>();
        try { ComponentMutationStop.stop(files, host(stopped), VortekComponents.ID); fail(); }
        catch (java.io.IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().startsWith(
                "runtime_profile_component_references_invalid:" + profile.getId()));
        }
        assertTrue(stopped.isEmpty());
    }

    @Test public void defaultProotBox64StopsOrdinaryWineButNotArmHangover() throws Exception {
        for (String wine : new String[]{"rootfs_wine_10.0", "rootfs_hangover_11.16"}) {
            File files = temp.newFolder();
            GameStoragePaths paths = new GameStoragePaths(files);
            RuntimeProfile profile = profile("game", wine, "rootfs-llvmpipe", GameRuntimeBackendType.ROOTFS_PROOT);
            saveWithInvalidZink(paths, profile);
            List<String> stopped = new ArrayList<>();
            ComponentMutationStop.stop(files, host(stopped), ProotBox64Versions.DEFAULT_ID);
            boolean prefixStopped = stopped.contains(paths.getContainerPrefixDirectory(profile.getContainerId(),
                profile.getRuntimeBackendType(), profile.getWinePackage()).getAbsolutePath());
            assertEquals(wine, !wine.startsWith("rootfs_hangover_"), prefixStopped);
        }
    }

    private static LocalGamesHost host(List<String> stopped) {
        return new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public void forceStopRuntimeProcesses(List<String> scopes) { stopped.addAll(scopes); }
        };
    }

    private static RuntimeProfile profile(String id, String wine, String graphics, GameRuntimeBackendType backend) {
        return new RuntimeProfile(id, wine, graphics, "shared-dxvk-gplasync-2.7.1-1", "pulseaudio", "1280x720",
            "INTERMEDIATE", ZinkComponents.supports(graphics)
                ? Collections.singletonMap(ZinkComponents.KEY, ZinkComponents.DEFAULT_ID) : Collections.emptyMap(),
            "xinput", com.termux.ui.domain.LaunchExecutionMode.APP_SHELL,
            Collections.emptyMap(), backend, backend == GameRuntimeBackendType.ROOTFS_PROOT
                ? "ubuntu-26.04-games-rootfs" : "", "container");
    }

    private static File saveWithInvalidZink(GameStoragePaths paths, RuntimeProfile profile) throws Exception {
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(profile);
        File record = new File(paths.getProfilesDirectory(), profile.getId() + ".properties");
        java.util.Properties data = load(record);
        int count = Integer.parseInt(data.getProperty("environment.count"));
        for (int i = 0; i <= count; i++) {
            String key = "environment." + i + ".key";
            if (i == count || ZinkComponents.KEY.equals(data.getProperty(key))) {
                data.setProperty(key, ZinkComponents.KEY);
                data.setProperty("environment." + i + ".value", "invalid-test-selection");
                if (i == count) data.setProperty("environment.count", Integer.toString(count + 1));
                break;
            }
        }
        store(record, data);
        return record;
    }

    private static java.util.Properties load(File record) throws Exception {
        java.util.Properties data = new java.util.Properties();
        try (java.io.InputStream input = new java.io.FileInputStream(record)) { data.load(input); }
        return data;
    }

    private static void store(File record, java.util.Properties data) throws Exception {
        try (java.io.OutputStream output = new java.io.FileOutputStream(record)) { data.store(output, null); }
    }
    @Test public void mutatingDefaultBox64StopsGamesWithoutAnExplicitSelection() throws Exception {
        File files = temp.newFolder();
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile base = RuntimeProfilePresets.create("wine-default", RuntimeProfilePreset.RECOMMENDED);
        Map<String, String> environment = new LinkedHashMap<>(base.getEnvironment());
        environment.remove("GAMES_CUSTOM_BOX64_ID");
        RuntimeProfile profile = new RuntimeProfile(base.getId(), base.getWinePackage(), base.getGraphicsDriver(),
            base.getDxWrapper(), base.getAudioDriver(), base.getResolution(), base.getBox64Preset(), environment,
            base.getInputProfileId(), base.getComponentVersions());
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(profile);
        List<String> stopped = new ArrayList<>();
        LocalGamesHost host = new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public void forceStopRuntimeProcesses(List<String> scopes) { stopped.addAll(scopes); }
        };
        ComponentMutationStop.stop(files, host, "glibc_box64_0.2.8");
        assertFalse(stopped.contains(paths.getContainerPrefixDirectory(profile.getContainerId(),
            profile.getRuntimeBackendType(), profile.getWinePackage()).getAbsolutePath()));
        stopped.clear();
        ComponentMutationStop.stop(files, host, NativeBox64Versions.DEFAULT_ID);
        assertTrue(stopped.contains(paths.getContainerPrefixDirectory(profile.getContainerId(),
            profile.getRuntimeBackendType(), profile.getWinePackage()).getAbsolutePath()));
    }

    @Test public void versionedOpenGLMaintenanceRequiresStoppingConsumerBeforeAnyMutation() throws Exception {
        File files=temp.newFolder();GameStoragePaths paths=new GameStoragePaths(files);
        RuntimeProfile profile=new RuntimeProfile("game","glibc_wine_10.0",OpenGLComponents.CLIENTS.get(0),
            OpenGLComponents.WINED3D.get(0),"pulseaudio","1280x720","INTERMEDIATE",Collections.emptyMap(),
            "xinput",com.termux.ui.domain.LaunchExecutionMode.APP_SHELL,Collections.emptyMap(),
            GameRuntimeBackendType.GLIBC_TERMUX_BOX,"","container");
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(profile);
        new com.termux.ui.wine.data.FileLaunchTaskRepository(paths.getLaunchTasksDirectory())
            .save(LaunchTask.queued("launch","game",System.currentTimeMillis()));
        List<String> stopped=new ArrayList<>();
        LocalGamesHost host=new LocalGamesHost(){public boolean isRuntimeAvailable(){return true;}
            public void forceStopRuntimeProcesses(List<String> scopes){stopped.addAll(scopes);}};
        for(String id:new String[]{profile.getGraphicsDriver(),profile.getDxWrapper(),OpenGLComponents.DEFAULT_HOST}){
            try{ComponentMutationStop.stop(files,host,id);fail();}
            catch(java.io.IOException expected){assertEquals("component_in_use_stop_session:"+id,expected.getMessage());}
        }
        assertTrue(stopped.isEmpty());
    }

    @Test public void wineUninstallStopsOrphanPrefixProcessesWithoutAGameProfile() throws Exception {
        File files = temp.newFolder();
        File prefix = new GameStoragePaths(files).getNativePrefixDirectory("old", "glibc_wine_10.0");
        assertTrue(prefix.mkdirs());
        List<String> stopped = new ArrayList<>();
        LocalGamesHost host = new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public void forceStopRuntimeProcesses(List<String> scopes) { stopped.addAll(scopes); }
        };
        ComponentMutationStop.stop(files, host, "glibc_wine_10.0");
        assertTrue(stopped.contains(prefix.getAbsolutePath()));
    }
}
