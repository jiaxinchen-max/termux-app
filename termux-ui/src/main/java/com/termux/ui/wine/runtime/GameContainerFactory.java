package com.termux.ui.wine.runtime;

import androidx.annotation.Nullable;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.domain.GameContainer;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.domain.RuntimeTranslator;
import com.termux.ui.wine.domain.WineDllOverrides;

import java.util.LinkedHashMap;
import java.util.Map;

/** Creates the global GLIBC runtime and per-game isolated runtime containers. */
public final class GameContainerFactory {
    private GameContainerFactory() { }

    /** Convenience for catalog profiles; custom Wine requires the registry-aware overload. */
    public static GameContainer fromProfile(RuntimeProfile profile) {
        return fromProfile(profile, null);
    }

    public static GameContainer fromProfile(RuntimeProfile profile, @Nullable GameStoragePaths paths) {
        if (GameContainer.DEFAULT_ID.equals(profile.getContainerId())) {
            return globalGlibcFromProfile(profile);
        }
        RuntimeTranslator translator = GameContainerProfileResolver.resolveTranslator(
            profile.getWinePackage(), paths);
        return new GameContainer(profile.getContainerId(), "Independent container",
            profile.getRuntimeBackendType(), profile.getRootfsPackage(), translator,
            profile.getWinePackage(), profile.getGraphicsDriver(), profile.getDxWrapper(),
            profile.getAudioDriver(), profile.getResolution(), profile.getBox64Preset(),
            containerEnvironment(profile));
    }

    /** The default id is reserved for shared GLIBC infrastructure; prefixes are separated by Wine. */
    public static GameContainer globalGlibcFromProfile(RuntimeProfile profile) {
        RuntimeProfile source = profile.getRuntimeBackendType() ==
            com.termux.ui.wine.domain.GameRuntimeBackendType.GLIBC_TERMUX_BOX
            ? profile : RuntimeProfilePresets.create(profile.getId(),
                RuntimeProfilePreset.RECOMMENDED, WineDevicePlatform.current());
        return new GameContainer(GameContainer.DEFAULT_ID, "Global GLIBC",
            com.termux.ui.wine.domain.GameRuntimeBackendType.GLIBC_TERMUX_BOX, "",
            RuntimeTranslator.BOX64, source.getWinePackage(), source.getGraphicsDriver(),
            source.getDxWrapper(), source.getAudioDriver(), source.getResolution(),
            source.getBox64Preset(), containerEnvironment(source));
    }

    private static Map<String, String> containerEnvironment(RuntimeProfile profile) {
        Map<String, String> environment = new LinkedHashMap<>(profile.getEnvironment());
        environment.remove(WineDllOverrides.KEY);
        return environment;
    }
}
