package com.termux.ui.wine.runtime;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentType;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.runtime.XServerBackendSelection;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** Existing TermuxBox runtime preserved as the default backend. */
public final class GlibcTermuxBoxBackend implements GameRuntimeBackend {

    public static final String TERMUX_GLIBC_ID = "termux-glibc";

    /** Host-managed: installed straight from the Termux glibc packages, so it is not a catalog
     *  component. Only the task record that drives the install needs a descriptor. */
    public static ComponentDescriptor termuxGlibcDescriptor() {
        return new ComponentDescriptor(TERMUX_GLIBC_ID, "runtime", 1,
            "https://github.com/termux/termux-packages", 1L, "", ComponentType.RUNTIME_SUPPORT,
            "Termux glibc", "Termux repository", "Termux glibc runtime installed from packages",
            "Termux GLIBC", false, false, true, "",
            java.util.EnumSet.of(GameRuntimeBackendType.GLIBC_TERMUX_BOX));
    }

    private static final Set<String> BASE_COMPONENTS = new LinkedHashSet<>(Arrays.asList(
        "glibc_scripts_29", "glibc_prefix-apps_3", "glibc_fonts_1"));

    @Override
    public GameRuntimeBackendType getType() {
        return GameRuntimeBackendType.GLIBC_TERMUX_BOX;
    }

    @Override
    public Set<String> requiredComponentIds(RuntimeProfile profile) {
        return requiredComponentIds(profile, null);
    }

    @Override
    public Set<String> requiredComponentIds(RuntimeProfile profile, GameStoragePaths paths) {
        requireProfile(profile);
        VortekRuntime.requireHost(profile, paths);
        CustomComponentSelection.validate(profile, paths);
        com.termux.ui.wine.domain.OpenGLComponents.validateCombination(profile);
        if (paths != null && com.termux.ui.wine.domain.OpenGLComponents.isWineD3d(profile.getDxWrapper()) &&
            GameContainerProfileResolver.resolveTranslator(profile.getWinePackage(), paths) != com.termux.ui.wine.domain.RuntimeTranslator.BOX64)
            throw new IllegalArgumentException("wined3d_requires_box64");
        Set<String> result = new LinkedHashSet<>(BASE_COMPONENTS);
        if (com.termux.ui.wine.domain.ZinkComponents.enabled(profile))
            result.add(com.termux.ui.wine.domain.ZinkComponents.selected(profile));
        if (com.termux.ui.wine.domain.OpenGLComponents.usesVirgl(profile.getGraphicsDriver())) {
            String host = com.termux.ui.wine.domain.OpenGLComponents.host(profile);
            if (!host.isEmpty()) result.add(host);
        }
        String box64 = NativeBox64Versions.selectedId(profile.getEnvironment().get("GAMES_CUSTOM_BOX64_ID"));
        if (NativeBox64Versions.isBuiltIn(box64)) result.add(box64);
        if (!profile.getGraphicsDriver().startsWith("custom-")) {
            result.add(graphicsComponent(profile.getGraphicsDriver()));
        }
        if (!profile.getDxWrapper().startsWith("custom-") && !"wined3d".equals(profile.getDxWrapper())) {
            result.add(dxComponent(profile.getDxWrapper()));
        }
        // A "custom-wine-*" package is installed by install_custom_glibc_wine_component.sh
        // straight into $TERMUX_GLIBC_DIR (see GameRuntimeOptionsView's "+ Add custom Wine
        // build..." row) and tracked in the separate CustomRuntimeComponent registry, not the
        // bundled catalog -- adding it here would make launch preflight demand a catalog download
        // that will never exist (mirrors RootfsProotBackend's own "custom-wine-" exclusion).
        if (!profile.getWinePackage().startsWith("custom-wine-")) {
            result.add(profile.getWinePackage());
        }
        result.addAll(profile.getComponentVersions().keySet());
        return result;
    }

    @Override
    public Set<String> requiredHostCapabilityIds(RuntimeProfile profile) {
        return requiredHostCapabilityIds(profile, null);
    }

    @Override
    public Set<String> requiredHostCapabilityIds(RuntimeProfile profile, GameStoragePaths paths) {
        requireProfile(profile);
        VortekRuntime.requireHost(profile, paths);
        return new LinkedHashSet<>(Arrays.asList(
            XServerBackendSelection.hostCapabilityId(paths), TERMUX_GLIBC_ID));
    }

    @Override
    public File resolvePrefix(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        requireProfile(profile);
        return paths.getNativePrefixDirectory(profile.getContainerId(), profile.getWinePackage()).getCanonicalFile();
    }

    @Override
    public String resolveRuntimeRoot(GameStoragePaths paths, ComponentStoragePaths componentPaths,
                                     RuntimeProfile profile) {
        requireProfile(profile);
        return "";
    }

    @Override
    public String getLauncherAssetPath() { return "local-games/start_local_game.sh"; }

    @Override
    public String getLauncherFileName() { return "start_local_game.sh"; }

    private void requireProfile(RuntimeProfile profile) {
        if (profile == null || profile.getRuntimeBackendType() != getType()) {
            throw new IllegalArgumentException("runtime_backend_profile_mismatch");
        }
    }

    private static String graphicsComponent(String selection) {
        if (com.termux.ui.wine.domain.OpenGLComponents.isClient(selection)) return selection;
        if ("virgl".equals(selection) || "virgl-mesa".equals(selection)) return "virgl-mesa";
        if (isNativeTurnip(selection) || com.termux.ui.wine.domain.VortekComponents.uses(selection)) return selection;
        throw new IllegalArgumentException("renderer_unsupported:" + selection);
    }

    private static String dxComponent(String selection) {
        if ("wined3d".equals(selection)) return "wined3d";
        if (com.termux.ui.wine.domain.OpenGLComponents.isWineD3d(selection)) return selection;
        if (isNativeDx(selection)) return selection;
        throw new IllegalArgumentException("dxWrapper:" + selection);
    }

    public static boolean isNativeTurnip(String value) {
        return NativeTurnipVersions.contains(value);
    }

    public static boolean isNativeDx(String value) {
        return com.termux.ui.wine.domain.SharedDxvkComponents.isBuiltIn(value) || Arrays.asList("native-dxvk-0.96", "native-dxvk-1.6.1", "native-dxvk-async-1.10.3",
            "native-dxvk-async-2.0", "native-dxvk-dev", "native-dxvk-gplasync-2.2",
            "native-dxvk-gplasync-2.3", "native-vkd3d").contains(value);
    }
}
