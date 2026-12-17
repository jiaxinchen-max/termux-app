package com.termux.ui.wine.api;

import android.content.Context;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.service.LaunchScriptInstaller;
import com.termux.ui.service.RuntimeInstallationGate;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.LaunchTask;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.recovery.GameAssetMutationLock;
import com.termux.ui.wine.runtime.GameContainerProfileResolver;
import com.termux.ui.wine.data.FileGameContainerRepository;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Explicit short maintenance, serialized with launch/configuration/installation admission. */
public final class WineFontRepair {
    private WineFontRepair() { }

    public static void repair(Context context, String gameId) throws IOException {
        Context app = context.getApplicationContext();
        GameAssetMutationLock.call(() -> {
            GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
            try { RuntimeInstallationGate.requireResetSlot(app.getFilesDir(), "font-repair"); }
            catch (Exception error) { throw new IOException("font_runtime_busy", error); }
            // Terminal task state alone does not prove wineserver exited. The Python worker
            // also reserves Native session/bootstrap locks and checks live same-UID processes.
            for (LaunchTask task : new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).list()) {
                if (!task.getState().isTerminal()) throw new IOException("font_stop_wine_first");
            }
            RuntimeProfile profile = new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(gameId)
                .orElseThrow(() -> new IOException("runtime_profile_missing"));
            com.termux.ui.wine.domain.GameContainer container = new FileGameContainerRepository(paths.getContainersDirectory())
                .find(profile.getContainerId()).orElse(null);
            if (container == null && "default".equals(profile.getContainerId()))
                container = com.termux.ui.wine.runtime.GameContainerFactory.globalGlibcFromProfile(profile);
            if (container == null) throw new IOException("bound_container_missing");
            profile = new GameContainerProfileResolver().resolve(profile, container, paths);
            if (profile.getRuntimeBackendType() != GameRuntimeBackendType.GLIBC_TERMUX_BOX)
                throw new IOException("font_native_only");
            new LaunchScriptInstaller(app, paths).installWineFontRepair();
            File runtime = paths.getRuntimeDirectory();
            File termux = paths.getTermuxPrefixDirectory();
            File prefix = paths.getNativePrefixDirectory(profile.getContainerId(), profile.getWinePackage());
            ProcessBuilder builder = new ProcessBuilder(new File(termux, "bin/python").getPath(),
                new File(runtime, "repair_wine_fonts.py").getPath(), "--prefix", prefix.getPath(),
                "--shared-fonts", new File(termux, "glibc/share/fonts").getPath(),
                "--run-directory", new File(termux, "glibc/termux-box/run").getPath());
            builder.environment().remove("LD_PRELOAD");
            builder.environment().put("PYTHONDONTWRITEBYTECODE", "1");
            builder.environment().put("PREFIX", termux.getPath());
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try {
                process.getOutputStream().close();
                if (!process.waitFor(60, TimeUnit.SECONDS)) throw new IOException("font_repair_timeout");
                byte[] bytes = new byte[2048];
                int count = process.getInputStream().read(bytes);
                if (process.exitValue() != 0) {
                    String message = count < 0 ? "" : new String(bytes, 0, count, java.nio.charset.StandardCharsets.UTF_8).trim();
                    throw new IOException(message.matches("font_[a-z_]{1,64}") ? message : "font_repair_failed");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("font_repair_interrupted", error);
            } finally {
                // Give SIGTERM's rollback handler time to finish even if the UI worker
                // was interrupted (for example, its Activity was recreated).
                boolean interrupted = Thread.interrupted();
                process.destroy();
                try {
                    if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly();
                } catch (InterruptedException error) { process.destroyForcibly(); interrupted = true; }
                finally { if (interrupted) Thread.currentThread().interrupt(); }
            }
            return null;
        });
    }
}
