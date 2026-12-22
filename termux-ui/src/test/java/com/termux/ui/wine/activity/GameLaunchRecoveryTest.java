package com.termux.ui.wine.activity;

import android.content.Intent;
import android.view.View;
import com.termux.ui.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-land")
@LooperMode(LooperMode.Mode.PAUSED)
public class GameLaunchRecoveryTest {
    @Test public void prepareActionOpensTheAffectedGameEditor() {
        Intent intent = new Intent().putExtra(GameLaunchActivity.EXTRA_GAME_ID, "game-current")
            .putExtra(com.termux.ui.wine.api.LaunchTasks.EXTRA_TASK_ID, "failed-task");
        try (ActivityController<GameLaunchActivity> controller = Robolectric.buildActivity(GameLaunchActivity.class, intent)) {
            controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            controller.create();
            GameLaunchActivity activity = controller.get();
            ReflectionHelpers.callInstanceMethod(activity, "configureAction", ReflectionHelpers.ClassParameter.from(
                LaunchPresentation.RecoveryAction.class, LaunchPresentation.RecoveryAction.PREPARE));
            View button = activity.findViewById(R.id.game_launch_action);
            assertEquals(View.VISIBLE, button.getVisibility()); assertTrue(button.performClick());
            Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(next); assertEquals(GameDetailActivity.class.getName(), next.getComponent().getClassName());
            assertEquals("game-current", next.getStringExtra(GameDetailActivity.EXTRA_GAME_ID));
        }
    }
}
