package com.termux.ui.wine.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.activity.RuntimeComponentVersionsActivity;
import com.termux.ui.api.*;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.data.*;
import com.termux.ui.wine.domain.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class DxvkMenuViewTest {
    public static class TestHost extends androidx.appcompat.app.AppCompatActivity {}
    private ActivityController<TestHost> host;
    private GameRuntimeOptionsView options;
    private ActivityController<RuntimeComponentVersionsActivity> versions;

    @Before public void setup() {
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(List<String> scopes) { }
            @Override public List<RuntimeComponentVariant> listInstalledRuntimeComponentVariants(
                    CustomRuntimeComponent.Kind kind, GameRuntimeBackendType backend) {
                if (kind == CustomRuntimeComponent.Kind.ZINK) return Arrays.asList(
                    new RuntimeComponentVariant(ZinkComponents.DEFAULT_ID, "Zink 27.0.0-devel", kind, backend),
                    new RuntimeComponentVariant(ZinkComponents.VORTEK_ID, "Zink 24.1.7 (Vortek)", kind, backend));
                if (kind == CustomRuntimeComponent.Kind.VKD3D) return Collections.singletonList(
                    new RuntimeComponentVariant("native-vkd3d", "Installed VKD3D", kind, backend));
                if (kind != CustomRuntimeComponent.Kind.DXVK) return Collections.emptyList();
                return Arrays.asList(new RuntimeComponentVariant("vendor-dxvk-one", "Vendor DXVK", kind, backend),
                    new RuntimeComponentVariant("vendor-dxvk-gplasync-two", "Vendor GPL Async", kind, backend));
            }
        });
        host = Robolectric.buildActivity(TestHost.class);
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        host.setup();
    }

    private void settle(Object target) throws Exception {
        if (target instanceof RuntimeComponentVersionsActivity) target = ReflectionHelpers.getField(target, "browser");
        ((ExecutorService) ReflectionHelpers.getField(target, "ioExecutor")).submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @After public void release() {
        if (versions != null) versions.close();
        if (options != null) options.release();
        host.close();
    }

    @Test public void separateEntriesOpenTheCorrectFamilyWithoutChangingTheProfile() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(host.get().getFilesDir());
        File root = new File(host.get().getFilesDir(), "dxvk-menu-test"); root.mkdirs();
        new FileGameRepository(paths.getLibraryDirectory()).save(new Game("dxvk-menu", "Menu test",
            root.toURI().toString(), "game.exe", ".", Collections.emptyList(), "", 0));
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(
            RuntimeProfilePresets.create("dxvk-menu", RuntimeProfilePreset.RECOMMENDED));
        options = new GameRuntimeOptionsView(host.get(), "dxvk-menu", new GameRuntimeOptionsView.Listener() {
            @Override public void onRuntimeOptionsClosed() { }
            @Override public void onRuntimeOptionsSaved(String id, boolean rootfs) { }
        });
        host.get().setContentView(options);
        settle(options);
        ReflectionHelpers.callInstanceMethod(options, "renderDxFamily");
        String original = options.getProfileForSave().getDxWrapper();
        for (DxvkFamily family : DxvkFamily.values()) {
            View row = find(options, family.displayName());
            assertNotNull(row);
            while (!row.isClickable()) row = (View) row.getParent();
            row.performClick();
            com.termux.ui.activity.RuntimeComponentVersionsView browser = ReflectionHelpers.getField(options, "componentBrowser");
            assertNotNull(browser);settle(browser);
            assertEquals(family.name(), browser.request().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_DXVK_FAMILY));
            assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
            assertNotNull(find(browser, family == DxvkFamily.GPL_ASYNC ? "Vendor GPL Async" : "Vendor DXVK"));
            assertNull(find(browser, family == DxvkFamily.GPL_ASYNC ? "Vendor DXVK" : "Vendor GPL Async"));
            options.navigateBack();
            ReflectionHelpers.callInstanceMethod(options, "renderDxFamily");
            assertEquals(original, options.getProfileForSave().getDxWrapper());
        }
    }

    @Test public void versionPickerFiltersOnlineAndHostItemsAndClearsOtherFamilySelection() throws Exception {
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(host.get(), CustomRuntimeComponent.Kind.DXVK,
            GameRuntimeBackendType.GLIBC_TERMUX_BOX, "shared-dxvk-3.2.1", null)
            .putExtra(RuntimeComponentVersionsActivity.EXTRA_DXVK_FAMILY, DxvkFamily.GPL_ASYNC.name());
        versions = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent);
        versions.setup();
        RuntimeComponentVersionsActivity activity = versions.get();
        settle(activity);
        View content = activity.findViewById(android.R.id.content);
        assertNotNull(find(content, "Vendor GPL Async"));
        assertNull(find(content, "Vendor DXVK"));
        assertNull(find(content, "DXVK 3.2.1"));
        assertEquals("", ReflectionHelpers.getField(ReflectionHelpers.getField(activity, "browser"), "selected"));
        assertTrue(text(content).contains("GPL"));
        View row = find(content, "Vendor GPL Async");
        while (!row.isClickable()) row = (View) row.getParent();
        row.performClick();
        Intent result = Shadows.shadowOf(activity).getResultIntent();
        assertEquals("vendor-dxvk-gplasync-two", result.getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID));
    }

    @Test public void installedVkd3dPageDoesNotCallTheSavedDxvkMissing() throws Exception {
        openVkd3d("shared-dxvk-gplasync-2.7.1-1");
        RuntimeComponentVersionsActivity activity = versions.get();
        View content = activity.findViewById(android.R.id.content);
        assertNotNull(find(content, "Installed VKD3D"));
        assertEquals("", ReflectionHelpers.getField(ReflectionHelpers.getField(activity, "browser"), "selected"));
        assertFalse(text(content).contains("Selected version is not installed"));
    }

    @Test public void zinkVersionMenusOfferOnlyRealVersionsInBothRuntimeScopes() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (boolean select : new boolean[] {false, true}) {
                Intent intent = select
                    ? RuntimeComponentVersionsActivity.createSelectIntent(host.get(), CustomRuntimeComponent.Kind.ZINK,
                        backend, ZinkComponents.DEFAULT_ID, null)
                    : RuntimeComponentVersionsActivity.createManageIntent(host.get(), CustomRuntimeComponent.Kind.ZINK, backend);
                versions = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent).setup();
                settle(versions.get());
                View content = versions.get().findViewById(android.R.id.content);
                assertNotNull(find(content, "Zink 27.0.0-devel"));
                String labels = text(content);
                assertFalse(labels, labels.contains("Vulkan only"));
                assertFalse(labels, labels.contains("仅 Vulkan"));
                assertFalse(labels, labels.contains("disabled"));
                assertFalse(labels, labels.contains("Selected version is not installed"));
                if (select) {
                    View row = find(content, "Zink 27.0.0-devel");
                    while (!row.isClickable()) row = (View) row.getParent();
                    row.performClick();
                    assertEquals(ZinkComponents.DEFAULT_ID, Shadows.shadowOf(versions.get()).getResultIntent()
                        .getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID));
                }
                versions.close(); versions = null;
            }
        }
    }

    @Test public void vortekBuiltCandidateIsVisibleInBothRuntimeScopes() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            Intent intent = RuntimeComponentVersionsActivity.createManageIntent(host.get(), CustomRuntimeComponent.Kind.VORTEK, backend);
            versions = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent).setup();
            settle(versions.get());
            assertNotNull(find(versions.get().findViewById(android.R.id.content), "Vortek r2"));
            versions.close(); versions = null;
        }
    }

    @Test public void trulyMissingVkd3dSelectionStillShowsTheMissingVersion() throws Exception {
        openVkd3d("custom-vkd3d-missing-build");
        RuntimeComponentVersionsActivity activity = versions.get();
        assertEquals("custom-vkd3d-missing-build", ReflectionHelpers.getField(ReflectionHelpers.getField(activity, "browser"), "selected"));
        assertNotNull(find(activity.findViewById(android.R.id.content), activity.getString(
            R.string.component_versions_missing, "custom-vkd3d-missing-build")));
    }

    @Test public void fpsChoicePersistsForEachBackendWithoutAffectingOtherOptions() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(host.get().getFilesDir());
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            String id = "fps-" + backend.name().toLowerCase(Locale.ROOT);
            File root = new File(host.get().getFilesDir(), id); root.mkdirs();
            new FileGameRepository(paths.getLibraryDirectory()).save(new Game(id, "FPS test",
                root.toURI().toString(), "game.exe", ".", Collections.emptyList(), "", 0));
            RuntimeProfile initial = RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED)
                .withRuntimeBackend(backend, backend == GameRuntimeBackendType.ROOTFS_PROOT
                    ? "rootfs_ubuntu2604_hangover_pdb2_minimal" : "");
            profiles.save(initial);
            options = new GameRuntimeOptionsView(host.get(), id, new GameRuntimeOptionsView.Listener() {
                @Override public void onRuntimeOptionsClosed() { }
                @Override public void onRuntimeOptionsSaved(String gameId, boolean rootfs) { }
            });
            host.get().setContentView(options);
            settle(options);
            View common = find(options, host.get().getString(R.string.local_game_runtime_menu_common));
            assertNotNull(common);
            while (!common.isClickable()) common = (View) common.getParent();
            common.performClick();
            for (boolean enabled : new boolean[] {true, false}) {
                View row = find(options, host.get().getString(R.string.local_game_runtime_common_show_fps));
                assertNotNull(row);
                while (!row.isClickable()) row = (View) row.getParent();
                assertEquals(host.get().getString(R.string.local_game_runtime_common_show_fps_hint),
                    row.getTooltipText().toString());
                row.performClick();
                View choice = find(options, host.get().getString(enabled
                    ? R.string.local_game_runtime_common_on : R.string.local_game_runtime_common_off));
                assertNotNull(choice);
                while (!choice.isClickable()) choice = (View) choice.getParent();
                choice.performClick();
                RuntimeProfile selected = options.getProfileForSave();
                profiles.save(selected);
                assertEquals(enabled ? "1" : "0", profiles.find(id).get().getEnvironment().get("GAMES_SHOW_FPS"));
                assertEquals(initial.getDxWrapper(), selected.getDxWrapper());
                assertEquals(backend, selected.getRuntimeBackendType());
            }
            options.release(); options = null;
        }
    }

    @Test public void maliDefaultsExposeZinkInTheGraphicsMenuWithoutLaunchingAnotherActivity() throws Exception {
        String id = "mali-menu";
        GameStoragePaths paths = new GameStoragePaths(host.get().getFilesDir());
        new FileGameRepository(paths.getLibraryDirectory()).save(new Game(id, "Mali menu",
            host.get().getFilesDir().toURI().toString(), "game.exe", ".", Collections.emptyList(), "", 0));
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(RuntimeProfilePresets.create(id,
            RuntimeProfilePreset.RECOMMENDED, com.termux.ui.wine.runtime.WineDevicePlatform.MALI));
        options = new GameRuntimeOptionsView(host.get(), id, new GameRuntimeOptionsView.Listener() {
            public void onRuntimeOptionsClosed() { }
            public void onRuntimeOptionsSaved(String saved, boolean rootfs) { }
        });
        host.get().setContentView(options);
        settle(options);
        ReflectionHelpers.callInstanceMethod(options, "renderGraphicsFamily");
        View row = find(options, host.get().getString(R.string.component_zink_opengl));
        assertNotNull(row);
        while (!row.isClickable()) row = (View) row.getParent();
        row.performClick();
        Object browser = ReflectionHelpers.getField(options, "componentBrowser");
        assertNotNull(browser);
        settle(browser);
        assertNull(Shadows.shadowOf(host.get()).getNextStartedActivity());
        assertEquals(VortekComponents.ID, options.getProfileForSave().getGraphicsDriver());
        assertEquals(ZinkComponents.VORTEK_ID, ZinkComponents.selected(options.getProfileForSave()));
        assertEquals(VortekComponents.ID, ((com.termux.ui.activity.RuntimeComponentVersionsView)browser)
            .request().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_GRAPHICS_DRIVER));
        assertNull(find((View) browser, "Zink 27.0.0-devel"));
        assertNotNull(find((View) browser, "Zink 24.1.7 (Vortek)"));
    }

    @Test public void zinkPickerFiltersTheInstalledVersionsForBothBackends() throws Exception {
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            for (boolean vortek : new boolean[]{false, true}) {
                Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(host.get(), CustomRuntimeComponent.Kind.ZINK,
                    backend, vortek ? ZinkComponents.VORTEK_ID : ZinkComponents.DEFAULT_ID, null)
                    .putExtra(RuntimeComponentVersionsActivity.EXTRA_GRAPHICS_DRIVER,
                        vortek ? VortekComponents.ID : "native-turnip-v6.5");
                versions = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent);
                versions.setup(); settle(versions.get());
                View content = versions.get().findViewById(android.R.id.content);
                assertNotNull(find(content, vortek ? "Zink 24.1.7 (Vortek)" : "Zink 27.0.0-devel"));
                assertNull(find(content, vortek ? "Zink 27.0.0-devel" : "Zink 24.1.7 (Vortek)"));
                versions.close(); versions = null;
            }
        }
    }

    private void openVkd3d(String current) throws Exception {
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(host.get(), CustomRuntimeComponent.Kind.VKD3D,
            GameRuntimeBackendType.GLIBC_TERMUX_BOX, current, null);
        versions = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent);
        versions.setup();
        settle(versions.get());
    }

    private static TextView find(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) {
            TextView found = find(((ViewGroup)view).getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
    private static String text(View view) {
        StringBuilder value = new StringBuilder();
        if (view instanceof TextView) value.append(((TextView)view).getText());
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++)
            value.append('\n').append(text(((ViewGroup)view).getChildAt(i)));
        return value.toString();
    }
}
