package com.termux.ui.wine.runtime;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.ProotBindingStore;
import com.termux.ui.wine.domain.ProotBindingSnapshot;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.GameRuntimeBackendType;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Properties;

/** Read-only admission for the new layout. Preparation is the only publisher of these records. */
public final class ProotPreparedRuntime {
    public static ProotBindingStore configurations(GameStoragePaths paths) {
        return new ProotBindingStore(new File(paths.getRuntimeDirectory(), "proot-bindings/configurations"));
    }

    public static boolean usesExternalLayout(File rootfs) throws IOException {
        Properties manifest = manifest(rootfs);
        if (!"3".equals(manifest.getProperty("schemaVersion"))) return false;
        if (!"external-components-v1".equals(manifest.getProperty("layout"))) {
            throw new IOException("rootfs_runtime_layout_unsupported");
        }
        requireUbuntuBase(rootfs);
        return true;
    }

    public static ProotBindingSnapshot require(GameStoragePaths paths, RuntimeProfile profile)
        throws IOException {
        requireUbuntuBase(paths.getSharedRootfsDirectory());
        Properties manifest = manifest(paths.getSharedRootfsDirectory());
        if (!"3".equals(manifest.getProperty("schemaVersion")) ||
            !"external-components-v1".equals(manifest.getProperty("layout"))) {
            throw new IOException("rootfs_runtime_layout_unsupported");
        }
        ProotBindingSnapshot snapshot = configurations(paths).read(profile.getContainerId());
        String box64 = profile.getEnvironment().getOrDefault("GAMES_CUSTOM_BOX64_ID", "");
        if (!profile.getWinePackage().equals(snapshot.getWinePackage()) ||
            !profile.getDxWrapper().equals(snapshot.getDxWrapper()) ||
            !box64.equals(snapshot.getBox64ComponentId()) ||
            GameContainerProfileResolver.resolveTranslator(profile.getWinePackage(), paths) != snapshot.getTranslator()) {
            throw new IOException("rootfs_configuration_prepare_required");
        }
        String selectedClient = null;
        String selectedTurnip = null;
        String selectedVortek = null;
        String selectedZink = com.termux.ui.wine.domain.ZinkComponents.DISABLED;
        for (com.termux.ui.wine.domain.ProotComponentBinding binding : snapshot.getBindings()) {
            if (binding.getRole() == com.termux.ui.wine.domain.ProotComponentBinding.Role.VORTEK) selectedVortek = binding.getComponentId();
            if (binding.getRole() == com.termux.ui.wine.domain.ProotComponentBinding.Role.TURNIP) selectedTurnip = binding.getComponentId();
            if (binding.getRole() == com.termux.ui.wine.domain.ProotComponentBinding.Role.VIRGL_CLIENT) selectedClient = binding.getComponentId();
            if (binding.getRole() == com.termux.ui.wine.domain.ProotComponentBinding.Role.ZINK) selectedZink = binding.getComponentId();
        }
        if (!com.termux.ui.wine.domain.ZinkComponents.selected(profile).equals(selectedZink))
            throw new IOException("rootfs_configuration_prepare_required");
        if (com.termux.ui.wine.domain.OpenGLComponents.isClient(profile.getGraphicsDriver())
                ? !profile.getGraphicsDriver().equals(selectedClient) : selectedClient != null)
            throw new IOException("rootfs_configuration_prepare_required");
        if (com.termux.ui.wine.domain.TurnipComponents.uses(profile.getGraphicsDriver())
                ? !profile.getGraphicsDriver().equals(selectedTurnip) : selectedTurnip != null)
            throw new IOException("rootfs_configuration_prepare_required");
        if (com.termux.ui.wine.domain.VortekComponents.uses(profile.getGraphicsDriver())
                ? !profile.getGraphicsDriver().equals(selectedVortek) : selectedVortek != null)
            throw new IOException("rootfs_configuration_prepare_required");
        File preparation = new File(paths.getContainerPrefixDirectory(profile.getContainerId(),
            GameRuntimeBackendType.ROOTFS_PROOT), ".games-runtime/preparation-recipe");
        if (!preparation.getCanonicalFile().equals(new File(preparation.getParentFile().getCanonicalFile(),
                preparation.getName())) || !preparation.isFile() || preparation.length() > 65) {
            throw new IOException("rootfs_configuration_prepare_required");
        }
        String receipt = new String(java.nio.file.Files.readAllBytes(preparation.toPath()),
            java.nio.charset.StandardCharsets.US_ASCII).trim();
        if (!snapshot.getRecipeSha256().equals(receipt)) {
            throw new IOException("rootfs_configuration_prepare_required");
        }
        new ProotBindingResolver(new ComponentStoragePaths(paths.getTermuxPrefixDirectory().getParentFile()).getInstallDirectory())
            .validate(snapshot.getBindings(), snapshot.getTranslator());
        return snapshot;
    }

    static void requireUbuntuBase(File rootfs) throws IOException {
        Properties value = manifest(rootfs);
        if (!"ubuntu:resolute".equals(value.getProperty("baseImage")) ||
            !Integer.toString(RootfsSetupRecipe.DEFAULT_VERSION).equals(value.getProperty("recipeVersion"))) {
            throw new IOException("rootfs_ubuntu_setup_required");
        }
    }

    private static Properties manifest(File rootfs) throws IOException {
        Properties value = new Properties();
        File file = new File(rootfs, "etc/wine-runtime.properties");
        if (!file.isFile()) return value;
        try (FileInputStream input = new FileInputStream(file)) { value.load(input); }
        return value;
    }
    private ProotPreparedRuntime() {}
}
