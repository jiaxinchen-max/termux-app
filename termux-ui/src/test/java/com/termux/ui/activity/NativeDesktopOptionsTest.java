package com.termux.ui.activity;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.MenuItem;
import androidx.appcompat.widget.Toolbar;
import com.termux.ui.R;
import com.termux.ui.wine.activity.GameRuntimeOptionsActivity;
import com.termux.ui.wine.runtime.NativeWineDesktop;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@LooperMode(LooperMode.Mode.PAUSED)
public class NativeDesktopOptionsTest {
    @Test public void emptyNativeLibraryCanEditDesktopAndProotHidesTheEntry() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
        app.getSharedPreferences("local_games_settings", 0).edit().putBoolean("wine_proot", false).commit();
        try (ActivityController<LocalGamesActivity> host = Robolectric.buildActivity(LocalGamesActivity.class)) {
            host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            host.setup().visible();
            LocalGamesActivity activity = host.get();
            Toolbar toolbar = activity.findViewById(R.id.local_games_library_toolbar);
            MenuItem options = toolbar.getMenu().findItem(R.id.local_games_action_desktop_options);
            assertTrue(options.isVisible());
            assertTrue(toolbar.getMenu().performIdentifierAction(options.getItemId(), 0));
            java.lang.reflect.Field field = LocalGamesActivity.class.getDeclaredField("libraryExecutor");
            field.setAccessible(true);
            ((ExecutorService) field.get(activity)).submit(() -> {}).get(10, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent target = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(target);
            assertEquals(GameRuntimeOptionsActivity.class.getName(), target.getComponent().getClassName());
            assertEquals(NativeWineDesktop.ID, target.getStringExtra(GameRuntimeOptionsActivity.EXTRA_GAME_ID));
            toolbar.getMenu().findItem(R.id.local_games_action_runtime_mode).getActionView().performClick();
            assertFalse(options.isVisible());
            toolbar.getMenu().findItem(R.id.local_games_action_runtime_mode).getActionView().performClick();
            assertTrue(options.isVisible());
        }
    }
}
