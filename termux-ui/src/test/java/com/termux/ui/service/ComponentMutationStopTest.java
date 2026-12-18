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
