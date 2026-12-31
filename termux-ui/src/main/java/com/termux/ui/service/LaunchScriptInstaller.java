package com.termux.ui.service;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.runtime.GameRuntimeBackend;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;
import com.termux.ui.wine.runtime.RootfsProotBackend;
import com.termux.ui.wine.service.RootfsBackupForegroundService;
import com.termux.ui.wine.service.RootfsSetupForegroundService;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Atomically deploys versioned module scripts into private executable storage. */
public final class LaunchScriptInstaller {

    private static final String BOOTSTRAP_ASSET = "bootstrap_termux_box.sh";
    /** Wine side of the controller shared by both launchers, with its payload (packaged by termux-x11):
     *  the patched xinput/dinput DLL archive and wine-bridge.exe -- see controller_runtime.sh. */
    private static final String CONTROLLER_SCRIPT_ASSET = "local-games/controller_runtime.sh";
    /** The source file is wine.tar.gz; aapt2 inflates .gz assets and drops the suffix, so the packaged name is wine.tar. */
    private static final String CONTROLLER_DLL_ARCHIVE_ASSET = "wine.tar";
    private static final String WINE_BRIDGE_ASSET = "wine-bridge.exe";
    private static final String PREFIX_SETUP_ASSET = "local-games/setup_glibc_prefix.sh";
    /** Fonts + locale initialisation shared by bootstrap_termux_box.sh (setup time) and the launcher. */
    private static final String PREFIX_EXTRAS_ASSET = "local-games/glibc_prefix_extras.sh";
    private static final String TERMUX_GLIBC_INSTALL_ASSET =
        "local-games/install_termux_glibc_runtime.sh";
    private static final String TERMUX_GLIBC_RESET_ASSET =
        "local-games/reset_termux_glibc_runtime.sh";
    private static final String TERMUX_BOX_GAME_ASSET =
        "local-games/start_termux_box_game.sh";
    private static final String ROOTFS_PREFIX_WARMUP_ASSET =
        "local-games/rootfs_prefix_warmup.sh";
    private static final String ROOTFS_SCRIPT_COMMON_ASSET =
        "local-games/rootfs_script_common.sh";
    private static final String ROOTFS_BACKUP_RESTORE_ASSET =
        "local-games/backup_restore_rootfs.sh";
    private static final String CUSTOM_COMPONENT_INSTALL_ASSET =
        "local-games/install_custom_rootfs_component.sh";
    private static final String CUSTOM_GLIBC_WINE_INSTALL_ASSET =
        "local-games/install_custom_glibc_wine_component.sh";
    private static final String[] X_SERVER_ASSETS = {
        "x_server_common.sh", "x_server_legacy.sh", "x_server_libxserver.sh",
        "x_server_dimensions.py"};
    private static final String LIBXSERVER_INSTALL_ASSET = "local-games/libxserver_install.sh";
    private static final String X_SERVER_MANIFEST_ASSET = "local-games/x-server-packages.txt";
    private static final String DESKTOP_COMMON_ASSET = "local-games/desktop_common.sh";
    private static final String DESKTOP_RENDERING_ASSET = "local-games/desktop_rendering.sh";
    private static final String DESKTOP_INSTALL_ASSET = "local-games/desktop_install.sh";
    private static final String DESKTOP_START_ASSET = "local-games/desktop_start.sh";
    private static final String DESKTOP_STOP_ASSET = "local-games/desktop_stop.sh";
    private static final String DESKTOP_REMOVE_ASSET = "local-games/desktop_remove.sh";
    /** App-managed container session with explicit renderer and private D-Bus services. */
    private static final String DESKTOP_CONTAINER_SESSION_ASSET =
        "local-games/desktop_container_session.sh";
    private static final String DESKTOP_CONTAINER_PLASMA_APT_ASSET =
        "local-games/desktop_container_plasma_apt.sh";
    private static final String[] DESKTOP_CONTAINER_SETUP_ASSETS = {
        "desktop_container_statx_setup.sh", "desktop_container_run_config.sh", "desktop_container_statx_aarch64.bin",
        "desktop_container_user.sh", "desktop_container_polkit_agent.py", "desktop_container_apt_sources.sh", "desktop_container_discover_catalog.sh"};
    private static final String[] DESKTOP_SESSION_ASSETS = {
        "desktop_audio_service.py", "desktop_plasma_session.py", "desktop_initialize.py", "desktop_software_center.py", "desktop_container_software_services.py", "desktop_hyprland.py", "desktop_hyprland_guest.py", "desktop_install_eww.py", "hyprland-eww-Cargo.lock", "desktop_hyprland_gpu.py", "desktop_hyprland_shell.py", "desktop_hyprland_theme.py", "desktop_hyprland_components.py", "hyprland-components.json", "hyprland-components.sh", "desktop_hyprland_action.sh", "desktop_gnome_launch.py", "desktop_ubuntu_gnome.py", "desktop_native_ubuntu.py", "desktop_xfce_session.py", "desktop_usb_storage.py", "desktop_install_glycin.py", "desktop_install_gio.py", "desktop_install_mesa.py", "desktop_renderer_setup.py"};

    private final Context context;
    private final File runtimeDirectory;

    public LaunchScriptInstaller(Context context, GameStoragePaths paths) {
        this.context = context.getApplicationContext();
        this.runtimeDirectory = paths.getRuntimeDirectory();
    }

    public File install() throws IOException {
        return install(new GlibcTermuxBoxBackend());
    }

    public File install(GameRuntimeBackend backend) throws IOException {
        if (backend == null) throw new IllegalArgumentException("runtime_backend_required");
        File launcher = new File(runtimeDirectory, backend.getLauncherFileName());
        installAsset("local-games/wine_dll_overrides.sh", new File(runtimeDirectory, "wine_dll_overrides.sh"));
        installAsset(backend.getLauncherAssetPath(), launcher);
        installAsset("local-games/virgl_socket_owner.py", new File(runtimeDirectory, "virgl_socket_owner.py"));
        installZinkRuntime();
        installAsset("local-games/wine_shared_storage.sh",
            new File(runtimeDirectory, "wine_shared_storage.sh"));
        if (backend instanceof GlibcTermuxBoxBackend) {
            installAsset(TERMUX_BOX_GAME_ASSET,
                new File(runtimeDirectory, "start_termux_box_game.sh"));
            installAsset(BOOTSTRAP_ASSET, new File(runtimeDirectory, "bootstrap_termux_box.sh"));
            installAsset(PREFIX_SETUP_ASSET,
                new File(runtimeDirectory, "setup_glibc_prefix.sh"));
            installAsset(PREFIX_EXTRAS_ASSET,
                new File(runtimeDirectory, "glibc_prefix_extras.sh"));
            installAsset("local-games/native_runtime_components.sh",
                new File(runtimeDirectory, "native_runtime_components.sh"));
            installWineFontRepair();
            installAsset("local-games/restore_wine_prefix.py",
                new File(runtimeDirectory, "restore_wine_prefix.py"));
        } else if (backend instanceof RootfsProotBackend) {
            // Co-located with start_rootfs_game.sh itself (same runtimeDirectory), so that
            // script can source it via a path relative to its own install location with no new
            // LaunchSpec field needed. Also (re)installed independently by
            // RootfsSetupForegroundService before every import/config-time warmup run -- see
            // installRootfsPrefixWarmup().
            installRootfsPrefixWarmup();
        }
        installWinePrefixPreparation();
        installXServerScripts();
        return launcher;
    }

    /** Deploys both X server implementations next to the launchers: they source
     *  x_server_common.sh through their own location, and the selection is only a marker value,
     *  so switching never needs a re-deploy. */
    public void installXServerScripts() throws IOException {
        for (String name : X_SERVER_ASSETS) {
            installAsset("local-games/" + name, new File(runtimeDirectory, name));
        }
    }

    /** Deploys the Xlorie installer and manifest into the requesting task's directory. */
    public File installLibxserverInstaller(File directory) throws IOException {
        installAsset(X_SERVER_MANIFEST_ASSET, new File(directory, "x-server-packages.txt"));
        File script = new File(directory, "libxserver_install.sh");
        installAsset(LIBXSERVER_INSTALL_ASSET, script);
        return script;
    }

    /** Stages the same bundled bridge used by the Termux terminal. */
    public File installX11BridgeInstaller(File directory) throws IOException {
        String deb = "termux-x11-nightly-1.04.10-0-all.deb";
        installAsset(deb, new File(directory, deb));
        File script = new File(directory, "install");
        installAsset("install", script);
        return script;
    }

    /** Prefix settings and controller assets used by both preparation services and launchers. */
    public void installWinePrefixPreparation() throws IOException {
        installControllerRuntime();
        for (String name : new String[]{"wine_prepared_options.py", "wine_prefix_preparation.sh",
                 "proot_prefix_resources.sh", "opengl_runtime.sh"}) {
            installAsset("local-games/" + name, new File(runtimeDirectory, name));
        }
    }

    /** Deploys controller_runtime.sh and its payload next to the launcher; both launchers source the script and
     *  release the payload into the game's Wine prefix before starting the game. */
    private void installControllerRuntime() throws IOException {
        installAsset(CONTROLLER_SCRIPT_ASSET, new File(runtimeDirectory, "controller_runtime.sh"));
        installAsset(CONTROLLER_DLL_ARCHIVE_ASSET, new File(runtimeDirectory, "controller_wine.tar"));
        installAsset(WINE_BRIDGE_ASSET, new File(runtimeDirectory, "wine-bridge.exe"));
    }

    /** Deploys the shell functions shared between start_rootfs_game.sh (launch-time fallback)
     *  and setup_rootfs_runtime.sh (import/config-time warmup) for initializing a RootFS
     *  container's Wine prefix -- see rootfs_prefix_warmup.sh. */
    public File installRootfsPrefixWarmup() throws IOException {
        installProotComponentBindings();
        installAsset("local-games/virgl_glxinfo_aarch64.bin",
            new File(runtimeDirectory, "opengl-tools/glxinfo"));
        File script = new File(runtimeDirectory, "rootfs_prefix_warmup.sh");
        installAsset(ROOTFS_PREFIX_WARMUP_ASSET, script);
        return script;
    }

    /** Deploys progress()/run_logged()/run_logged_watchdog() -- shared between
     *  setup_rootfs_runtime.sh (which finds it via a path derived from its own spec's
     *  prefixWarmupScript field) and backup_restore_rootfs.sh (which finds it via a plain
     *  sibling-path lookup, since both live in this same runtimeDirectory). See
     *  rootfs_script_common.sh. */
    public File installRootfsScriptCommon() throws IOException {
        installProotComponentBindings();
        File script = new File(runtimeDirectory, "rootfs_script_common.sh");
        installAsset(ROOTFS_SCRIPT_COMMON_ASSET, script);
        return script;
    }

    private void installProotComponentBindings() throws IOException {
        installZinkRuntime();
        installAsset("local-games/proot_turnip_runtime.sh", new File(runtimeDirectory, "proot_turnip_runtime.sh"));
        installAsset("local-games/proot_dxvk_runtime.sh", new File(runtimeDirectory, "proot_dxvk_runtime.sh"));
        installAsset("local-games/proot_component_bindings.sh",
            new File(runtimeDirectory, "proot_component_bindings.sh"));
    }

    private void installZinkRuntime() throws IOException {
        installAsset("local-games/zink_runtime.sh", new File(runtimeDirectory, "zink_runtime.sh"));
        installAsset("local-games/vortek_runtime.sh", new File(runtimeDirectory, "vortek_runtime.sh"));
        installAsset("local-games/virgl_glxinfo_aarch64.bin", new File(runtimeDirectory, "opengl-tools/glxinfo"));
    }

    /** Deploys the trusted terminal script backing the base-environment Backup/Restore feature --
     *  see backup_restore_rootfs.sh. Also (re)installs rootfs_script_common.sh, its sibling
     *  dependency, so RootfsBackupForegroundService never has to orchestrate two separate
     *  installer calls for one task. */
    public File installBackupRestoreRootfs() throws IOException {
        installRootfsScriptCommon();
        // A restore sources it to rebuild the Wine prefix templates a backup did not include.
        installRootfsPrefixWarmup();
        File script = new File(runtimeDirectory, "backup_restore_rootfs.sh");
        installAsset(ROOTFS_BACKUP_RESTORE_ASSET, script);
        return script;
    }

    /** Deploys the trusted terminal script that installs a user-picked local Wine/Box64 build
     *  into the already-published shared RootFS -- see install_custom_rootfs_component.sh. Also
     *  (re)installs rootfs_script_common.sh, same convention as installBackupRestoreRootfs(). */
    public File installCustomComponentScript() throws IOException {
        installRootfsScriptCommon();
        File script = new File(runtimeDirectory, "install_custom_rootfs_component.sh");
        installAsset(CUSTOM_COMPONENT_INSTALL_ASSET, script);
        return script;
    }

    /** Deploys the trusted terminal script that installs a user-picked local Wine build into the
     *  Termux glibc prefix (GLIBC_TERMUX_BOX backend) -- see
     *  install_custom_glibc_wine_component.sh. Also (re)installs rootfs_script_common.sh, the same
     *  shared progress()/run_logged() helper set installCustomComponentScript() depends on -- the
     *  helper itself has nothing RootFS-specific in it despite its filename (see that script's own
     *  header comment). */
    public File installCustomGlibcWineComponentScript() throws IOException {
        installRootfsScriptCommon();
        installAsset("local-games/validate_turnip_component.py",
            new File(runtimeDirectory, "validate_turnip_component.py"));
        File script = new File(runtimeDirectory, "install_custom_glibc_wine_component.sh");
        installAsset(CUSTOM_GLIBC_WINE_INSTALL_ASSET, script);
        return script;
    }

    /** Deploys the desktop (KWin) install/start/stop scripts and their shared helper next to each
     *  other, because each of them sources desktop_common.sh through its own location. */
    public DesktopScripts installDesktopScripts() throws IOException {
        installAsset("local-games/desktop_component_uninstall.sh", new File(runtimeDirectory, "desktop_component_uninstall.sh"));
        installAsset(DESKTOP_COMMON_ASSET, new File(runtimeDirectory, "desktop_common.sh"));
        installAsset(DESKTOP_RENDERING_ASSET, new File(runtimeDirectory, "desktop_rendering.sh"));
        File install = new File(runtimeDirectory, "desktop_install.sh");
        File start = new File(runtimeDirectory, "desktop_start.sh");
        File stop = new File(runtimeDirectory, "desktop_stop.sh");
        File remove = new File(runtimeDirectory, "desktop_remove.sh");
        installAsset(DESKTOP_INSTALL_ASSET, install);
        installAsset(DESKTOP_START_ASSET, start);
        installAsset(DESKTOP_STOP_ASSET, stop);
        installAsset(DESKTOP_REMOVE_ASSET, remove);
        installAsset(DESKTOP_CONTAINER_SESSION_ASSET,
            new File(runtimeDirectory, "desktop_container_session.sh"));
        installAsset(DESKTOP_CONTAINER_PLASMA_APT_ASSET,
            new File(runtimeDirectory, "desktop_container_plasma_apt.sh"));
        for (String name : DESKTOP_CONTAINER_SETUP_ASSETS) {
            installAsset("local-games/" + name, new File(runtimeDirectory, name));
        }
        for (String name : DESKTOP_SESSION_ASSETS) {
            installAsset("local-games/" + name, new File(runtimeDirectory, name));
        }
        for (String obsolete : new String[] {"desktop_container_sysusers_setup.sh", "desktop_container_sysusers.sh"}) {
            File oldAsset = new File(runtimeDirectory, obsolete);
            if (oldAsset.exists() && !oldAsset.delete()) {
                throw new IOException("Cannot remove retired desktop asset: " + oldAsset);
            }
        }
        File fullInstall = new File(runtimeDirectory, "desktop_install_full.sh");
        installText("#!/data/data/com.termux/files/usr/bin/sh\nexec '"
            + install.getPath().replace("'", "'\"'\"'") + "' \"$1\" --operation=install\n", fullInstall);
        return new DesktopScripts(fullInstall, install, start, stop, remove);
    }

    /** The deployed desktop scripts. */
    public static final class DesktopScripts {
        public final File install;
        public final File rawInstall;
        public final File start;
        public final File stop;
        public final File remove;

        DesktopScripts(File install, File rawInstall, File start, File stop, File remove) {
            this.install = install;
            this.rawInstall = rawInstall;
            this.start = start;
            this.stop = stop;
            this.remove = remove;
        }
    }

    /** Deploys the trusted terminal script that installs the official Termux GLIBC packages. */
    public File installTermuxGlibcRuntime() throws IOException {
        installResetTermuxGlibcRuntime();
        File script = new File(runtimeDirectory, "install_termux_glibc_runtime.sh");
        installAsset(TERMUX_GLIBC_INSTALL_ASSET, script);
        installAsset("local-games/prepare_virgl_sensors.py", new File(runtimeDirectory, "prepare_virgl_sensors.py"));
        return script;
    }

    /** Deploys the trusted terminal script that purges the GLIBC runtime back to not-installed. */
    public File installResetTermuxGlibcRuntime() throws IOException {
        File script = new File(runtimeDirectory, "reset_termux_glibc_runtime.sh");
        installAsset(TERMUX_GLIBC_RESET_ASSET, script);
        return script;
    }

    /** Installs only the font helpers; explicit font repair does not republish launchers. */
    public File installWineFontRepair() throws IOException {
        for (String helper : new String[]{"wine_font_registry.py", "repair_wine_fonts.py"}) {
            installAsset("local-games/" + helper, new File(runtimeDirectory, helper));
        }
        return new File(runtimeDirectory, "repair_wine_fonts.py");
    }

    private void installAsset(String asset, File target) throws IOException {
        File directory = target.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("launch_runtime_directory_failed");
        }
        if (assetMatches(asset, target)) return;
        File temporary = File.createTempFile("launch-asset-", ".tmp", directory);
        try (InputStream input = context.getAssets().open(asset);
             FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            output.flush();
            output.getFD().sync();
        } catch (IOException error) {
            temporary.delete();
            throw error;
        }
        chmod(temporary);
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("launch_script_publish_failed");
        }
    }

    private boolean assetMatches(String asset, File target) throws IOException {
        if (!target.isFile() || !target.canExecute() || !target.equals(target.getCanonicalFile())) return false;
        try (InputStream input = context.getAssets().open(asset);
             FileInputStream installed = new FileInputStream(target)) {
            byte[] expected = new byte[16384];
            byte[] actual = new byte[expected.length];
            int count;
            while ((count = input.read(expected)) != -1) {
                int offset = 0;
                while (offset < count) {
                    int received = installed.read(actual, offset, count - offset);
                    if (received < 0) return false;
                    offset += received;
                }
                for (int index = 0; index < count; index++) {
                    if (expected[index] != actual[index]) return false;
                }
            }
            return installed.read() == -1;
        }
    }

    private void installText(String text, File target) throws IOException {
        File temporary = File.createTempFile(target.getName(), ".tmp", runtimeDirectory);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(text.getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            chmod(temporary);
            if (!temporary.renameTo(target)) throw new IOException("launch_script_publish_failed");
        } finally {
            temporary.delete();
        }
    }


    private static void chmod(File file) throws IOException {
        try { Os.chmod(file.getPath(), 0700); }
        catch (ErrnoException error) { throw new IOException("launch_script_chmod_failed", error); }
    }
}
