package com.termux.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.termux.ui.R;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.activity.RootNavigationView;
import com.termux.ui.activity.UiNavigation;
import com.termux.ui.platform.OrientationPreference;
import com.termux.ui.platform.RootTabPreference;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RootTabsUiTest {
    private static final String[] KEYS = {
        "wine_tab_enabled", "desktop_tab_enabled", "files_tab_enabled", "ide_enabled", "terminal_tab_enabled"
    };
    private static final int[] DESTINATIONS = {
        R.id.local_games_navigation_library, R.id.local_games_navigation_desktop,
        R.id.local_games_navigation_file_manager, R.id.local_games_navigation_ide,
        R.id.local_games_navigation_terminal, R.id.local_games_navigation_settings
    };
    private static final int[] TOP_TABS = {
        R.id.local_games_top_tab_library, R.id.local_games_top_tab_desktop,
        R.id.local_games_top_tab_file_manager, R.id.local_games_top_tab_ide,
        R.id.local_games_top_tab_terminal, R.id.local_games_top_tab_settings
    };

    @Test(timeout = 90000) public void advancedControlsOptionalTabsInBothOrientations() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences("local_games_settings", Context.MODE_PRIVATE);
        Map<String, ?> before = preferences.getAll();
        try {
            SharedPreferences.Editor edit = preferences.edit();
            for (String key : KEYS) edit.remove(key);
            assertTrue(edit.commit());
            OrientationPreference.VERTICAL.save(context);
            Intent settings = new Intent(context, LocalGamesActivity.class)
                .putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
            try (ActivityScenario<LocalGamesActivity> scenario = ActivityScenario.launch(settings)) {
                awaitOrientation(scenario, Configuration.ORIENTATION_PORTRAIT);
                assertTabs(scenario, false, true, false, false, false, true);
                clickSettingsRow(R.string.settings_advanced);
                clickSettingsRow(R.string.settings_tabs);
                choose(context, RootTabPreference.DESKTOP, true);
                assertTabs(scenario, false, true, true, false, false, true);
                choose(context, RootTabPreference.FILES, true);
                assertTabs(scenario, false, true, true, true, false, true);
                choose(context, RootTabPreference.WINE, false);
                assertTabs(scenario, false, false, true, true, false, true);
                choose(context, RootTabPreference.IDE, true);
                assertTabs(scenario, false, false, true, true, true, true);
                choose(context, RootTabPreference.TERMINAL, false);
                assertTabs(scenario, false, false, true, true, true, false);

                OrientationPreference.HORIZONTAL.save(context);
                scenario.recreate();
                awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE);
                assertTabs(scenario, true, false, true, true, true, false);
                choose(context, RootTabPreference.TERMINAL, true);
                assertTabs(scenario, true, false, true, true, true, true);
                choose(context, RootTabPreference.TERMINAL, false);
                choose(context, RootTabPreference.DESKTOP, false);
                choose(context, RootTabPreference.FILES, false);
                choose(context, RootTabPreference.IDE, false);
                assertTabs(scenario, true, false, false, false, false, false);
            }
            try (ActivityScenario<LocalGamesActivity> scenario =
                     ActivityScenario.launch(new Intent(context, LocalGamesActivity.class))) {
                awaitOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE);
                assertTabs(scenario, true, false, false, false, false, false);
                scenario.onActivity(activity ->
                    assertTrue(activity.findViewById(R.id.local_games_settings_page).isShown()));
            }
        } finally {
            SharedPreferences.Editor restore = preferences.edit();
            for (String key : KEYS) {
                Object saved = before.get(key);
                if (saved instanceof Boolean) restore.putBoolean(key, (Boolean) saved);
                else restore.remove(key);
            }
            Object orientation = before.get("orientation");
            if (orientation instanceof String) restore.putString("orientation", (String) orientation);
            else restore.remove("orientation");
            restore.commit();
        }
    }

    private static void choose(Context context, RootTabPreference tab, boolean enabled) {
        clickSettingsRow(tab.label);
        assertEquals(enabled, tab.isEnabled(context));
    }

    private static void clickSettingsRow(int label) {
        onView(allOf(withText(label), isDescendantOfA(withId(R.id.local_games_settings_menu))))
            .perform(scrollTo(), click());
    }

    private static void assertTabs(ActivityScenario<LocalGamesActivity> scenario, boolean landscape,
                                   boolean wine, boolean desktop, boolean files, boolean ide, boolean terminal) {
        boolean[] expected = {wine, desktop, files, ide, terminal, true};
        scenario.onActivity(activity -> {
            RootNavigationView bottom = activity.findViewById(R.id.local_games_navigation);
            assertEquals(!landscape, bottom.isShown());
            assertEquals(landscape, activity.findViewById(R.id.local_games_top_tabs).isShown());
            for (int index = 0; index < expected.length; index++) {
                View topTab = activity.findViewById(TOP_TABS[index]);
                assertEquals(expected[index], topTab.getVisibility() == View.VISIBLE);
                if (!landscape) assertEquals(expected[index], bottom.getMenu().findItem(DESTINATIONS[index]).isVisible());
            }
            if (landscape) assertTrue(activity.findViewById(R.id.local_games_top_tab_settings).isSelected());
            else assertEquals(R.id.local_games_navigation_settings, bottom.getSelectedItemId());
        });
    }

    private static void awaitOrientation(ActivityScenario<LocalGamesActivity> scenario, int orientation) {
        AtomicBoolean ready = new AtomicBoolean();
        long end = SystemClock.uptimeMillis() + 12000;
        do {
            scenario.onActivity(activity -> ready.set(activity.getResources().getConfiguration().orientation == orientation));
            if (ready.get()) return;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < end);
        fail("Navigation orientation did not change");
    }
}
