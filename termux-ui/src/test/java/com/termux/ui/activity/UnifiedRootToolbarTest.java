package com.termux.ui.activity;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.ActionMenuView;
import androidx.appcompat.widget.Toolbar;

import com.termux.ui.R;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.ide.IdeWelcomeView;
import com.termux.ui.platform.IdePreference;
import com.termux.ui.platform.RootTabPreference;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w800dp-h420dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class UnifiedRootToolbarTest {
    @Before public void prepare() {
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        for (RootTabPreference tab : RootTabPreference.values()) tab.setEnabled(app, true);
        IdePreference.setEnabled(app, true);
    }

    @Test public void settingsSharesOneToolbarAndContentStartsImmediatelyBelowIt() throws Exception {
        Intent intent = new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
        try (ActivityController<LocalGamesActivity> host = launch(LocalGamesActivity.class, intent)) {
            LocalGamesActivity activity = host.get();
            assertMerged(activity, R.id.local_games_toolbar, 800);
            assertEquals(View.GONE, activity.findViewById(R.id.local_games_library_toolbar).getVisibility());
            assertEquals(bounds(activity, R.id.local_games_toolbar).bottom,
                bounds(activity, R.id.local_games_settings_page).top);
            assertEquals(bounds(activity, R.id.local_games_settings_categories_scroll).top,
                bounds(activity, R.id.local_games_settings_details_scroll).top);
            screenshot(activity, "settings-merged-landscape.png");
            Method open = LocalGamesActivity.class.getDeclaredMethod("openSettingsPage", com.termux.ui.data.SettingsPage.class);
            open.setAccessible(true);
            open.invoke(activity, com.termux.ui.data.SettingsPage.BUILTIN_KEYBOARD);
            assertMerged(activity, R.id.local_games_toolbar, 420);
            assertNotNull(((Toolbar) activity.findViewById(R.id.local_games_toolbar)).getNavigationIcon());
        }
    }

    @Test public void browserMergesToolsKeepsSmallPathAndDoesNotRestoreFixedTitle() throws Exception {
        try (ActivityController<GameFileManagerActivity> host = launch(GameFileManagerActivity.class, new Intent())) {
            GameFileManagerActivity activity = host.get();
            assertMerged(activity, R.id.local_game_file_manager_toolbar, 800);
            Toolbar toolbar = activity.findViewById(R.id.local_game_file_manager_toolbar);
            assertTrue(toolbar.getTitle() == null || toolbar.getTitle().length() == 0);
            File directory = new GameStoragePaths(activity.getFilesDir()).getImportedGamesDirectory();
            Method show = GameFileManagerActivity.class.getDeclaredMethod("showLocal", File.class);
            show.setAccessible(true);
            show.invoke(activity, directory);
            TextView path = activity.findViewById(R.id.local_game_file_manager_location);
            assertEquals(directory.getCanonicalPath(), path.getText().toString());
            assertMerged(activity, R.id.local_game_file_manager_toolbar, 420);
            assertEquals(bounds(activity, R.id.local_game_file_manager_toolbar).bottom,
                bounds(activity, R.id.local_game_file_manager_location).top);
            screenshot(activity, "files-merged-landscape.png");
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.local_games_action_refresh_directory, 0));
            assertTrue(toolbar.getTitle() == null || toolbar.getTitle().length() == 0);
            toolbar.getMenu().performIdentifierAction(R.id.browser_select, 0);
            assertEquals(activity.getString(R.string.browser_selected_count, 0), toolbar.getTitle());
            assertMerged(activity, R.id.local_game_file_manager_toolbar, 420);
            TextView count = null;
            for (int i = 0; i < toolbar.getChildCount(); i++) {
                View child = toolbar.getChildAt(i);
                if (child instanceof TextView && toolbar.getTitle().equals(((TextView) child).getText())) {
                    count = (TextView) child;
                }
            }
            assertNotNull(count);
            assertTrue("selection count must actually have visible space: " + count.getWidth() + "x" + count.getHeight(),
                count.getWidth() > 0 && count.getHeight() > 0);
            assertEquals("the number must not be ellipsized", 0, count.getLayout().getEllipsisCount(0));
            screenshot(activity, "files-selection-landscape.png");
            toolbar.getMenu().performIdentifierAction(R.id.browser_cancel_selection, 0);
            assertTrue(toolbar.getTitle() == null || toolbar.getTitle().length() == 0);
            Configuration portrait = new Configuration(activity.getResources().getConfiguration());
            portrait.orientation = Configuration.ORIENTATION_PORTRAIT;
            portrait.screenWidthDp = 420; portrait.screenHeightDp = 800;
            host.configurationChange(portrait);
            activity = host.get();
            layout(activity, 420, 800);
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_navigation).getVisibility());
            assertEquals(View.GONE, activity.findViewById(R.id.ui_navigation_toolbar).getVisibility());
            Configuration landscape = new Configuration(portrait);
            landscape.orientation = Configuration.ORIENTATION_LANDSCAPE;
            landscape.screenWidthDp = 800; landscape.screenHeightDp = 420;
            host.configurationChange(landscape);
            activity = host.get();
            assertMerged(activity, R.id.local_game_file_manager_toolbar, 800);
            toolbar = activity.findViewById(R.id.local_game_file_manager_toolbar);
            assertTrue(toolbar.getTitle() == null || toolbar.getTitle().length() == 0);
            assertEquals(directory.getCanonicalPath(), ((TextView) activity.findViewById(
                R.id.local_game_file_manager_location)).getText().toString());
        }
    }

    @Test public void ideWelcomeUsesItsToolbarWithoutASecondNavigationRow() {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            assertMerged(host.get(), R.id.ide_root_toolbar, 800);
            assertWelcomeStartsBelowToolbar(host.get());
            screenshot(host.get(), "ide-welcome-wide-landscape.png");
            assertMerged(host.get(), R.id.ide_root_toolbar, 420);
            assertWelcomeStartsBelowToolbar(host.get());
            screenshot(host.get(), "ide-merged-landscape.png");
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w420dp-h1000dp-port-mdpi")
    public void portraitIdeWelcomeStartsAtTheTopWithEmptyOrRecentProjects() {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            IdeActivity activity = host.get();
            layout(activity, 420, 1000);
            for (boolean hasProjects : new boolean[]{false, true}) {
                welcome(activity.findViewById(android.R.id.content)).setProjects(hasProjects
                    ? java.util.Collections.singletonList(new File(activity.getFilesDir(), "RecentProject"))
                    : java.util.Collections.emptyList());
                layout(activity, 420, 1000);
                assertPortraitWelcomeCompact(activity);
            }
            screenshot(activity, "ide-welcome-compact-portrait.png");
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w420dp-h900dp-port-mdpi")
    public void portraitIdeWelcomeRestoresItsTopAfterPreferencesAndTasks() throws Exception {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            IdeActivity activity = host.get();
            for (String page : new String[]{"showPreferences", "showTask"}) {
                Method show = IdeActivity.class.getDeclaredMethod(page);
                show.setAccessible(true);
                show.invoke(activity);
                layout(activity, 420, 900);
                View toolbar = activity.findViewById(R.id.ide_root_toolbar);
                assertEquals("subpages retain their title toolbar", View.VISIBLE, toolbar.getVisibility());
                assertTrue("subpage toolbar keeps its content height", toolbar.getHeight() > 0);
                activity.getOnBackPressedDispatcher().onBackPressed();
                layout(activity, 420, 900);
                assertPortraitWelcomeCompact(activity);
            }
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w420dp-h900dp-port-mdpi")
    public void ideWelcomeKeepsCompactPortraitAndMergedLandscapeAfterRecreation() {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            Configuration landscape = new Configuration(host.get().getResources().getConfiguration());
            landscape.orientation = Configuration.ORIENTATION_LANDSCAPE;
            landscape.screenWidthDp = 900; landscape.screenHeightDp = 420;
            host.configurationChange(landscape);
            assertMerged(host.get(), R.id.ide_root_toolbar, 900);
            assertWelcomeStartsBelowToolbar(host.get());
            Configuration portrait = new Configuration(landscape);
            portrait.orientation = Configuration.ORIENTATION_PORTRAIT;
            portrait.screenWidthDp = 420; portrait.screenHeightDp = 900;
            host.configurationChange(portrait);
            host.recreate();
            layout(host.get(), 420, 900);
            assertPortraitWelcomeCompact(host.get());
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-port-mdpi")
    public void narrowPortraitIdeWelcomeKeepsLargeFontActionsReachable() {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            Configuration config = new Configuration(host.get().getResources().getConfiguration());
            config.fontScale = 1.6f;
            host.configurationChange(config);
            IdeActivity activity = host.get();
            layout(activity, 320, 640);
            assertPortraitWelcomeCompact(activity);
            assertWelcomeActionsScrollable(activity);
            screenshot(activity, "ide-welcome-compact-portrait-large-font.png");
        }
    }

    private void assertPortraitWelcomeCompact(IdeActivity activity) {
        View toolbar = activity.findViewById(R.id.ide_root_toolbar);
        ViewGroup page = (ViewGroup) toolbar.getParent();
        IdeWelcomeView welcome = welcome(page);
        assertNotNull(welcome);
        Rect first = new Rect();
        welcome.getChildAt(0).getDrawingRect(first);
        page.offsetDescendantRectToMyCoords(welcome.getChildAt(0), first);
        int expectedGap = Math.round(8 * activity.getResources().getDisplayMetrics().density);
        System.out.println("Portrait IDE gap below toolbar=" + (first.top - toolbar.getBottom())
            + ", preserved toolbar height=" + toolbar.getHeight());
        assertEquals("portrait welcome starts directly below the preserved toolbar", toolbar.getBottom() + expectedGap, first.top);
        assertEquals("portrait toolbar remains visible as requested", View.VISIBLE, toolbar.getVisibility());
        assertEquals("portrait toolbar retains its original row height", Math.round(56 * activity.getResources().getDisplayMetrics().density), toolbar.getHeight());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_navigation).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.ui_navigation_toolbar).getVisibility());
    }

    @Test public void ideWelcomeReturnsToTheTopAfterToolsAndTasksEvenInATallWindow() throws Exception {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            IdeActivity activity = host.get();
            for (String page : new String[]{"showPreferences", "showTask"}) {
                Method show = IdeActivity.class.getDeclaredMethod(page);
                show.setAccessible(true);
                show.invoke(activity);
                activity.getOnBackPressedDispatcher().onBackPressed();
                layout(activity, 800, 900);
                assertWelcomeStartsBelowToolbar(activity);
            }
        }
    }

    @Test public void ideWelcomeWithLargeFontsKeepsItsTopAndAllActionsScrollable() {
        try (ActivityController<IdeActivity> host = launch(IdeActivity.class, new Intent())) {
            IdeActivity activity = host.get();
            Configuration config = new Configuration(activity.getResources().getConfiguration());
            config.fontScale = 1.6f;
            config.screenWidthDp = 420;
            config.screenHeightDp = 320;
            host.configurationChange(config);
            activity = host.get();
            layout(activity, 420, 320);
            assertWelcomeStartsBelowToolbar(activity);
            assertWelcomeActionsScrollable(activity);
            screenshot(activity, "ide-welcome-large-font-landscape.png");
        }
    }

    private void assertWelcomeActionsScrollable(IdeActivity activity) {
        IdeWelcomeView welcome = welcome(activity.findViewById(android.R.id.content));
        for (int label : new int[]{R.string.ide_new_project, R.string.ide_open_project,
                R.string.ide_import_project, R.string.ide_git_clone, R.string.ide_preferences}) {
            java.util.ArrayList<View> matches = new java.util.ArrayList<>();
            welcome.findViewsWithText(matches, activity.getString(label), View.FIND_VIEWS_WITH_TEXT);
            assertFalse("welcome action must be retained", matches.isEmpty());
            View action = matches.get(0);
            assertTrue(action.getHeight() >= 48);
            assertTrue(action.getWidth() > 0);
            action.requestRectangleOnScreen(new Rect(0, 0, action.getWidth(), action.getHeight()), true);
            Rect visible = new Rect();
            assertTrue("each action must be reachable by scrolling", action.getGlobalVisibleRect(visible));
            assertEquals("the scrolled action must not be clipped vertically", action.getHeight(), visible.height());
        }
    }

    private void assertWelcomeStartsBelowToolbar(IdeActivity activity) {
        IdeWelcomeView welcome = welcome(activity.findViewById(android.R.id.content));
        assertNotNull(welcome);
        Rect firstContent = new Rect();
        View firstColumn = welcome.getChildAt(0);
        firstColumn.getDrawingRect(firstContent);
        ((ViewGroup) activity.getWindow().getDecorView()).offsetDescendantRectToMyCoords(firstColumn, firstContent);
        int expectedGap = Math.round(8 * activity.getResources().getDisplayMetrics().density);
        assertEquals("welcome content must follow the merged toolbar without a blank row",
            bounds(activity, R.id.ide_root_toolbar).bottom + expectedGap, firstContent.top);
    }

    private IdeWelcomeView welcome(View view) {
        if (view instanceof IdeWelcomeView) return (IdeWelcomeView) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            IdeWelcomeView found = welcome(((ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    @Test public void pagesWithoutTopActionsUseTheSameSharedToolbar() {
        try (ActivityController<RootTabFirstFrameTest.RootActivity> host =
                launch(RootTabFirstFrameTest.RootActivity.class, new Intent())) {
            RootTabFirstFrameTest.RootActivity activity = host.get();
            layout(activity, 800, 420);
            Toolbar toolbar = activity.findViewById(R.id.ui_navigation_toolbar);
            View tabs = activity.findViewById(R.id.local_games_top_tabs);
            assertEquals(View.VISIBLE, toolbar.getVisibility());
            assertEquals(56, toolbar.getHeight());
            assertSame(toolbar, tabs.getParent().getParent());
            assertEquals(toolbar.getHeight(), tabs.getHeight());
        }
    }

    private <T extends Activity> ActivityController<T> launch(Class<T> type, Intent intent) {
        ActivityController<T> controller = Robolectric.buildActivity(type, intent);
        controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        return controller.setup().visible();
    }

    private void assertMerged(Activity activity, int toolbarId, int width) {
        layout(activity, width, 420);
        Toolbar toolbar = activity.findViewById(toolbarId);
        View tabs = activity.findViewById(R.id.local_games_top_tabs);
        assertTrue(tabs.getParent() instanceof HorizontalScrollView);
        HorizontalScrollView scroll = (HorizontalScrollView) tabs.getParent();
        assertSame(toolbar, scroll.getParent());
        assertEquals(56, toolbar.getHeight());
        assertEquals(56, tabs.getHeight());
        assertEquals(View.GONE, activity.findViewById(R.id.local_games_navigation).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.ui_navigation_toolbar).getVisibility());
        assertTrue("navigation retains at least one touch target", scroll.getWidth() >= 48);
        for (int i = 0; i < ((ViewGroup) tabs).getChildCount(); i++) {
            View tab = ((ViewGroup) tabs).getChildAt(i);
            if (tab.isSelected() && tab.getVisibility() == View.VISIBLE) {
                assertTrue("selected root tab must be visible", tab.getLeft() >= scroll.getScrollX()
                    && tab.getRight() <= scroll.getScrollX() + scroll.getWidth());
            }
        }
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            if (toolbar.getChildAt(i) instanceof ActionMenuView && toolbar.getChildAt(i).getWidth() > 0) {
                assertTrue("navigation and actions must not overlap", scroll.getRight() <= toolbar.getChildAt(i).getLeft());
            }
        }
    }

    private Rect bounds(Activity activity, int id) {
        View view = activity.findViewById(id);
        Rect bounds = new Rect(0, 0, view.getWidth(), view.getHeight());
        ((ViewGroup) activity.getWindow().getDecorView()).offsetDescendantRectToMyCoords(view, bounds);
        return bounds;
    }

    private void layout(Activity activity, int width, int height) {
        View root = activity.getWindow().getDecorView();
        for (int i = 0; i < 3; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            forceLayout(root);
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
            root.getViewTreeObserver().dispatchOnPreDraw();
        }
    }

    private void forceLayout(View view) {
        view.forceLayout();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) forceLayout(group.getChildAt(i));
        }
    }

    private void screenshot(Activity activity, String name) {
        String directory = System.getProperty("unified.toolbar.evidence");
        if (directory == null) return;
        View view = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        File target = new File(directory, name);
        target.getParentFile().mkdirs();
        try (FileOutputStream output = new FileOutputStream(target)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        } finally {
            bitmap.recycle();
        }
    }
}
