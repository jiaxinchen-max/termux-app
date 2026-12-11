package com.termux.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.view.Menu;
import androidx.appcompat.view.menu.MenuBuilder;
import org.robolectric.util.ReflectionHelpers;
import java.util.concurrent.ExecutorService;
import android.widget.ScrollView;
import com.termux.ui.R;
import com.termux.ui.ide.IdeProjectCapabilities;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeWorkspaceToolbarTest {
    @Test public void algorithmNotebookHasItsOwnRailEntryWithoutChangingOtherProjects() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get(); activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            SharedPreferences preferences = activity.getSharedPreferences("termux_ide", 0);
            preferences.edit().clear().putString("workspace_shortcuts", "FILES,TERMINAL").commit();
            IdeWorkspaceToolbar toolbar = new IdeWorkspaceToolbar(activity, a -> true, a -> false, a -> {}, () -> {}, () -> {});
            toolbar.setCapabilities(IdeProjectCapabilities.LINUX_JAVA);
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.PRACTICE));
            toolbar.setAlgorithm(true); assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.PRACTICE));
            toolbar.setAlgorithm(false); assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.PRACTICE));
            assertEquals("FILES,TERMINAL", preferences.getString("workspace_shortcuts", ""));
            String defaults = "FILES,PROJECT_SEARCH,OUTLINE,BUILD,GRADLE_TASKS,TERMINAL,BUILD_LOG,RUN_LOGS";
            preferences.edit().putString("workspace_shortcuts", defaults).commit();
            IdeWorkspaceToolbar full = new IdeWorkspaceToolbar(activity, a -> true, a -> false, a -> {}, () -> {}, () -> {});
            full.setAlgorithm(true);
            for (IdeProjectCapabilities kind : new IdeProjectCapabilities[]{IdeProjectCapabilities.LINUX_JAVA, IdeProjectCapabilities.LINUX_NATIVE}) {
                full.setCapabilities(kind);
                ViewGroup shortcuts = (ViewGroup) ((ScrollView) full.findViewById(R.id.ide_workspace_shortcuts)).getChildAt(0);
                assertEquals(8, shortcuts.getChildCount());
                assertTrue(full.isPinned(IdeWorkspaceToolbar.Action.PRACTICE));
                assertTrue(full.isPinned(IdeWorkspaceToolbar.Action.TERMINAL));
                assertTrue(full.isPinned(IdeWorkspaceToolbar.Action.BUILD_LOG));
            }
            assertEquals(defaults, preferences.getString("workspace_shortcuts", ""));
        }
    }
    @Test public void linuxGetsPaneNavigationWithoutExecutionOrOverwritingAndroidShortcuts() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            SharedPreferences preferences=activity.getSharedPreferences("termux_ide",0);
            preferences.edit().clear().putString("workspace_shortcuts","FILES,BUILD,GRADLE_TASKS,RUN_LOGS").commit();
            List<IdeWorkspaceToolbar.Action> calls=new ArrayList<>();
            IdeWorkspaceToolbar toolbar=new IdeWorkspaceToolbar(activity,action->true,action->false,calls::add,()->{},()->{});
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));
            toolbar.setCapabilities(IdeProjectCapabilities.LINUX_NATIVE);
            assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN_PANEL));assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.DEBUG_PANEL));
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.STOP));
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));
            ViewGroup shortcuts=(ViewGroup)((ScrollView)toolbar.findViewById(R.id.ide_workspace_shortcuts)).getChildAt(0);
            for(int i=0;i<shortcuts.getChildCount();i++)if(activity.getString(R.string.ide_linux_program).contentEquals(shortcuts.getChildAt(i).getContentDescription()))shortcuts.getChildAt(i).performClick();
            assertEquals(Arrays.asList(IdeWorkspaceToolbar.Action.RUN_PANEL),calls);
            toolbar.setCapabilities(IdeProjectCapabilities.ANDROID);
            assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));
            assertEquals("FILES,BUILD,GRADLE_TASKS,RUN_LOGS",preferences.getString("workspace_shortcuts",""));
        }
    }
    @Test public void debugIsAvailableOnlyForLinuxAndCannotLeakThroughTheAndroidMenu() {
        IdeActivity activity=Robolectric.buildActivity(IdeActivity.class).get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        try {
            SharedPreferences preferences=activity.getSharedPreferences("termux_ide",0);
            String original="FILES,BUILD,GRADLE_TASKS,RUN_LOGS";
            preferences.edit().clear().putString("workspace_shortcuts",original).commit();
            IdeWorkspaceToolbar toolbar=new IdeWorkspaceToolbar(activity,action->true,action->false,action->{},()->{},()->{});
            ReflectionHelpers.setField(activity,"workspaceToolbar",toolbar);
            for(boolean linux:new boolean[]{false,true,false,true,false}) {
                ReflectionHelpers.setField(activity,"linuxWorkspace",linux);
                IdeProjectCapabilities kind=linux?IdeProjectCapabilities.LINUX_JAVA:IdeProjectCapabilities.ANDROID;
                ReflectionHelpers.setField(activity,"projectCapabilities",kind);toolbar.setCapabilities(kind);
                assertEquals(linux,toolbar.isPinned(IdeWorkspaceToolbar.Action.DEBUG_PANEL));
                assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.DEBUG));
                boolean enabled=ReflectionHelpers.callInstanceMethod(activity,"canRunWorkspaceAction",
                    ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,IdeWorkspaceToolbar.Action.DEBUG));
                assertEquals(linux,enabled);
                if(!linux) {
                    Menu menu=new MenuBuilder(activity);
                    ReflectionHelpers.callInstanceMethod(activity,"addActions",ReflectionHelpers.ClassParameter.from(Menu.class,menu),ReflectionHelpers.ClassParameter.from(boolean.class,true));
                    assertNull(menu.findItem(IdeWorkspaceToolbar.Action.DEBUG.ordinal()));
                    ReflectionHelpers.callInstanceMethod(activity,"runWorkspaceAction",ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,IdeWorkspaceToolbar.Action.DEBUG));
                    assertNull(ReflectionHelpers.getField(activity,"debugPanel"));
                    assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));
                }
                assertEquals(original,preferences.getString("workspace_shortcuts",""));
            }
        }finally{io.shutdownNow();}
    }
    @Test public void legacyBuildPinsBecomeOneUsableBuildShortcutWithoutLosingOtherPins() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            SharedPreferences preferences = activity.getSharedPreferences("termux_ide", Context.MODE_PRIVATE);
            for (String stored : Arrays.asList("FILES,BUILD_ACTIONS,GRADLE_TASKS", "FILES,BUILD,BUILD_ACTIONS,GRADLE_TASKS")) {
                preferences.edit().clear().putString("workspace_shortcuts", stored).commit();
                List<IdeWorkspaceToolbar.Action> calls = new ArrayList<>();
                IdeWorkspaceToolbar toolbar = new IdeWorkspaceToolbar(activity, action -> true, action -> false,
                    calls::add, () -> {}, () -> {});
                assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.BUILD));
                assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.FILES));
                assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));
                assertEquals("FILES,BUILD,GRADLE_TASKS", preferences.getString("workspace_shortcuts", ""));
                ScrollView scroll = toolbar.findViewById(R.id.ide_workspace_shortcuts);
                ViewGroup shortcuts = (ViewGroup) scroll.getChildAt(0);
                int buildCount = 0;
                for (int i = 0; i < shortcuts.getChildCount(); i++) {
                    if (activity.getString(R.string.ide_build).contentEquals(shortcuts.getChildAt(i).getContentDescription())) {
                        buildCount++;
                        shortcuts.getChildAt(i).performClick();
                    }
                }
                assertEquals(1, buildCount);
                assertEquals(Arrays.asList(IdeWorkspaceToolbar.Action.BUILD), calls);
            }
        }
    }
}
