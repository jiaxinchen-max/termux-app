package com.termux.ui.activity;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

import com.termux.ui.platform.OrientationPreference;
import com.termux.ui.platform.X11SessionOverrides;
import com.termux.ui.wine.activity.GameLaunchActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w400dp-h800dp-port-mdpi")
public class SubpageOrientationTest {
    @Test public void everyAppPageInheritsItsLaunchDirectionIncludingIndirectSubclasses() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        int checked = 0;
        for (ActivityInfo info : context.getPackageManager().getPackageInfo(
                context.getPackageName(), PackageManager.GET_ACTIVITIES).activities) {
            Class<?> type = Class.forName(info.name, false, context.getClassLoader());
            if (!AppUiActivity.class.isAssignableFrom(type)) continue;
            assertEquals("launch must inherit the already visible App direction: " + info.name,
                ActivityInfo.SCREEN_ORIENTATION_BEHIND, info.screenOrientation);
            checked++;
        }
        assertTrue("must cover roots, ordinary children and the mixed launch page", checked >= 13);
    }

    @Test public void ideRunForwarderDoesNotIntroduceADifferentInitialDirection() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ActivityInfo info = context.getPackageManager().getActivityInfo(
            new ComponentName(context, IdeLinuxRunActivity.class), 0);
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_BEHIND, info.screenOrientation);
    }

    @Test public void launchPageStillSwitchesFromAppDirectionToTheGamesIndependentDirection() {
        Context context = RuntimeEnvironment.getApplication();
        OrientationPreference.HORIZONTAL.save(context);
        new X11SessionOverrides(context).setGameOrientation("orientation-game", OrientationPreference.VERTICAL);
        // Exercise the real direction override before starting any game or external runtime.
        try (ActivityController<GameLaunchActivity> host = Robolectric.buildActivity(GameLaunchActivity.class)) {
            GameLaunchActivity activity = host.get();
            ReflectionHelpers.callInstanceMethod(activity, "applyAppOrientation");
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
            ReflectionHelpers.setField(activity, "gameId", "orientation-game");
            ReflectionHelpers.setField(activity, "nativeWindow", true);
            ReflectionHelpers.callInstanceMethod(activity, "applyAppOrientation");
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.getRequestedOrientation());
            ReflectionHelpers.setField(activity, "nativeWindow", false);
            ReflectionHelpers.callInstanceMethod(activity, "applyAppOrientation");
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
        }
    }
}
