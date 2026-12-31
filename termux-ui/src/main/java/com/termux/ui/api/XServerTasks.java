package com.termux.ui.api;

import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.terminal.TerminalSession;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.runtime.XServerBackendSelection;
import com.termux.ui.runtime.XServerPackageManifest;
import com.termux.ui.service.LaunchScriptInstaller;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Command surface for choosing and installing the X server that game launches use. The legacy
 * in-process X server and the independent Xlorie package are both always available to the launch
 * scripts; this only records the choice and installs the Xlorie packages on demand.
 */
public final class XServerTasks {

    private static final String MANIFEST_ASSET = "local-games/x-server-packages.txt";
    public static final String LIBXSERVER_RELEASE = "libxserver-21.1.16-r13";
    private static final String BASE_URL =
        "https://github.com/jiaxinchen-max/xserver/releases/download/" + LIBXSERVER_RELEASE;

    private final Context context;
    private final GameStoragePaths paths;

    public XServerTasks(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.paths = new GameStoragePaths(this.context.getFilesDir());
    }

    @NonNull public XServerBackendType selected() { return XServerBackendSelection.read(paths); }

    public void select(@NonNull XServerBackendType type) throws IOException {
        XServerBackendSelection.write(paths, type);
    }

    /** Whether packages for this device's ABI are published; the legacy server always is. */
    public boolean isSupported(@NonNull XServerBackendType type) {
        if (type == XServerBackendType.LEGACY_IN_PROCESS) return true;
        try {
            return loadManifest().isSupported(primaryAbi());
        } catch (IOException error) {
            return false;
        }
    }

    /** Whether the selected implementation's executable is present in the Termux prefix. */
    public boolean isInstalled(@NonNull XServerBackendType type) {
        File bin = new File(context.getFilesDir(), "usr/bin");
        File executable = new File(bin, type == XServerBackendType.LIBXSERVER_EXTERNAL
            ? "Xlorie" : "termux-x11");
        if (!executable.isFile() || !executable.canExecute() || executable.length() == 0) return false;
        if (type == XServerBackendType.LIBXSERVER_EXTERNAL)
            return com.termux.ui.runtime.LibxserverContract.isReady(new File(context.getFilesDir(), "usr"));
        File loader = new File(context.getFilesDir(), "usr/libexec/termux-x11/loader.apk");
        return loader.isFile() && loader.length() > 0;
    }

    /** Runs the Xlorie package installer in a visible Termux terminal; returns the task id. */
    @NonNull
    public String installLibxserver() throws LaunchHostException {
        if (!isSupported(XServerBackendType.LIBXSERVER_EXTERNAL)) {
            throw new LaunchHostException("x_server_abi_unsupported", false, null);
        }
        String taskId = "libxserver-install-" + System.currentTimeMillis();
        try {
            LocalGames.requireHost(context).startTermuxPackageInstall(
                stageLibxserverInstaller(taskId, paths.getRuntimeDirectory()));
        } catch (IOException | RuntimeException error) {
            throw new LaunchHostException("x_server_prepare_failed", true, error);
        }
        return taskId;
    }

    /** Stages the pinned installer so either the terminal or an IDE task can supervise it. */
    @NonNull
    public RuntimeSetupRequest stageLibxserverInstaller(String taskId, File directory) throws IOException {
        String arch = XServerPackageManifest.termuxArchFor(primaryAbi());
        if (arch == null || !isSupported(XServerBackendType.LIBXSERVER_EXTERNAL)) {
            throw new IOException("No Xlorie package is published for " + primaryAbi() + ".");
        }
        File script = new LaunchScriptInstaller(context, paths).installLibxserverInstaller(directory);
        File spec = new File(directory, "x-server-install.spec");
        String content = "XSERVER_ARCH=" + arch + "\n"
            + "XSERVER_BASE_URL=" + BASE_URL + "\n"
            + "XSERVER_MANIFEST=" + quote(new File(directory, "x-server-packages.txt")) + "\n"
            + "XSERVER_LOG_FILE=" + quote(new File(directory, "x-server-install.log")) + "\n";
        File temporary = File.createTempFile("x-server-install-", ".tmp", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(content.getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            if (!temporary.renameTo(spec)) throw new IOException("x_server_spec_publish_failed");
        } finally {
            temporary.delete();
        }
        return new RuntimeSetupRequest(taskId, script.getPath(), spec.getPath(), directory.getPath());
    }

    private static String quote(File path) {
        return "'" + path.getPath().replace("'", "'\\''") + "'";
    }

    @Nullable
    public TerminalSession installTerminal(@NonNull String taskId) {
        return LocalGames.requireHost(context).getRuntimeSetupTerminal(taskId);
    }

    private XServerPackageManifest loadManifest() throws IOException {
        try (InputStream input = context.getAssets().open(MANIFEST_ASSET)) {
            return XServerPackageManifest.parse(input);
        }
    }

    private static String primaryAbi() {
        return Build.SUPPORTED_ABIS.length == 0 ? "" : Build.SUPPORTED_ABIS[0];
    }
}
