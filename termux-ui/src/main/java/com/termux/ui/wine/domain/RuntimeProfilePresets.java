package com.termux.ui.wine.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deterministic game-level baselines; CUSTOM intentionally preserves the input. */
public final class RuntimeProfilePresets {

    public static final String NATIVE_DEFAULT_WINE = com.termux.ui.wine.runtime.NativeWineVersions.DEFAULT_ID;

    public static final String NATIVE_DEFAULT_GRAPHICS = com.termux.ui.wine.runtime.NativeTurnipVersions.MESA_27;
    public static final String NATIVE_DEFAULT_DX = "shared-dxvk-gplasync-2.7.1-1";
    public static final String DEFAULT_CONTROLLER_DLL_LOAD_ORDER = "native,builtin";

    private RuntimeProfilePresets() {}

    public static RuntimeProfile create(String gameId, RuntimeProfilePreset preset) {
        // Deterministic reference preset for explicit callers; device creation sites pass
        // their detected platform to the overload below.
        return create(gameId, preset, com.termux.ui.wine.runtime.WineDevicePlatform.QUALCOMM);
    }

    public static RuntimeProfile create(String gameId, RuntimeProfilePreset preset,
                                        com.termux.ui.wine.runtime.WineDevicePlatform platform) {
        java.util.Objects.requireNonNull(platform, "platform");
        if (preset == null || preset == RuntimeProfilePreset.CUSTOM) {
            throw new IllegalArgumentException("CUSTOM requires an existing profile");
        }
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("MESA_SHADER_CACHE_DISABLE", "false");
        environment.put("WINEESYNC", "1");
        environment.put("GAMES_DLL_DINPUT", DEFAULT_CONTROLLER_DLL_LOAD_ORDER);
        environment.put("GAMES_DLL_XINPUT", DEFAULT_CONTROLLER_DLL_LOAD_ORDER);
        switch (preset) {
            case RECOMMENDED:
                environment.put("ZINK_DESCRIPTORS", "lazy");
            case STABLE:
                String graphics = NATIVE_DEFAULT_GRAPHICS, dx = NATIVE_DEFAULT_DX;
                if (platform == com.termux.ui.wine.runtime.WineDevicePlatform.MALI) {
                    graphics = VortekComponents.ID;
                    dx = "shared-dxvk-verteck-1.10.3";
                } else if (platform == com.termux.ui.wine.runtime.WineDevicePlatform.OTHER) {
                    graphics = OpenGLComponents.CLIENTS.get(0);
                    dx = "wined3d";
                    environment.remove("ZINK_DESCRIPTORS");
                    environment.put(OpenGLComponents.HOST_KEY, OpenGLComponents.DEFAULT_HOST);
                }
                if (platform != com.termux.ui.wine.runtime.WineDevicePlatform.OTHER)
                    environment.put(ZinkComponents.KEY, ZinkComponents.defaultForDriver(graphics));
                return profile(gameId, NATIVE_DEFAULT_WINE, graphics, dx,
                    "alsa", "1280x720", "INTERMEDIATE", environment, "xinput");
            case COMPATIBILITY:
                environment.put("MESA_GL_VERSION_OVERRIDE", "4.5");
                return profile(gameId, NATIVE_DEFAULT_WINE, "virgl",
                    "wined3d", "alsa", "1024x768", "STABILITY",
                    environment, "xinput");
            default:
                throw new IllegalArgumentException("Unsupported preset: " + preset);
        }
    }

    public static RuntimeProfile apply(RuntimeProfile current, RuntimeProfilePreset preset) {
        if (current == null || preset == null) {
            throw new IllegalArgumentException("current and preset must not be null");
        }
        return preset == RuntimeProfilePreset.CUSTOM ? current : create(current.getId(), preset);
    }

    private static RuntimeProfile profile(String id, String wine, String graphics,
                                          String dx, String audio, String resolution,
                                          String box64, Map<String, String> environment,
                                          String input) {
        return new RuntimeProfile(id, wine, graphics, dx, audio, resolution, box64,
            environment, input, Collections.emptyMap());
    }
}
