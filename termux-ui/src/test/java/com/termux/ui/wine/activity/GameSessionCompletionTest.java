package com.termux.ui.wine.activity;

import android.app.Activity;
import android.content.Intent;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.wine.domain.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Exercise completion before inflating the native X11 view; no display-disconnect heuristic. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class GameSessionCompletionTest {
    private GameSessionActivity activity;

    @Before public void setup() {
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(java.util.List<String> scopes) { }
        });
        activity = Robolectric.buildActivity(GameSessionActivity.class).get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        ReflectionHelpers.setField(activity, "programOnly", true);
    }

    @After public void release() {
        ((java.util.concurrent.ExecutorService) ReflectionHelpers.getField(activity, "ioExecutor")).shutdownNow();
        ((java.util.concurrent.ExecutorService) ReflectionHelpers.getField(activity, "logExecutor")).shutdownNow();
    }

    private void terminal(LaunchTaskState state) {
        LaunchTask task = new LaunchTask("launch-test", "test", state, LaunchStage.COMPLETE, 100, 1,
            10, state == LaunchTaskState.SUCCEEDED ? 0 : 47,
            state == LaunchTaskState.FAILED ? "wine_exit_nonzero" : "", false, "test.log");
        ReflectionHelpers.callInstanceMethod(activity, "render", ReflectionHelpers.ClassParameter.from(LaunchTask.class, task));
    }

    @Test public void backgroundCompletionFinishesWithoutLaunchingLibrary() {
        terminal(LaunchTaskState.SUCCEEDED);
        assertTrue(activity.isFinishing());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void completionDismissesPendingConfirmationEvenOnCrash() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        AlertDialog dialog = new AlertDialog.Builder(host, androidx.appcompat.R.style.Theme_AppCompat).setMessage("Exit?").create();
        dialog.show();
        ReflectionHelpers.setField(activity, "exitConfirmation", dialog);
        ReflectionHelpers.setField(activity, "exitConfirmationVisible", true);
        ReflectionHelpers.setField(activity, "exitConfirmationPending", true);
        terminal(LaunchTaskState.FAILED);
        assertFalse(dialog.isShowing());
        assertTrue(activity.isFinishing());
        assertFalse((boolean) ReflectionHelpers.getField(activity, "exitConfirmationPending"));
    }

    @Test public void foregroundCompletionReturnsOnceAndPreservesFailure() {
        ReflectionHelpers.setField(activity, "hostResumed", true);
        terminal(LaunchTaskState.FAILED);
        Intent first = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(first);
        terminal(LaunchTaskState.FAILED);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertEquals("wine_exit_nonzero", ((LaunchTask) ReflectionHelpers.getField(activity, "currentTask")).getErrorCode());
    }
}
