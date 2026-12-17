package com.termux.ui.wine.activity;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.*;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class WineFontRepairViewTest {
    private ActivityController<GameRuntimeOptionsActivity> controller;
    private GameRuntimeOptionsActivity activity;
    private GameRuntimeOptionsView view;

    @Before public void setup() throws Exception {
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return true; }
            @Override public void forceStopRuntimeProcesses(List<String> scopes) { }
        });
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        GameStoragePaths paths = new GameStoragePaths(context.getFilesDir());
        File root = new File(context.getFilesDir(), "font-test-game"); root.mkdirs();
        new FileGameRepository(paths.getLibraryDirectory()).save(new Game("font-test", "Font test",
            root.toURI().toString(), "game.exe", ".", Collections.emptyList(), "", 0));
        new FileRuntimeProfileRepository(paths.getProfilesDirectory()).save(
            RuntimeProfilePresets.create("font-test", RuntimeProfilePreset.RECOMMENDED));
        Intent intent = new Intent(context, GameRuntimeOptionsActivity.class)
            .putExtra(GameRuntimeOptionsActivity.EXTRA_GAME_ID, "font-test");
        controller = Robolectric.buildActivity(GameRuntimeOptionsActivity.class, intent);
        activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.setup().visible();
        view = ReflectionHelpers.getField(activity, "optionsView");
        ExecutorService io = ReflectionHelpers.getField(view, "ioExecutor");
        io.submit(() -> { }).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ReflectionHelpers.callInstanceMethod(view, "renderWine");
    }

    @After public void finish() { if (controller != null) controller.close(); }

    @Test public void nativeRepairRequiresConfirmationAndCancelDoesNotChangeSettings() {
        TextView label = find(view, activity.getString(R.string.wine_font_repair));
        assertNotNull(label);
        View row = label;
        while (!row.isClickable()) row = (View) row.getParent();
        RuntimeProfile before = view.getProfileForSave();
        row.performClick();
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertEquals(activity.getString(R.string.wine_font_repair), dialog.getButton(-1).getText().toString());
        dialog.getButton(-2).performClick();
        assertFalse(view.isBusy());
        assertSame(before, view.getProfileForSave());
        assertFalse(view.hasUnsavedChanges());
    }

    private static TextView find(View root, String label) {
        if (root instanceof TextView && label.contentEquals(((TextView) root).getText())) return (TextView) root;
        if (root instanceof ViewGroup) for (int i=0; i<((ViewGroup)root).getChildCount(); i++) {
            TextView child = find(((ViewGroup)root).getChildAt(i), label);
            if (child != null) return child;
        }
        return null;
    }
}
