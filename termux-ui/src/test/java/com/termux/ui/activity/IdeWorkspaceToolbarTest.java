package com.termux.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.widget.ScrollView;
import com.termux.ui.R;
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
    @Test public void linuxGetsRunAndStopWithoutOverwritingAndroidShortcuts() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            SharedPreferences preferences=activity.getSharedPreferences("termux_ide",0);
            preferences.edit().clear().putString("workspace_shortcuts","FILES,BUILD,GRADLE_TASKS,RUN_LOGS").commit();
            List<IdeWorkspaceToolbar.Action> calls=new ArrayList<>();
            IdeWorkspaceToolbar toolbar=new IdeWorkspaceToolbar(activity,action->true,action->false,calls::add,()->{},()->{});
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));
            toolbar.setLinuxProject(true);
            assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.STOP));
            assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));
            ViewGroup shortcuts=(ViewGroup)((ScrollView)toolbar.findViewById(R.id.ide_workspace_shortcuts)).getChildAt(0);
            for(int i=0;i<shortcuts.getChildCount();i++)if(activity.getString(R.string.ide_linux_run).contentEquals(shortcuts.getChildAt(i).getContentDescription()))shortcuts.getChildAt(i).performClick();
            assertEquals(Arrays.asList(IdeWorkspaceToolbar.Action.RUN),calls);
            toolbar.setLinuxProject(false);
            assertTrue(toolbar.isPinned(IdeWorkspaceToolbar.Action.GRADLE_TASKS));assertFalse(toolbar.isPinned(IdeWorkspaceToolbar.Action.RUN));
            assertEquals("FILES,BUILD,GRADLE_TASKS,RUN_LOGS",preferences.getString("workspace_shortcuts",""));
        }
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
