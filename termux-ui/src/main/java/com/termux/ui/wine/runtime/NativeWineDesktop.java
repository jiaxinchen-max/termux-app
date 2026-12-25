package com.termux.ui.wine.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.recovery.GameAssetMutationLock;
import java.io.File;
import java.io.IOException;
import java.util.Collections;

/** Stable internal launch owner reusing the shared default Native container and normal task lifecycle. */
public final class NativeWineDesktop {
    public static final String ID="native-wine-desktop";
    private NativeWineDesktop(){}
    public static String ensure(File files,String title)throws IOException {
        return ensure(files, title, WineDevicePlatform.current());
    }
    public static String ensure(File files,String title,WineDevicePlatform platform)throws IOException {
        return GameAssetMutationLock.call(()->{
            GameStoragePaths paths=new GameStoragePaths(files);
            File root=new File(paths.getRuntimeDirectory(),"native-desktop-root");
            if(!root.isDirectory()&&!root.mkdirs())throw new IOException("game_root_missing");
            FileGameRepository games=new FileGameRepository(paths.getLibraryDirectory());
            Game existing=games.find(ID).orElse(null);
            if(existing!=null&&!existing.isNativeDesktop())throw new IOException("native_desktop_id_conflict");
            FileRuntimeProfileRepository profiles=new FileRuntimeProfileRepository(paths.getProfilesDirectory());
            if(!profiles.find(ID).isPresent())profiles.save(RuntimeProfilePresets.create(ID,RuntimeProfilePreset.RECOMMENDED,platform));
            if(existing==null)games.save(new Game(ID,title,root.toURI().toASCIIString(),Game.NATIVE_DESKTOP,".",Collections.emptyList(),"",0));
            return ID;
        });
    }
}
