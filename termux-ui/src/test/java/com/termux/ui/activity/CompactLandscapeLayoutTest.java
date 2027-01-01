package com.termux.ui.activity;

import android.app.Application;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.ActionMenuView;
import androidx.appcompat.widget.Toolbar;

import com.termux.ui.R;
import com.termux.ui.desktop.activity.DesktopActivity;
import com.termux.ui.platform.RootTabPreference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w800dp-h420dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CompactLandscapeLayoutTest {
    private void prepare() {
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        for (RootTabPreference tab : RootTabPreference.values()) tab.setEnabled(app, true);
    }

    private ActivityController<LocalGamesActivity> launch(Intent intent) {
        prepare();
        ActivityController<LocalGamesActivity> host = Robolectric.buildActivity(LocalGamesActivity.class, intent);
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        return host.setup().visible();
    }

    private Intent settings() {
        return new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
    }

    @Test public void settingsImmediatelyDisplaysInputOutputAndTwoIndependentScrollPanes() {
        try (ActivityController<LocalGamesActivity> host = launch(settings())) {
            LocalGamesActivity activity = host.get();
            layout(activity, 800, 420);
            View left = activity.findViewById(R.id.local_games_settings_categories_scroll);
            View right = activity.findViewById(R.id.local_games_settings_details_scroll);
            assertTrue(left instanceof ScrollView);
            assertTrue(right instanceof ScrollView);
            assertEquals(View.VISIBLE, left.getVisibility());
            assertTrue(left.getWidth() >= 160 && left.getWidth() <= 240);
            assertEquals(left.getRight(), right.getLeft());
            assertNull(find(menu(activity), activity.getString(R.string.local_games_app_mode_title)));
            assertNull(find(menu(activity), activity.getString(R.string.ui_keep_screen_on)));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_keyboard_short)));
            assertNull(find(menu(activity), activity.getString(R.string.local_games_settings_core_components)));
            assertSelectedCategory(activity, activity.getString(R.string.settings_input_output));
            assertNull(((Toolbar) activity.findViewById(R.id.local_games_toolbar)).getNavigationIcon());
            screenshot(activity, "settings-input-output-landscape.png", 800, 420);
        }
    }

    @Test public void logsAndAdvancedStayLastInBothSettingsLayouts() {
        try (ActivityController<LocalGamesActivity> host = launch(settings())) {
            LocalGamesActivity activity = host.get();
            assertSettingsOrder(activity, (ViewGroup) categories(activity));
            rotate(host, false);
            activity = host.get();
            assertSettingsOrder(activity, (ViewGroup) menu(activity));
            click(menu(activity), activity.getString(R.string.settings_advanced));
            assertNotNull(find(menu(activity), activity.getString(R.string.ui_keep_screen_on)));
        }
    }

    private static void assertSettingsOrder(LocalGamesActivity activity, ViewGroup rows) {
        int[] titles = {R.string.settings_input_output, R.string.local_games_settings_core_components,
            R.string.ide_agent, R.string.settings_logs, R.string.settings_advanced};
        assertEquals(titles.length, rows.getChildCount());
        for (int i = 0; i < titles.length; i++) {
            assertSame(clickable(rows, activity.getString(titles[i])), rows.getChildAt(i));
        }
    }

    @Test public void categoriesAndDeeperPagesKeepSelectionAndBackDoesNotLoop() {
        try (ActivityController<LocalGamesActivity> host = launch(settings())) {
            LocalGamesActivity activity = host.get();
            click(categories(activity), activity.getString(R.string.settings_input_output));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode)));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_builtin_settings));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_display_mode)));
            assertSelectedCategory(activity, activity.getString(R.string.settings_input_output));
            screenshot(activity, "settings-keyboard-landscape.png", 800, 420);
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode)));
            click(categories(activity), activity.getString(R.string.local_games_settings_core_components));
            click(menu(activity), activity.getString(R.string.collection_mode_proot));
            assertNotNull(find(menu(activity), activity.getString(R.string.local_games_environment_restore_from_file)));
            assertSelectedCategory(activity, activity.getString(R.string.local_games_settings_core_components));
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNotNull(find(menu(activity), activity.getString(R.string.collection_mode_native)));
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_library_page).getVisibility());
            assertFalse(activity.isFinishing());
            assertEmbedded(activity, R.id.local_games_library_toolbar, 800);
        }
    }

    @Test public void directKeyboardEntrySurvivesRotationAndRecreationAndStillFinishes() {
        Intent target = LocalGamesActivity.keyboardSettingsIntent(RuntimeEnvironment.getApplication());
        try (ActivityController<LocalGamesActivity> host = launch(target)) {
            LocalGamesActivity activity = host.get();
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_builtin_settings));
            rotate(host, false);
            assertEquals(View.GONE, host.get().findViewById(R.id.local_games_settings_categories_scroll).getVisibility());
            assertNotNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_display_mode)));
            rotate(host, true);
            host.recreate();
            activity = host.get();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_settings_categories_scroll).getVisibility());
            assertSelectedCategory(activity, activity.getString(R.string.settings_input_output));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_display_mode)));
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode)));
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertTrue(activity.isFinishing());
        }
    }

    @Test public void environmentIntentChoosesRightPaneAndRefreshKeepsItsPage() throws Exception {
        Intent target = settings().putExtra(LocalGamesActivity.EXTRA_CORE_BACKEND, "rootfs_proot");
        try (ActivityController<LocalGamesActivity> host = launch(target)) {
            LocalGamesActivity activity = host.get();
            assertNotNull(find(menu(activity), activity.getString(R.string.local_games_environment_restore_from_file)));
            assertSelectedCategory(activity, activity.getString(R.string.local_games_settings_core_components));
            java.lang.reflect.Method refresh = LocalGamesActivity.class.getDeclaredMethod("renderSettingsMenu");
            refresh.setAccessible(true);
            refresh.invoke(activity);
            assertNotNull(find(menu(activity), activity.getString(R.string.local_games_environment_restore_from_file)));
            host.recreate();
            assertNotNull(find(menu(host.get()), host.get().getString(R.string.local_games_environment_restore_from_file)));
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h260dp-land-mdpi")
    public void independentScrollSurvivesRefreshCategorySwitchAndRecreation() throws Exception {
        try (ActivityController<LocalGamesActivity> host = launch(settings())) {
            LocalGamesActivity activity = host.get();
            click(categories(activity), activity.getString(R.string.settings_advanced));
            layout(activity, 800, 260);
            ScrollView right = activity.findViewById(R.id.local_games_settings_details_scroll);
            ScrollView left = activity.findViewById(R.id.local_games_settings_categories_scroll);
            right.scrollTo(0, 90);
            int saved = right.getScrollY();
            assertTrue(saved > 0);
            assertEquals(0, left.getScrollY());
            java.lang.reflect.Method refresh = LocalGamesActivity.class.getDeclaredMethod("renderSettingsMenu");
            refresh.setAccessible(true);
            refresh.invoke(activity);
            layout(activity, 800, 260);
            assertEquals(saved, right.getScrollY());
            click(categories(activity), activity.getString(R.string.settings_input_output));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
            layout(activity, 800, 260);
            assertEquals(0, right.getScrollY());
            click(categories(activity), activity.getString(R.string.settings_advanced));
            layout(activity, 800, 260);
            assertEquals(saved, right.getScrollY());
            host.recreate();
            activity = host.get();
            layout(activity, 800, 260);
            assertEquals(saved, ((ScrollView) activity.findViewById(R.id.local_games_settings_details_scroll)).getScrollY());
        }
    }

    @Test public void wineNavigationMovesBetweenToolbarShellAndBottomWithoutDuplicates() {
        try (ActivityController<LocalGamesActivity> host = launch(new Intent())) {
            LocalGamesActivity activity = host.get();
            assertEmbedded(activity, R.id.local_games_library_toolbar, 800);
            screenshot(activity, "wine-landscape.png", 800, 420);
            // Same six tabs, now scrolled inside the remaining narrow toolbar space.
            assertEmbedded(activity, R.id.local_games_library_toolbar, 420);
            screenshot(activity, "wine-narrow-landscape.png", 420, 300);
            clickTab(activity, R.id.local_games_top_tab_settings);
            assertEmbedded(activity, R.id.local_games_toolbar, 800);
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_top_tabs).getVisibility());
            clickTab(activity, R.id.local_games_top_tab_library);
            for (int i = 0; i < 2; i++) {
                rotate(host, false);
                activity = host.get();
                assertEquals(View.GONE, activity.findViewById(R.id.local_games_top_tabs).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_navigation).getVisibility());
                rotate(host, true);
                activity = host.get();
                assertEmbedded(activity, R.id.local_games_library_toolbar, 800);
            }
            RootTabPreference.IDE.setEnabled(activity, false);
            // Returning from Settings refreshes preferences and reuses the original tab views.
            clickTab(activity, R.id.local_games_top_tab_settings);
            clickTab(activity, R.id.local_games_top_tab_library);
            assertEquals(View.GONE, activity.findViewById(R.id.local_games_top_tab_ide).getVisibility());
            assertEmbedded(activity, R.id.local_games_library_toolbar, 800);
        }
    }

    @Test public void desktopUsesTheSameCompactToolbarAndKeepsSelectedTabVisible() throws Exception {
        prepare();
        try (ActivityController<DesktopActivity> host = Robolectric.buildActivity(DesktopActivity.class)) {
            host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            host.setup().visible();
            assertEmbedded(host.get(), R.id.desktop_toolbar, 420);
            View selected = host.get().findViewById(R.id.local_games_top_tab_desktop);
            assertTrue(selected.isSelected());
            HorizontalScrollView scroll = (HorizontalScrollView) selected.getParent().getParent();
            assertTrue(selected.getRight() <= scroll.getScrollX() + scroll.getWidth());
            ViewGroup cards = host.get().findViewById(R.id.desktop_items);
            for (int i = 0; i < 100 && cards.getChildCount() == 0; i++) {
                Thread.sleep(10);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16));
            }
            screenshot(host.get(), "desktop-landscape.png", 800, 420);
            assertCardGap(host.get(), R.id.desktop_toolbar, R.id.desktop_items);
        }
    }

    @Test public void largeFontKeepsSettingsAndCollectionControlsInsideNarrowWindow() throws Exception {
        try (ActivityController<LocalGamesActivity> host = launch(settings())) {
            Configuration config = new Configuration(host.get().getResources().getConfiguration());
            config.fontScale = 1.6f;
            config.screenWidthDp = 600;
            config.screenHeightDp = 320;
            host.configurationChange(config);
            LocalGamesActivity activity = host.get();
            layout(activity, 600, 320);
            View left = activity.findViewById(R.id.local_games_settings_categories_scroll);
            View right = activity.findViewById(R.id.local_games_settings_details_scroll);
            assertTrue(left.getRight() <= right.getLeft());
            assertTrue(right.getRight() <= 600);
            click(categories(activity), activity.getString(R.string.local_games_settings_core_components));
            assertSelectedCategory(activity, activity.getString(R.string.local_games_settings_core_components));
            screenshot(activity, "settings-large-font-landscape.png", 600, 320);
            activity.getOnBackPressedDispatcher().onBackPressed();
            assertEmbedded(activity, R.id.local_games_library_toolbar, 600);
            // The requested 8dp gap is the loaded content state; while the asynchronous
            // inventory is loading its visible progress row legitimately occupies 4dp.
            for (int i = 0; i < 100 && activity.findViewById(R.id.local_games_library_loading)
                    .getVisibility() != View.GONE; i++) {
                Thread.sleep(10);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16));
            }
            assertEquals(View.GONE, activity.findViewById(R.id.local_games_library_loading).getVisibility());
            screenshot(activity, "wine-large-font-landscape.png", 600, 420);
            assertCardGap(activity, R.id.local_games_library_toolbar, R.id.local_games_library_items);
        }
    }

    private static void assertCardGap(android.app.Activity activity, int toolbarId, int gridId) {
        View toolbar = activity.findViewById(toolbarId);
        ViewGroup grid = activity.findViewById(gridId);
        assertTrue(grid.getChildCount() > 0);
        // Use the common content coordinate system: Robolectric can detach the window while
        // applying font configuration, where getLocationOnScreen returns (0, 0) for both views.
        ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        Rect toolbarAt = new Rect(0, 0, toolbar.getWidth(), toolbar.getHeight());
        Rect cardAt = new Rect();
        root.offsetDescendantRectToMyCoords(toolbar, toolbarAt);
        root.offsetDescendantRectToMyCoords(grid.getChildAt(0), cardAt);
        assertEquals("first card starts 8dp below toolbar", 8, cardAt.top - toolbarAt.bottom);
    }

    private void assertEmbedded(android.app.Activity activity, int toolbarId, int width) {
        layout(activity, width, 420);
        Toolbar toolbar = activity.findViewById(toolbarId);
        LinearLayout tabs = activity.findViewById(R.id.local_games_top_tabs);
        assertTrue(tabs.getParent() instanceof HorizontalScrollView);
        HorizontalScrollView scroll = (HorizontalScrollView) tabs.getParent();
        assertSame(toolbar, scroll.getParent());
        assertEquals("toolbar must fit the tested window", width, toolbar.getWidth());
        assertEquals(56, toolbar.getHeight());
        assertEquals(56, tabs.getHeight());
        assertEquals(View.GONE, activity.findViewById(R.id.local_games_navigation).getVisibility());
        assertEquals(48, activity.findViewById(R.id.local_games_top_tab_settings).getWidth());
        assertEquals(1, count(activity.getWindow().getDecorView(), R.id.local_games_top_tabs));
        ActionMenuView actions = null;
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            if (toolbar.getChildAt(i) instanceof ActionMenuView) actions = (ActionMenuView) toolbar.getChildAt(i);
        }
        assertNotNull(actions);
        assertTrue("navigation/action overlap", scroll.getRight() <= actions.getLeft());
        assertTrue(scroll.getWidth() >= 48);
        assertTrue(actions.getWidth() > 0);
    }

    private static void rotate(ActivityController<LocalGamesActivity> host, boolean landscape) {
        Configuration config = new Configuration(host.get().getResources().getConfiguration());
        config.orientation = landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        config.screenWidthDp = landscape ? 800 : 420;
        config.screenHeightDp = landscape ? 420 : 800;
        host.configurationChange(config);
    }

    private static void layout(android.app.Activity activity, int width, int height) {
        activity.getWindow().setLayout(width, height);
        View root = activity.getWindow().getDecorView();
        for (int i = 0; i < 3; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
            root.getViewTreeObserver().dispatchOnPreDraw();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        // A background inventory result can replace card children during the final idle.
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        root.getViewTreeObserver().dispatchOnPreDraw();
    }

    private static void screenshot(android.app.Activity activity, String name, int width, int height) {
        layout(activity, width, height);
        String dir = System.getProperty("compact.layout.evidence");
        if (dir == null) return;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        activity.getWindow().getDecorView().draw(new Canvas(bitmap));
        File file = new File(dir, name);
        file.getParentFile().mkdirs();
        try (FileOutputStream output = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        finally { bitmap.recycle(); }
    }

    private static View menu(LocalGamesActivity activity) { return activity.findViewById(R.id.local_games_settings_menu); }
    private static View categories(LocalGamesActivity activity) { return activity.findViewById(R.id.local_games_settings_categories); }
    private static void assertSelectedCategory(LocalGamesActivity activity, String label) {
        View item = clickable(categories(activity), label);
        assertTrue(label + " should stay selected", item.isSelected());
    }
    private static TextView find(View root, String text) {
        if (root instanceof TextView && text.contentEquals(((TextView) root).getText())) return (TextView) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            TextView found = find(((ViewGroup) root).getChildAt(i), text);
            if (found != null) return found;
        }
        return null;
    }
    private static View clickable(View root, String text) {
        View target = find(root, text);
        assertNotNull("missing item: " + text, target);
        while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
        return target;
    }
    private static void click(View root, String text) { assertTrue(clickable(root, text).performClick()); }
    private static void clickTab(LocalGamesActivity activity, int id) { assertTrue(activity.findViewById(id).performClick()); }
    private static int count(View view, int id) {
        int total = view.getId() == id ? 1 : 0;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) total += count(((ViewGroup) view).getChildAt(i), id);
        return total;
    }
}
