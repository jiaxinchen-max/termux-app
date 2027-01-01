package com.termux.app;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.termux.ui.api.LocalGames;
import com.termux.ui.data.FrontStorage;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.activity.GameLaunchActivity;
import com.termux.ui.wine.artwork.WineWallpaperStore;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.OpenGLComponents;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.runtime.GameContainerFactory;
import com.termux.ui.wine.runtime.RuntimeEditingStop;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WineWallpaperDeviceTest {
    @Test(timeout = 240000)
    public void importedImageIsPaintedByAnIsolatedNativeWineDesktop() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        GameStoragePaths paths = new GameStoragePaths(context.getFilesDir());
        FileGameRepository games = new FileGameRepository(paths.getLibraryDirectory());
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        FileGameContainerRepository containers = new FileGameContainerRepository(paths.getContainersDirectory());
        FileLaunchTaskRepository launches = new FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        String id = "wallpaper-test-" + UUID.randomUUID();
        File root = Files.createTempDirectory(context.getFilesDir().toPath(), id).toFile();
        int left = Color.rgb(13, 199, 162), right = Color.rgb(231, 51, 138);
        File asset = null;
        try {
            File png = new File(root, "wallpaper.png");
            Bitmap fixture = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
            fixture.eraseColor(left);
            for (int y = 0; y < 360; y++)
                for (int x = 320; x < 640; x++) fixture.setPixel(x, y, right);
            fixture.setPixel(0, 0, id.hashCode() | 0xff000000);
            try (FileOutputStream out = new FileOutputStream(png)) {
                assertTrue(fixture.compress(Bitmap.CompressFormat.PNG, 100, out));
            } finally {
                fixture.recycle();
            }
            String value = WineWallpaperStore.importImage(context, Uri.fromFile(png), "960x540");
            String digest = value.substring(value.indexOf(':') + 1);
            asset = new File(FrontStorage.root(context.getFilesDir()), "wine-wallpapers/" + digest + ".bmp");
            games.save(new Game(id, "Wallpaper verification", root.toURI().toASCIIString(),
                Game.NATIVE_DESKTOP, ".", Collections.emptyList(), "", 0));
            RuntimeProfile preset = RuntimeProfilePresets.create(id, RuntimeProfilePreset.COMPATIBILITY);
            Map<String, String> environment = new HashMap<>(preset.getEnvironment());
            environment.put(WineWallpaperStore.OPTION, value);
            environment.put(OpenGLComponents.HOST_KEY, OpenGLComponents.DEFAULT_HOST);
            RuntimeProfile profile = new RuntimeProfile(id, preset.getWinePackage(), preset.getGraphicsDriver(),
                preset.getDxWrapper(), preset.getAudioDriver(), "960x540", preset.getBox64Preset(),
                environment, preset.getInputProfileId(), preset.getComponentVersions()).withContainerId(id);
            profiles.save(profile);
            containers.save(GameContainerFactory.fromProfile(profile, paths));
            try (ActivityScenario<GameLaunchActivity> ignored =
                     ActivityScenario.launch(LocalGames.createGameDesktopLaunchIntent(context, id))) {
                long deadline = SystemClock.uptimeMillis() + 165000;
                while (SystemClock.uptimeMillis() < deadline) {
                    for (com.termux.ui.wine.domain.LaunchTask task : launches.list()) {
                        if (id.equals(task.getGameId()) && task.getState().isTerminal())
                            fail("Wallpaper desktop terminated: " + task.getState() + " " + task.getErrorCode());
                    }
                    Bitmap screen = instrumentation.getUiAutomation().takeScreenshot();
                    if (screen != null) {
                        boolean painted = containsColor(screen, left) && containsColor(screen, right);
                        screen.recycle();
                        if (painted) return;
                    }
                    SystemClock.sleep(500);
                }
                fail("Wine desktop did not paint the imported test colors");
            }
        } finally {
            RuntimeEditingStop.game(context.getFilesDir(), LocalGames.requireHost(context), id);
            profiles.delete(id);
            games.delete(id);
            containers.delete(id);
            IdeAgentMemoryDeviceTest.remove(paths.getContainerDirectory(id).toPath());
            IdeAgentMemoryDeviceTest.remove(root.toPath());
            if (asset != null) Files.deleteIfExists(asset.toPath());
        }
    }

    private static boolean containsColor(Bitmap image, int expected) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y += 8) {
            for (int x = 0; x < image.getWidth(); x += 8) {
                int color = image.getPixel(x, y);
                if (Math.abs(Color.red(color) - Color.red(expected)) <= 8 &&
                    Math.abs(Color.green(color) - Color.green(expected)) <= 8 &&
                    Math.abs(Color.blue(color) - Color.blue(expected)) <= 8 && ++count >= 50) return true;
            }
        }
        return false;
    }
}
