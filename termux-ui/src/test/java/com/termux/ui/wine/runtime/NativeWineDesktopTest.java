package com.termux.ui.wine.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.*;
import com.termux.ui.wine.domain.*;
import java.io.*;
import java.net.URI;
import java.util.Collections;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NativeWineDesktopTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test public void desktopIsStableHiddenAndUsesDefaultNativeWineWithoutAnExe()throws Exception {
        File files=temporary.newFolder();GameStoragePaths paths=new GameStoragePaths(files);
        String id=NativeWineDesktop.ensure(files,"Wine desktop");
        assertEquals(id,NativeWineDesktop.ensure(files,"Wine desktop"));
        FileGameRepository games=new FileGameRepository(paths.getLibraryDirectory());
        Game desktop=games.find(id).get();assertTrue(desktop.isNativeDesktop());assertEquals(1,games.list().size());
        File root=new File(new URI(desktop.getRootUri()));assertTrue(root.isDirectory());
        assertFalse(new File(root,desktop.getExecutable()).exists());
        RuntimeProfile profile=new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(id).get();
        assertEquals("glibc_wine_10.0",profile.getWinePackage());assertEquals(GameContainer.DEFAULT_ID,profile.getContainerId());
        assertEquals(GameRuntimeBackendType.GLIBC_TERMUX_BOX,profile.getRuntimeBackendType());
        assertTrue(new GlibcTermuxBoxBackend().requiredComponentIds(profile).contains(profile.getWinePackage()));
        GameLibraryRepository library=new GameLibraryRepository(games,g->GameAccessState.ACCESSIBLE);
        assertTrue(library.load().isEmpty());
        games.save(new Game("user","User game",root.toURI().toString(),"game.exe",".",Collections.emptyList(),"",0));
        assertEquals("user",library.load().get(0).getGame().getId());
        FileRuntimeProfileRepository profiles=new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        profiles.save(new RuntimeProfile(id,"glibc_wine_9.0-staging",profile.getGraphicsDriver(),profile.getDxWrapper(),profile.getAudioDriver(),profile.getResolution(),profile.getBox64Preset(),profile.getEnvironment(),profile.getInputProfileId(),profile.getComponentVersions()));
        NativeWineDesktop.ensure(files,"Wine desktop");
        assertEquals("glibc_wine_9.0-staging",profiles.find(id).get().getWinePackage());
    }
    @Test public void builtinCanOnlyFreezeAsANativeDesktopAndNormalExeChecksRemain()throws Exception {
        File files=temporary.newFolder();GameStoragePaths paths=new GameStoragePaths(files);
        String id=NativeWineDesktop.ensure(files,"Wine desktop");
        Game game=new FileGameRepository(paths.getLibraryDirectory()).find(id).get();
        RuntimeProfile profile=new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(id).get();
        File root=new File(new URI(game.getRootUri()));LaunchSpecFactory factory=new LaunchSpecFactory(paths);
        LaunchSpec spec=factory.create("desktop-test",game,profile,root.getPath(),new GlibcTermuxBoxBackend(),"",true);
        assertTrue(spec.isDesktopOnly());assertEquals(Game.NATIVE_DESKTOP,spec.getExecutable());
        assertThrows(IOException.class,()->factory.create("launch-test",game,profile,root.getPath()));
        Game missing=new Game(id,"Missing",root.toURI().toString(),"missing.exe",".",Collections.emptyList(),"",0);
        assertThrows(IOException.class,()->factory.create("desktop-missing",missing,profile,root.getPath(),new GlibcTermuxBoxBackend(),"",true));
    }
    @Test public void reservedIdentityNeverOverwritesAGame()throws Exception {
        File files=temporary.newFolder();GameStoragePaths paths=new GameStoragePaths(files);
        FileGameRepository games=new FileGameRepository(paths.getLibraryDirectory());
        games.save(new Game(NativeWineDesktop.ID,"User",files.toURI().toString(),"game.exe",".",Collections.emptyList(),"",0));
        assertThrows(IOException.class,()->NativeWineDesktop.ensure(files,"Wine desktop"));
        assertEquals("User",games.find(NativeWineDesktop.ID).get().getName());
    }
}
