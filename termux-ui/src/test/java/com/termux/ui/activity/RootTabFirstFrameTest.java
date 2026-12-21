package com.termux.ui.activity;

import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import com.termux.ui.R;
import com.termux.ui.platform.AppUiOrientation;
import com.termux.ui.platform.OrientationPreference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;


import static org.junit.Assert.*;

/** Root launch direction must be inherited before onCreate, without blocking platform fixed rotation. */
@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w400dp-h800dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class RootTabFirstFrameTest {
    public static class RootActivity extends AppUiActivity {
        UiNavigation navigation;
        int directionBeforeInflation;
        int requests;

        @Override public void setRequestedOrientation(int direction) {
            requests++;
            super.setRequestedOrientation(direction);
        }

        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            directionBeforeInflation = getRequestedOrientation();
            setContentView(new FrameLayout(this));
            navigation = UiNavigation.install(this, R.id.local_games_navigation_terminal, null);
        }
    }

    private ActivityController<RootActivity> launch(OrientationPreference direction) {
        direction.save(RuntimeEnvironment.getApplication());
        ActivityController<RootActivity> controller = Robolectric.buildActivity(RootActivity.class,
            UiNavigation.tabIntent(new Intent()));
        controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        return controller.setup().visible();
    }

    private View root(RootActivity activity, int width, int height) {
        View root = activity.findViewById(R.id.ui_navigation_content).getRootView();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        return root;
    }

    private void resources(RootActivity activity, boolean landscape) {
        Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.orientation = landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        config.screenWidthDp = landscape ? 800 : 400;
        config.screenHeightDp = landscape ? 400 : 800;
        activity.getResources().updateConfiguration(config, activity.getResources().getDisplayMetrics());
    }

    @Test public void requestsOrientationBeforeInflatingAndDoesNotRepeatMatchingRequest() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.HORIZONTAL)) {
            RootActivity activity = host.get();
            assertEquals(OrientationPreference.HORIZONTAL.getRequestedOrientation(), activity.directionBeforeInflation);
            activity.requests = 0;
            AppUiOrientation.apply(activity);
            AppUiOrientation.apply(activity);
            assertEquals(0, activity.requests);
            OrientationPreference.VERTICAL.save(activity);
            AppUiOrientation.apply(activity);
            assertEquals(1, activity.requests);
        }
    }

    @Test public void allowsTheFirstDrawBeforeThePlatformDeliversItsRotatedConfiguration() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.HORIZONTAL)) {
            RootActivity activity = host.get();
            View view = root(activity, 400, 800);
            assertFalse("the platform needs a first draw to complete fixed rotation", view.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(1f, activity.findViewById(R.id.ui_navigation_content).getAlpha(), 0f);
            resources(activity, true);
            activity.navigation.updateConfiguration();
            view = root(activity, 800, 400);
            view.getViewTreeObserver().dispatchOnPreDraw();
            view = root(activity, 800, 400);
            assertFalse("ready landscape frame must draw", view.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.ui_navigation_toolbar).getVisibility());
            assertEquals(View.GONE, activity.findViewById(R.id.local_games_navigation).getVisibility());
        }
    }

    @Test @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    public void fixedPortraitAlsoAllowsThePlatformToCompleteItsFirstDraw() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.VERTICAL)) {
            RootActivity activity = host.get();
            View view = root(activity, 800, 400);
            assertFalse(view.getViewTreeObserver().dispatchOnPreDraw());
            resources(activity, false);
            activity.navigation.updateConfiguration();
            root(activity, 400, 800).getViewTreeObserver().dispatchOnPreDraw();
            view = root(activity, 400, 800);
            assertFalse(view.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_navigation).getVisibility());
        }
    }

    @Test public void autoAndMultiWindowDoNotWaitForAnImpossibleFixedDirection() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.AUTO)) {
            RootActivity activity = host.get();
            View view = root(activity, 400, 800);
            assertFalse(view.getViewTreeObserver().dispatchOnPreDraw());
            OrientationPreference.HORIZONTAL.save(activity);
            Shadows.shadowOf(activity).setInMultiWindowMode(true);
            host.pause().resume();
            assertFalse(root(activity, 400, 800).getViewTreeObserver().dispatchOnPreDraw());
        }
    }

    @Test public void rejectedDirectionDoesNotWaitForTimeoutAndPauseCleansTheInitialListener() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.HORIZONTAL)) {
            RootActivity activity = host.get();
            assertFalse("a mismatched configuration must not cause a 1.5s drawing stall",
                root(activity, 400, 800).getViewTreeObserver().dispatchOnPreDraw());
            host.pause().resume();
            host.pause(); // Pause before the new one-shot listener has run.
            assertFalse(root(activity, 400, 800).getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(1f, activity.findViewById(R.id.ui_navigation_content).getAlpha(), 0f);
        }
    }

    @Test public void rootActivityLaunchInfoInheritsDirectionBeforeOnCreate() throws Exception {
        android.content.Context app = RuntimeEnvironment.getApplication();
        Class<?>[] roots = { LocalGamesActivity.class, GameFileManagerActivity.class, IdeActivity.class,
            com.termux.ui.desktop.activity.DesktopActivity.class };
        for (Class<?> page : roots) {
            ActivityInfo info = app.getPackageManager().getActivityInfo(new ComponentName(app, page), 0);
            assertEquals("new root must not temporarily adopt the system's portrait lock: " + page.getName(),
                ActivityInfo.SCREEN_ORIENTATION_BEHIND, info.screenOrientation);
        }
    }

    @Test public void resumingAnExistingPageRefreshesNavigationBeforeItsFirstFrame() {
        try (ActivityController<RootActivity> host = launch(OrientationPreference.AUTO)) {
            RootActivity activity = host.get();
            root(activity, 400, 800).getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.local_games_navigation).getVisibility());
            host.pause();
            resources(activity, true);
            host.resume(); // No page-specific configuration callback: the shell must still refresh.
            View view = root(activity, 800, 400);
            assertFalse(view.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(View.GONE, activity.findViewById(R.id.local_games_navigation).getVisibility());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.ui_navigation_toolbar).getVisibility());
        }
    }
}
