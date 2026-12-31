package com.termux.ui.wine.activity;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.api.ResolvedGameDirectory;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.runtime.RootfsSetupRecipe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w840dp-h660dp-land")
public class GameControllerMappingEditorTest {
    private Object oldFactory;
    private File root;

    @Before public void installHost() throws Exception {
        oldFactory = field(LocalGames.class, null, "hostFactory");
        root = new File(RuntimeEnvironment.getApplication().getFilesDir(), "controller-test-game");
        assertTrue(root.isDirectory() || root.mkdirs());
        File executable = new File(root, "game.exe");
        assertTrue(executable.isFile() || executable.createNewFile());
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(List<String> paths) {}
            @Override public ResolvedGameDirectory resolveGameDirectory(String uri) {
                return ResolvedGameDirectory.resolved(root.getAbsolutePath());
            }
        });
    }

    @After public void restoreHost() throws Exception {
        Field factory = LocalGames.class.getDeclaredField("hostFactory");
        factory.setAccessible(true);
        factory.set(null, oldFactory);
    }

    @Test public void advancedHasNoControllerSettingsAndPreservesExistingChoices() throws Exception {
        for (String wine : new String[] {"glibc_wine_9.3-vanilla", "glibc_proton_11.0",
                "rootfs_proton_11.0", "rootfs_hangover_11.16"}) {
            Context context = RuntimeEnvironment.getApplication();
            GameStoragePaths paths = new GameStoragePaths(context.getFilesDir());
            String id = "mapping-" + UUID.randomUUID();
            boolean proot = wine.startsWith("rootfs_");
            RuntimeProfile base = RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED);
            Map<String, String> environment = new LinkedHashMap<>(base.getEnvironment());
            environment.put("GAMES_DLL_DINPUT", "native,builtin");
            environment.put("GAMES_DLL_XINPUT", "builtin");
            RuntimeProfile original = new RuntimeProfile(id, wine, base.getGraphicsDriver(), base.getDxWrapper(),
                base.getAudioDriver(), base.getResolution(), base.getBox64Preset(), environment, "xinput:3",
                base.getLaunchExecutionMode(), base.getComponentVersions(), proot
                    ? GameRuntimeBackendType.ROOTFS_PROOT : GameRuntimeBackendType.GLIBC_TERMUX_BOX,
                proot ? RootfsSetupRecipe.DEFAULT_PACKAGE : "", proot ? "mapping-container" : "default", false, true);
            FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
            profiles.save(original);
            new FileGameRepository(paths.getLibraryDirectory()).save(new Game(id, "Controller test",
                Uri.fromFile(root).toString(), "game.exe", ".", Collections.emptyList(), "", 0));
            try (ActivityController<GameDetailActivity> controller = Robolectric.buildActivity(GameDetailActivity.class,
                    new Intent(context, GameDetailActivity.class).putExtra(GameDetailActivity.EXTRA_GAME_ID, id))
                    .create().start().resume().visible()) {
                GameDetailActivity activity = controller.get();
                flush(activity);
                activity.findViewById(R.id.game_detail_runtime_profile).performClick();
                GameRuntimeOptionsView options = (GameRuntimeOptionsView) field(activity.getClass(), activity, "runtimeOptionsView");
                flush(options);
                clickText(options, activity.getString(R.string.local_game_runtime_menu_libraries));
                assertNull("Mapping belongs in the running session, not Function Library",
                    findText(options, activity.getString(R.string.local_game_runtime_gamepad_mapping)));
                assertNull(findText(options, activity.getString(R.string.local_game_runtime_enable_xinput)));
                assertNull(findText(options, activity.getString(R.string.local_game_runtime_enable_dinput)));
                assertNotNull(findText(options, "XInput"));
                View directInputLabel = findText(options, "DirectInput");
                assertNotNull(directInputLabel);
                View directInputRow = (View) directInputLabel.getParent().getParent();
                assertTrue("Hangover supports builtin and native,builtin choices too",
                    directInputRow.isClickable());
                options.navigateBack();
                clickText(options, activity.getString(R.string.local_game_runtime_menu_advanced));
                assertNull(findText(options, activity.getString(R.string.local_game_runtime_enable_xinput)));
                assertNull(findText(options, activity.getString(R.string.local_game_runtime_enable_dinput)));
                assertNull(findText(options, activity.getString(R.string.local_game_runtime_gamepad_mapping)));
                RuntimeProfile unchanged = options.getProfileForSave();
                assertEquals("xinput:3", unchanged.getInputProfileId());
                assertFalse(unchanged.isXinputEnabled());
                assertTrue(unchanged.isDinputEnabled());
                assertEquals(original.getEnvironment(), unchanged.getEnvironment());
                assertFalse(profiles.find(id).get().isXinputEnabled());
                assertTrue(profiles.find(id).get().isDinputEnabled());

            }
        }
    }

    @Test public void controllerLibraryDefaultsAndIndependentChoicesSurviveSaving() throws Exception {
        for (String wine : new String[] {"glibc_wine_9.3-vanilla", "glibc_proton_11.0",
                "rootfs_proton_11.0", "rootfs_hangover_11.16"}) {
            for (boolean omitOptionalSettings : new boolean[] {false, true}) {
                Context context = RuntimeEnvironment.getApplication();
                GameStoragePaths paths = new GameStoragePaths(context.getFilesDir());
                completeFixturePreparations(paths);
                String id = "dll-default-" + UUID.randomUUID();
                boolean proot = wine.startsWith("rootfs_");
                boolean hangover = wine.startsWith("rootfs_hangover_");
                RuntimeProfile base = RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED);
                Map<String, String> environment = new LinkedHashMap<>(base.getEnvironment());
                if (omitOptionalSettings) {
                    environment.remove("GAMES_DLL_DINPUT");
                    environment.remove("GAMES_DLL_XINPUT");
                }
                RuntimeProfile original = new RuntimeProfile(id, wine,
                    proot ? "rootfs-virgl-mesa" : base.getGraphicsDriver(),
                    proot ? "rootfs-wined3d" : base.getDxWrapper(),
                    proot ? "pulseaudio" : base.getAudioDriver(), base.getResolution(), base.getBox64Preset(), environment, "dinput:3",
                    base.getLaunchExecutionMode(), base.getComponentVersions(), proot
                        ? GameRuntimeBackendType.ROOTFS_PROOT : GameRuntimeBackendType.GLIBC_TERMUX_BOX,
                    proot ? RootfsSetupRecipe.DEFAULT_PACKAGE : "", proot ? "dll-container" : "default", false, true);
                FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
                profiles.save(original);
                new FileGameRepository(paths.getLibraryDirectory()).save(new Game(id, "DLL test",
                    Uri.fromFile(root).toString(), "game.exe", ".", Collections.emptyList(), "", 0));
                try (ActivityController<GameDetailActivity> controller = Robolectric.buildActivity(GameDetailActivity.class,
                        new Intent(context, GameDetailActivity.class).putExtra(GameDetailActivity.EXTRA_GAME_ID, id))
                        .create().start().resume().visible()) {
                    GameDetailActivity activity = controller.get();
                    flush(activity);
                    activity.findViewById(R.id.game_detail_runtime_profile).performClick();
                    GameRuntimeOptionsView options = (GameRuntimeOptionsView) field(activity.getClass(), activity, "runtimeOptionsView");
                    flush(options);
                    clickText(options, activity.getString(R.string.local_game_runtime_menu_libraries));
                    String mixed = activity.getString(R.string.local_game_runtime_dll_native_builtin);
                    for (String label : new String[] {"DirectInput", "XInput"}) {
                        View row = (View) findText(options, label).getParent().getParent();
                        assertNotNull("Default summary must match the launch default", findText(row, mixed));
                    }
                    clickText(options, "DirectInput");
                    assertEquals("CHOICE", field(options.getClass(), options, "page").toString());
                    String nativeLabel = activity.getString(R.string.local_game_runtime_dll_native);
                    String builtinLabel = activity.getString(R.string.local_game_runtime_dll_builtin);
                    assertEquals(hangover, findText(options, nativeLabel) == null);
                    assertTrue(clickableText(options, mixed).isSelected());
                    assertNull(ShadowDialog.getLatestDialog());
                    clickText(options, builtinLabel);
                    RuntimeProfile draft = options.getProfileForSave();
                    assertEquals("builtin", draft.getEnvironment().get("GAMES_DLL_DINPUT"));
                    assertEquals(environment.get("GAMES_DLL_XINPUT"), draft.getEnvironment().get("GAMES_DLL_XINPUT"));
                    clickText(options, "XInput");
                    assertTrue(clickableText(options, mixed).isSelected());
                    clickText(options, mixed);
                    assertEquals(environment, profiles.find(id).get().getEnvironment());
                    java.lang.reflect.Method save = GameRuntimeOptionsView.class.getDeclaredMethod("saveAndFinish");
                    save.setAccessible(true);
                    save.invoke(options);
                    flush(options);
                    flush(activity);
                    activity.findViewById(R.id.game_detail_save).performClick();
                    flush(activity);
                }
                RuntimeProfile saved = profiles.find(id).get();
                assertEquals("builtin", saved.getEnvironment().get("GAMES_DLL_DINPUT"));
                assertEquals("native,builtin", saved.getEnvironment().get("GAMES_DLL_XINPUT"));
                assertEquals("dinput:3", saved.getInputProfileId());
                assertFalse(saved.isXinputEnabled());
                assertTrue(saved.isDinputEnabled());
                assertFalse(saved.getEnvironment().containsKey("GAMES_DLL_D3D"));
                File executable = new File(root, "game.exe");
                assertTrue(executable.isFile() || executable.createNewFile());
                com.termux.ui.wine.domain.LaunchSpec frozen = new com.termux.ui.wine.runtime.LaunchSpecFactory(paths)
                    .create("launch-" + id, new FileGameRepository(paths.getLibraryDirectory()).find(id).get(),
                        saved, root.getAbsolutePath(), proot ? new com.termux.ui.wine.runtime.RootfsProotBackend()
                            : new com.termux.ui.wine.runtime.GlibcTermuxBoxBackend(),
                        proot ? paths.getSharedRootfsDirectory().getAbsolutePath() : "");
                File specFile = File.createTempFile("controller-dll-", ".launchspec", root);
                com.termux.ui.wine.data.LaunchSpecCodec codec = new com.termux.ui.wine.data.LaunchSpecCodec();
                codec.write(specFile, frozen);
                assertEquals(saved.getEnvironment(), codec.read(specFile).getEnvironment());
            }
        }
    }

    // The fake host does not execute setup shells; finish simulated work before reusing a container.
    private static void completeFixturePreparations(GameStoragePaths paths) throws Exception {
        com.termux.ui.wine.data.FilePrefixSetupTaskRepository prefixes =
            new com.termux.ui.wine.data.FilePrefixSetupTaskRepository(paths.getPrefixSetupTasksDirectory());
        for (com.termux.ui.wine.domain.PrefixSetupTask task : prefixes.list()) if (!task.getState().isTerminal())
            prefixes.save(task.transition(com.termux.ui.wine.domain.RuntimeSetupTaskState.SUCCEEDED, null, System.currentTimeMillis()));
        com.termux.ui.wine.data.FileRuntimeSetupTaskRepository setups =
            new com.termux.ui.wine.data.FileRuntimeSetupTaskRepository(paths.getRuntimeSetupTasksDirectory());
        for (com.termux.ui.wine.domain.RuntimeSetupTask task : setups.list()) if (!task.getState().isTerminal())
            setups.save(task.transition(com.termux.ui.wine.domain.RuntimeSetupTaskState.SUCCEEDED, null, System.currentTimeMillis()));
    }

    private static Object field(Class<?> type, Object target, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void flush(Object target) throws Exception {
        for (int i = 0; i < 4; i++) {
            ((ExecutorService) field(target.getClass(), target, "ioExecutor")).submit(() -> {}).get(5, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private static View findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static View clickableText(View root, String text) {
        View found = findText(root, text);
        assertNotNull("Missing row: " + text, found);
        while (found != null && !found.isClickable()) {
            found = found.getParent() instanceof View ? (View) found.getParent() : null;
        }
        assertNotNull("Row is not clickable: " + text, found);
        return found;
    }

    private static void clickText(View root, String text) {
        assertTrue(clickableText(root, text).performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
