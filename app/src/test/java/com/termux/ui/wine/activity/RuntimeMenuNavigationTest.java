package com.termux.ui.wine.activity;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.activity.RuntimeComponentVersionsActivity;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.RuntimeComponentVariant;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.api.ResolvedGameDirectory;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FilePrefixSetupTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.*;
import com.termux.ui.wine.runtime.RootfsSetupRecipe;
import java.io.File;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w840dp-h660dp-land")
public class RuntimeMenuNavigationTest {
    private Object oldHost;
    private Context context;
    private File root;
    private GameStoragePaths paths;
    private boolean turnipAvailable = true;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        Field factory = LocalGames.class.getDeclaredField("hostFactory"); factory.setAccessible(true);
        oldHost = factory.get(null);
        root = new File(context.getFilesDir(), "navigation-game");
        assertTrue(root.isDirectory() || root.mkdirs());
        assertTrue(new File(root, "game.exe").isFile() || new File(root, "game.exe").createNewFile());
        paths = new GameStoragePaths(context.getFilesDir());
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions("com.termux.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
        LocalGames.install(ignored -> new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public boolean isRuntimeComponentAvailable(String id) { return "virgl-mesa".equals(id) || turnipAvailable && "native-turnip-v6.5".equals(id); }
            public void forceStopRuntimeProcesses(List<String> scopes) { }
            public ResolvedGameDirectory resolveGameDirectory(String uri) { return ResolvedGameDirectory.resolved(root.getAbsolutePath()); }
            public List<RuntimeComponentVariant> listInstalledRuntimeComponentVariants(CustomRuntimeComponent.Kind kind, GameRuntimeBackendType backend) {
                if (kind == CustomRuntimeComponent.Kind.WINE) return Collections.singletonList(
                    new RuntimeComponentVariant("glibc_wine_9.3-vanilla", "Wine 9.3", kind, backend));
                return Collections.emptyList();
            }
        });
    }

    @After public void cleanup() throws Exception {
        Field factory = LocalGames.class.getDeclaredField("hostFactory"); factory.setAccessible(true); factory.set(null, oldHost);
    }

    @Test public void customDllDisplaysUppercaseAndPersistsOnlyWithTheCurrentGame() throws Exception {
        Configuration language = new Configuration(context.getResources().getConfiguration());
        language.setLocale(Locale.ENGLISH);
        assertEquals("Add Function Library", context.createConfigurationContext(language)
            .getString(R.string.local_game_runtime_dll_add));
        language.setLocale(Locale.SIMPLIFIED_CHINESE);
        assertEquals("添加函数库", context.createConfigurationContext(language)
            .getString(R.string.local_game_runtime_dll_add));
        String id = game(false);
        String otherId = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> controller = open(id)) {
            GameRuntimeOptionsView view = options(controller.get());
            choose(view, R.string.local_game_runtime_menu_libraries);
            assertAddFunctionLibraryIsLast(view);
            choose(view, R.string.local_game_runtime_dll_add);
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(find(dialog.getWindow().getDecorView(),
                context.getString(R.string.local_game_runtime_dll_add)));
            dllNameInput(dialog.getWindow().getDecorView()).setText("winhttp.dll");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertNotNull(find(view, "WINHTTP"));
            assertAddFunctionLibraryIsLast(view);
            assertNull(find(view, "winhttp.dll"));
            assertEquals("winhttp=native,builtin", profile(view).getEnvironment().get(WineDllOverrides.KEY));
            assertFalse(saved(id).getEnvironment().containsKey(WineDllOverrides.KEY));

            controller.recreate();
            view = options(controller.get());
            choose(view, "WINHTTP");
            dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = dllNameInput(dialog.getWindow().getDecorView());
            assertEquals("WINHTTP", input.getText().toString());
            input.setText("dxgi.dll");
            find(dialog.getWindow().getDecorView(), context.getString(R.string.local_game_runtime_dll_builtin)).performClick();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertNull(find(view, "WINHTTP"));
            assertEquals("dxgi=builtin", profile(view).getEnvironment().get(WineDllOverrides.KEY));

            saveRuntimeOptions(view);
            assertEquals("dxgi=builtin", saved(id).getEnvironment().get(WineDllOverrides.KEY));
            assertFalse(saved(otherId).getEnvironment().containsKey(WineDllOverrides.KEY));
        }
        // The Robolectric host has no shell runner for the normal post-save prefix preparation.
        FilePrefixSetupTaskRepository tasks = new FilePrefixSetupTaskRepository(paths.getPrefixSetupTasksDirectory());
        for (PrefixSetupTask task : tasks.list()) {
            if (task.getGameId().equals(id) && !task.getState().isTerminal())
                tasks.save(task.transition(RuntimeSetupTaskState.SUCCEEDED, null, System.currentTimeMillis()));
        }
        try (ActivityController<GameRuntimeOptionsActivity> controller = open(id)) {
            GameRuntimeOptionsView view = options(controller.get());
            choose(view, R.string.local_game_runtime_menu_libraries);
            assertAddFunctionLibraryIsLast(view);
            choose(view, "DXGI");
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(((RadioButton) find(dialog.getWindow().getDecorView(),
                context.getString(R.string.local_game_runtime_dll_builtin))).isChecked());
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(find(view, "DXGI"));
            assertAddFunctionLibraryIsLast(view);
            assertFalse(profile(view).getEnvironment().containsKey(WineDllOverrides.KEY));
            saveRuntimeOptions(view);
            assertFalse(saved(id).getEnvironment().containsKey(WineDllOverrides.KEY));
        }
    }

    private void assertAddFunctionLibraryIsLast(GameRuntimeOptionsView view) throws Exception {
        ViewGroup content = (ViewGroup) field(view, "content");
        String label = context.getString(R.string.local_game_runtime_dll_add);
        assertSame(row(content, label), content.getChildAt(content.getChildCount() - 1));
    }

    @Test public void customDllRejectsInvalidAndDuplicateNamesWithoutClosingTheEditor() throws Exception {
        try (ActivityController<GameRuntimeOptionsActivity> controller = open(game(false))) {
            GameRuntimeOptionsView view = options(controller.get());
            choose(view, R.string.local_game_runtime_menu_libraries);
            choose(view, R.string.local_game_runtime_dll_add);
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = dllNameInput(dialog.getWindow().getDecorView());
            input.setText("C:\\windows\\winhttp.dll");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());
            assertNotNull(input.getError());
            assertFalse(profile(view).getEnvironment().containsKey(WineDllOverrides.KEY));
            input.setText("WINHTTP");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            choose(view, R.string.local_game_runtime_dll_add);
            dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            input = dllNameInput(dialog.getWindow().getDecorView());
            input.setText("WinHttp.DLL");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());
            assertEquals(context.getString(R.string.local_game_runtime_dll_duplicate), input.getError().toString());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertEquals("winhttp=native,builtin", profile(view).getEnvironment().get(WineDllOverrides.KEY));
        }
    }

    private static EditText dllNameInput(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText input = dllNameInput(group.getChildAt(i));
                if (input != null) return input;
            }
        }
        return null;
    }

    private static void saveRuntimeOptions(GameRuntimeOptionsView view) throws Exception {
        ((View) field(view, "saveFab")).performClick();
        ((ExecutorService) field(view, "ioExecutor")).submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void graphicsAndDxMenusReturnOneLevelWithoutDialogsOrSaving() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsActivity a = c.get(); GameRuntimeOptionsView v = options(a);
            choose(v, R.string.local_game_runtime_menu_common);
            choose(v, R.string.local_game_runtime_common_graphics_driver);
            assertEquals("GRAPHICS", page(v));
            choose(v, R.string.component_turnip_zink);
            assertEquals("TURNIP_ZINK", page(v));
            choose(v, R.string.component_turnip_vulkan);
            assertNull("Version browsing stays in the editor Activity", Shadows.shadowOf(a).getNextStartedActivity());
            assertEquals("TURNIP_ZINK", page(v));
            flush(browser(v));row(browser(v), "turnip-v6.5").performClick(); flush(v);
            assertEquals("TURNIP_ZINK", page(v));
            assertEquals("native-turnip-v6.5", profile(v).getGraphicsDriver());
            assertEquals(RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS, saved(id).getGraphicsDriver());
            a.onBackPressed(); assertEquals("GRAPHICS", page(v));
            a.onBackPressed(); assertEquals("BASE", page(v));
            choose(v, R.string.local_game_runtime_common_dx); assertEquals("DIRECTX", page(v));
            choose(v, "DXVK");
            assertEquals("DXVK", browser(v).request().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_KIND));
            assertNull(Shadows.shadowOf(a).getNextStartedActivity());
            a.onBackPressed(); assertEquals("DIRECTX", page(v));
            a.onBackPressed(); assertEquals("BASE", page(v));
            a.onBackPressed(); assertEquals("ROOT", page(v));
            assertNull(ShadowDialog.getLatestDialog());
        }
    }

    @Test public void audioAndResolutionSelectionsOnlyChangeDraftAndMarkCurrentItem() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get());
            choose(v, R.string.local_game_runtime_menu_common);
            choose(v, R.string.local_game_runtime_common_audio_driver);
            assertEquals("CHOICE", page(v)); assertTrue(row(v, "alsa").isSelected());
            choose(v, "pulseaudio"); assertEquals("BASE", page(v));
            assertEquals("pulseaudio", profile(v).getAudioDriver()); assertEquals("alsa", saved(id).getAudioDriver());
            choose(v, R.string.local_game_runtime_common_resolution);
            choose(v, "960x540");
            assertEquals("960x540", profile(v).getResolution());
            assertEquals("1280x720", saved(id).getResolution());
            assertNull(ShadowDialog.getLatestDialog());
        }
    }

    @Test public void wineAndDllChoicesUsePagesAndPreserveStoredModes() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get());
            choose(v, R.string.local_game_runtime_menu_wine);
            choose(v, R.string.local_game_runtime_wine_theme);
            choose(v, context.getString(R.string.local_game_runtime_wine_theme_dark));
            assertEquals("WINE", page(v)); assertEquals("dark", profile(v).getEnvironment().get("GAMES_WINE_THEME"));
            v.navigateBack();
            choose(v, R.string.local_game_runtime_menu_libraries); choose(v, "Direct3D");
            choose(v, context.getString(R.string.local_game_runtime_dll_native_builtin));
            assertEquals("LIBRARIES", page(v)); assertEquals("native,builtin", profile(v).getEnvironment().get("GAMES_DLL_D3D"));
            assertFalse(saved(id).getEnvironment().containsKey("GAMES_DLL_D3D"));
        }
    }

    @Test public void selectorSurvivesActivityRecreationWithDesktopAndOtherDrafts() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get()); v.setVirtualDesktopEnabled(false);
            choose(v, R.string.local_game_runtime_menu_common); choose(v, R.string.local_game_runtime_common_audio_driver);
            c.recreate(); v = options(c.get());
            assertEquals("CHOICE", page(v)); assertFalse(profile(v).isVirtualDesktopEnabled());
            choose(v, "pulseaudio"); assertEquals("BASE", page(v));
            assertEquals("pulseaudio", profile(v).getAudioDriver());
            assertTrue(saved(id).isVirtualDesktopEnabled());
        }
    }

    @Test public void cpuSelectionIsTemporaryUntilApplyAndRestoresTemporaryChecks() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get());
            choose(v, R.string.local_game_runtime_menu_advanced); choose(v, R.string.local_game_runtime_advanced_cpu_cores);
            boolean old = ((boolean[]) field(v, "pendingCores"))[0]; choose(v, "CPU0");
            assertEquals(!old, ((boolean[]) field(v, "pendingCores"))[0]);
            assertFalse(profile(v).getEnvironment().containsKey("GAMES_CPU_CORES"));
            c.recreate(); v = options(c.get());
            assertEquals("CORES", page(v)); assertEquals(!old, ((boolean[]) field(v, "pendingCores"))[0]);
            v.navigateBack(); assertEquals("ADVANCED", page(v));
            assertFalse(profile(v).getEnvironment().containsKey("GAMES_CPU_CORES"));
            choose(v, R.string.local_game_runtime_advanced_cpu_cores); choose(v, "CPU0");
            StringBuilder expectedCores = new StringBuilder();
            boolean[] checked = (boolean[]) field(v, "pendingCores");
            for (int i = 0; i < checked.length; i++) if (checked[i]) {
                if (expectedCores.length() > 0) expectedCores.append(',');
                expectedCores.append(i);
            }
            choose(v, R.string.local_game_runtime_env_apply);
            assertEquals("ADVANCED", page(v));
            assertFalse(saved(id).getEnvironment().containsKey("GAMES_CPU_CORES"));
            assertEquals(expectedCores.length() == 0 ? null : expectedCores.toString(),
                profile(v).getEnvironment().get("GAMES_CPU_CORES"));
        }
    }

    @Test public void unknownAndOldNavigationStatesKeepDraftAndFallBackSafely() throws Exception {
        String id = game(false);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get()); v.setVirtualDesktopEnabled(false);
            Bundle state = v.saveDraftState(); state.putString("page", "REMOVED_PAGE");
            v.restoreDraftState(state); assertEquals("ROOT", page(v)); assertFalse(profile(v).isVirtualDesktopEnabled());
            state.putString("page", "CHOICE"); state.putString("choiceParent", "WINE"); state.putString("choiceKey", "removed-setting");
            v.restoreDraftState(state); assertEquals("WINE", page(v));
            state.putString("page", "BASE"); state.remove("choiceParent"); state.remove("choiceKey");
            v.restoreDraftState(state); assertEquals("BASE", page(v)); assertFalse(profile(v).isVirtualDesktopEnabled());
        }
    }

    @Test public void prootOnlyShowsItsSupportedFamiliesAndRejectsVirglWithVulkan() throws Exception {
        String id = game(true);
        try (ActivityController<GameRuntimeOptionsActivity> c = open(id)) {
            GameRuntimeOptionsView v = options(c.get()); choose(v, R.string.local_game_runtime_menu_common);
            choose(v, R.string.local_game_runtime_common_graphics_driver);
            assertNotNull(find((View) field(v, "content"), context.getString(R.string.component_turnip_zink))); assertNotNull(find(v, "LLVMpipe"));
            choose(v, "VirGL"); assertEquals("VIRGL", page(v));
            File gl = new File(paths.getSharedRootfsDirectory(), "usr/lib/aarch64-linux-gnu/libGL.so.1");
            gl.getParentFile().mkdirs();gl.createNewFile();
            choose(v,R.string.component_virgl_client);flush(browser(v));
            row(browser(v),context.getString(R.string.component_environment_builtin)).performClick();flush(v);
            assertEquals("rootfs-virgl-mesa",profile(v).getGraphicsDriver());
            v.navigateBack();v.navigateBack();assertEquals("BASE", page(v));
            choose(v, R.string.local_game_runtime_common_dx);
            assertNull(find((View) field(v, "content"), "VKD3D")); choose(v, "DXVK");
            assertEquals("DIRECTX", page(v)); assertNull(Shadows.shadowOf(c.get()).getNextStartedActivity());
            assertEquals("rootfs-wined3d", profile(v).getDxWrapper());
        }
    }

    @Test public void nativeVirglCannotSilentlyReplaceTurnipWhileDxvkIsSelected() throws Exception {
        try (ActivityController<GameRuntimeOptionsActivity> c = open(game(false))) {
            GameRuntimeOptionsView v = options(c.get()); choose(v, R.string.local_game_runtime_menu_common);
            choose(v, R.string.local_game_runtime_common_graphics_driver); choose(v, "VirGL");
            assertEquals("VIRGL", page(v));
            choose(v,R.string.component_virgl_client);flush(browser(v));
            row(browser(v),context.getString(R.string.component_environment_builtin)).performClick();flush(v);
            assertEquals(RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS, profile(v).getGraphicsDriver());
            v.navigateBack();v.navigateBack();choose(v, R.string.local_game_runtime_common_dx); choose(v, "WineD3D");
            flush(browser(v));row(browser(v),context.getString(R.string.component_wine_builtin)).performClick();flush(v);
            v.navigateBack();choose(v, R.string.local_game_runtime_common_graphics_driver); choose(v, "VirGL");
            choose(v,R.string.component_virgl_client);flush(browser(v));
            row(browser(v),context.getString(R.string.component_environment_builtin)).performClick();flush(v);
            assertEquals("virgl", profile(v).getGraphicsDriver()); assertEquals("VIRGL", page(v));
        }
    }

    @Test public void embeddedEditorUsesSameBackStackAndRestoresChoiceDraft() throws Exception {
        String id = game(false);
        Intent intent = new Intent(context, GameDetailActivity.class).putExtra(GameDetailActivity.EXTRA_GAME_ID, id);
        try (ActivityController<GameDetailActivity> c = Robolectric.buildActivity(GameDetailActivity.class, intent).create().start().resume().visible()) {
            flush(c.get()); c.get().findViewById(R.id.game_detail_runtime_profile).performClick();
            GameRuntimeOptionsView v = (GameRuntimeOptionsView) field(c.get(), "runtimeOptionsView"); flush(v);
            choose(v, R.string.local_game_runtime_menu_common); choose(v, R.string.local_game_runtime_common_audio_driver);
            c.recreate(); flush(c.get()); v = (GameRuntimeOptionsView) field(c.get(), "runtimeOptionsView"); flush(v);
            assertEquals("CHOICE", page(v)); choose(v, "pulseaudio");
            c.get().onBackPressed(); assertEquals("ROOT", page(v));
            assertEquals("pulseaudio", profile(v).getAudioDriver());
        }
    }

    @Test public void versionOperationEntryDoesNotSelectOrInstallAndBackReturnsToVersions() throws Exception {
        try (ActivityController<RuntimeComponentVersionsActivity> c = versions("TURNIP")) {
            RuntimeComponentVersionsActivity a = c.get(); ViewGroup item = (ViewGroup) row(a.getWindow().getDecorView(), "turnip-v6.5");
            item.getChildAt(item.getChildCount() - 1).performClick();
            assertFalse(a.isFinishing()); assertEquals("native-turnip-v6.5", field(a, "operationId"));
            assertNotNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_reinstall)));
            assertNull(ShadowDialog.getLatestDialog());
            c.recreate(); flush(c.get()); a = c.get();
            assertEquals("native-turnip-v6.5", field(a, "operationId"));
            a.onBackPressed(); assertNull(field(a, "operationId"));
            row(a.getWindow().getDecorView(), "turnip-v6.5").performClick(); assertTrue(a.isFinishing());
            assertEquals("native-turnip-v6.5", Shadows.shadowOf(a).getResultIntent().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID));
        }
    }

    @Test public void uninstalledVersionHasOperationSubpageAndReloadKeepsItWithoutTask() throws Exception {
        try (ActivityController<RuntimeComponentVersionsActivity> c = versions("DXVK")) {
            RuntimeComponentVersionsActivity a = c.get();
            row(a.getWindow().getDecorView(), "dxvk-0.96").performClick();
            assertNotNull(field(a, "operationId")); assertFalse(a.isFinishing());
            assertNotNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_install)));
            c.pause().resume(); flush(a);
            assertNotNull(field(a, "operationId")); assertNull(ShadowDialog.getLatestDialog());
            a.onBackPressed(); assertNull(field(a, "operationId"));
        }
    }

    @Test public void pendingPickerResultSurvivesRecreationBeforeProfileFinishesLoading() throws Exception {
        String id = game(false);
        Intent intent = new Intent(context, GameRuntimeOptionsActivity.class).putExtra(GameRuntimeOptionsActivity.EXTRA_GAME_ID, id);
        try (ActivityController<GameRuntimeOptionsActivity> c = Robolectric.buildActivity(GameRuntimeOptionsActivity.class, intent).create()) {
            GameRuntimeOptionsView v = (GameRuntimeOptionsView) field(c.get(), "optionsView");
            assertNull(v.getEditSource());
            v.restoreComponentSelection(selection("native-turnip-v5", "TURNIP"));
            Bundle pending = v.saveDraftState();
            assertNotNull(pending.getParcelable("pendingComponentSelection"));
            v.restoreDraftState(pending);
            c.start().resume().visible().recreate(); v = options(c.get());
            assertEquals("native-turnip-v5", profile(v).getGraphicsDriver());
            assertNull(field(v, "restoredComponentSelection"));
            assertEquals(RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS, saved(id).getGraphicsDriver());
        }
    }

    @Test public void componentAvailabilityRefreshStaysOnOperationPageAndUpdatesActions() throws Exception {
        try (ActivityController<RuntimeComponentVersionsActivity> c = versions("TURNIP")) {
            RuntimeComponentVersionsActivity a = c.get();
            ViewGroup item = (ViewGroup) row(a.getWindow().getDecorView(), "turnip-v6.5");
            item.getChildAt(item.getChildCount() - 1).performClick();
            assertNotNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_reinstall)));
            turnipAvailable = false; c.pause().resume(); flush(a);
            assertEquals("native-turnip-v6.5", field(a, "operationId"));
            assertNotNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_install)));
            assertNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_reinstall)));
            assertFalse(a.isFinishing());
        }
    }

    @Test public void allRemainingFiniteChoicesUseSubpagesAndReturnToTheirParent() throws Exception {
        try (ActivityController<GameRuntimeOptionsActivity> c = open(game(false))) {
            GameRuntimeOptionsView v = options(c.get());
            int[][] routes = {
                {R.string.local_game_runtime_menu_common, R.string.local_game_runtime_common_show_fps},
                {R.string.local_game_runtime_menu_wine, R.string.local_game_runtime_wine_language},
                {R.string.local_game_runtime_menu_wine, R.string.local_game_runtime_wine_font},
                {R.string.local_game_runtime_menu_wine, R.string.local_game_runtime_wine_mouse_overlay},
                {R.string.local_game_runtime_menu_advanced, R.string.local_game_runtime_advanced_box64_preset},
                {R.string.local_game_runtime_menu_advanced, R.string.local_game_runtime_advanced_startup},
                {R.string.local_game_runtime_menu_advanced, R.string.local_game_runtime_advanced_windows_version}
            };
            for (int[] route : routes) {
                choose(v, route[0]); String parent = page(v);
                choose(v, route[1]); assertEquals("CHOICE", page(v));
                assertNull(ShadowDialog.getLatestDialog());
                v.navigateBack(); assertEquals(parent, page(v));
                v.navigateBack(); assertEquals("ROOT", page(v));
            }
        }
    }

    @Test public void bundledWineClearUsesOperationPageAndStillRequiresConfirmation() throws Exception {
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(context, CustomRuntimeComponent.Kind.WINE,
            GameRuntimeBackendType.ROOTFS_PROOT, "rootfs_hangover_11.16", RuntimeTranslator.HANGOVER);
        try (ActivityController<RuntimeComponentVersionsActivity> c = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent).create().start().resume().visible()) {
            RuntimeComponentVersionsActivity a = c.get(); flush(a);
            ViewGroup item = (ViewGroup) row(a.getWindow().getDecorView(), "Hangover 11.16");
            item.getChildAt(item.getChildCount() - 1).performClick();
            assertFalse(a.isFinishing());
            assertNotNull(find(a.getWindow().getDecorView(), a.getString(R.string.component_actions_clear_wine_data)));
            assertNull(find(a.getWindow().getDecorView(), a.getString(R.string.local_games_component_install)));
            row(a.getWindow().getDecorView(), a.getString(R.string.component_actions_clear_wine_data)).performClick();
            androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
            assertEquals("rootfs_hangover_11.16", field(a, "operationId"));
            assertFalse(a.isFinishing());
        }
    }

    @Test public void embeddedVersionOperationsRestoreTheirRouteAndCancelOneLevelAtATime() throws Exception {
        String id=game(false);
        try(ActivityController<GameRuntimeOptionsActivity> c=open(id)){
            GameRuntimeOptionsView v=options(c.get());v.setVirtualDesktopEnabled(false);
            choose(v,R.string.local_game_runtime_menu_common);choose(v,R.string.local_game_runtime_common_dx);
            choose(v,"DXVK GPL Async");flush(browser(v));
            assertNull(Shadows.shadowOf(c.get()).getNextStartedActivity());
            ViewGroup content=(ViewGroup)field(browser(v),"content");
            // Pick an online payload's operation entry rather than executing an install.
            Object rows=field(browser(v),"onlineRows");assertFalse(((List<?>)rows).isEmpty());
            Object first=((List<?>)rows).get(0);String label=(String)field(first,"name");
            row(content,label).performClick();String operation=(String)field(browser(v),"operationId");assertNotNull(operation);
            c.recreate();v=options(c.get());flush(browser(v));
            assertEquals(operation,field(browser(v),"operationId"));
            assertEquals("GPL_ASYNC",browser(v).request().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_DXVK_FAMILY));
            assertFalse(profile(v).isVirtualDesktopEnabled());
            assertNull(Shadows.shadowOf(c.get()).getNextStartedActivity());
            c.get().onBackPressed();assertNotNull(browser(v));assertNull(field(browser(v),"operationId"));
            com.termux.ui.activity.RuntimeComponentVersionsView old=browser(v);
            c.get().onBackPressed();assertNull(browser(v));assertEquals("DIRECTX",page(v));
            assertTrue((Boolean)field(old,"closed"));
            assertTrue(((ExecutorService)field(old,"ioExecutor")).isShutdown());
            assertTrue(saved(id).isVirtualDesktopEnabled());
        }
    }

    @Test public void documentPickerCancellationAfterRecreationKeepsEmbeddedMenuAndDraft() throws Exception {
        try(ActivityController<GameRuntimeOptionsActivity> c=open(game(false))){
            GameRuntimeOptionsView v=options(c.get());v.setVirtualDesktopEnabled(false);
            choose(v,v.getContext().getString(R.string.local_game_runtime_common_wine_package));flush(browser(v));
            row(browser(v),context.getString(R.string.component_versions_manual)).performClick();
            org.robolectric.shadows.ShadowActivity.IntentForResult pick=Shadows.shadowOf(c.get()).getNextStartedActivityForResult();
            assertNotNull(pick);assertEquals(Intent.ACTION_OPEN_DOCUMENT,pick.intent.getAction());
            c.recreate();v=options(c.get());flush(browser(v));
            assertEquals("WINE",browser(v).request().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_KIND));
            c.get().getActivityResultRegistry().dispatchResult(pick.requestCode,android.app.Activity.RESULT_CANCELED,null);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(browser(v));assertFalse(profile(v).isVirtualDesktopEnabled());
            assertNull(ShadowDialog.getLatestDialog());
            row(browser(v),context.getString(R.string.component_versions_manual)).performClick();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,Shadows.shadowOf(c.get()).getNextStartedActivity().getAction());
        }
    }

    private ActivityController<RuntimeComponentVersionsActivity> versions(String kind) throws Exception {
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(context, CustomRuntimeComponent.Kind.valueOf(kind),
            GameRuntimeBackendType.GLIBC_TERMUX_BOX, RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS, null);
        ActivityController<RuntimeComponentVersionsActivity> c = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent).create().start().resume().visible();
        flush(c.get()); return c;
    }
    private String game(boolean proot) throws Exception {
        String id = "navigation-" + UUID.randomUUID();
        new FileGameRepository(paths.getLibraryDirectory()).save(new Game(id, "Navigation game", Uri.fromFile(root).toString(), "game.exe", ".", Collections.emptyList(), "", 0));
        RuntimeProfile p = RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED);
        if (proot) p = new RuntimeProfile(id, "rootfs_wine_10.0", "rootfs-llvmpipe", "rootfs-wined3d", "pulseaudio", p.getResolution(), p.getBox64Preset(), p.getEnvironment(), p.getInputProfileId(), p.getLaunchExecutionMode(), p.getComponentVersions(), GameRuntimeBackendType.ROOTFS_PROOT, RootfsSetupRecipe.DEFAULT_PACKAGE, "navigation-container");
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(p); return id;
    }
    private RuntimeProfile saved(String id) throws Exception { return new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(id).get(); }
    private ActivityController<GameRuntimeOptionsActivity> open(String id) throws Exception {
        ActivityController<GameRuntimeOptionsActivity> c = Robolectric.buildActivity(GameRuntimeOptionsActivity.class,
            new Intent(context, GameRuntimeOptionsActivity.class).putExtra(GameRuntimeOptionsActivity.EXTRA_GAME_ID, id)).create().start().resume().visible();
        options(c.get()); return c;
    }
    private GameRuntimeOptionsView options(GameRuntimeOptionsActivity a) throws Exception { GameRuntimeOptionsView v = (GameRuntimeOptionsView) field(a, "optionsView"); flush(v); assertNotNull(profile(v)); return v; }
    private static Intent selection(String id, String kind) { return new Intent().putExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID, id).putExtra(RuntimeComponentVersionsActivity.EXTRA_KIND, kind).putExtra(RuntimeComponentVersionsActivity.EXTRA_BACKEND, GameRuntimeBackendType.GLIBC_TERMUX_BOX.getStorageValue()); }
    private static RuntimeProfile profile(GameRuntimeOptionsView v) throws Exception { return v.getProfileForSave(); }
    private static String page(GameRuntimeOptionsView v) throws Exception { return field(v, "page").toString(); }
    private void choose(GameRuntimeOptionsView v, int label) throws Exception { choose(v, context.getString(label)); }
    private void choose(GameRuntimeOptionsView v, String label) throws Exception { row((View) field(v, "content"), label).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private static View row(View root, String label) { View v = find(root, label); assertNotNull("missing menu: " + label, v); while (!v.hasOnClickListeners() && v.getParent() instanceof View) v = (View) v.getParent(); assertTrue("not clickable: " + label, v.hasOnClickListeners()); return v; }
    private static View find(View v, String label) { if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v; if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View child = find(((ViewGroup) v).getChildAt(i), label); if (child != null) return child; } return null; }
    private static com.termux.ui.activity.RuntimeComponentVersionsView browser(GameRuntimeOptionsView v) throws Exception { return (com.termux.ui.activity.RuntimeComponentVersionsView) field(v,"componentBrowser"); }
    private static Object field(Object target, String name) throws Exception { if(target instanceof RuntimeComponentVersionsActivity && !"browser".equals(name))target=field(target,"browser"); Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target); }
    private static void flush(Object target) throws Exception { for (int i = 0; i < 4; i++) { ((ExecutorService) field(target, "ioExecutor")).submit(() -> {}).get(10, TimeUnit.SECONDS); Shadows.shadowOf(Looper.getMainLooper()).idle(); } }
}
