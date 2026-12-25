package com.termux.ui.activity;

import android.content.*;
import android.view.*;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.api.*;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.*;
import java.io.File;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static com.termux.ui.components.install.RestoredComponentFixture.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
@LooperMode(LooperMode.Mode.PAUSED)
public class RuntimeComponentOfflineVisibilityTest {
    @Before public void setup() {
        LocalGames.install(context -> new LocalGamesHost() {
            public boolean isRuntimeAvailable() { return true; }
            public boolean isRuntimeComponentAvailable(String id, int version, String sha) { return false; }
        });
    }

    @Test public void restoredNativeWineIsSelectableAndOperationsOfferReinstall() throws Exception {
        String id = "glibc_wine_9.3-vanilla";
        File payload = restore(RuntimeEnvironment.getApplication().getFilesDir(), id);
        write(new File(payload, "glibc/" + id + "/bin/wine"), "wine");
        try (ActivityController<RuntimeComponentVersionsActivity> host = launch(CustomRuntimeComponent.Kind.WINE,
                GameRuntimeBackendType.GLIBC_TERMUX_BOX, null)) {
            RuntimeComponentVersionsActivity activity = host.get();
            String label = index().find(id).get().getDisplayName();
            await(activity, label);
            View action = description(activity.findViewById(android.R.id.content),
                activity.getString(R.string.component_actions_menu, label));
            assertNotNull(action); action.performClick();
            assertNotNull(find(activity.findViewById(android.R.id.content), activity.getString(R.string.local_games_component_reinstall)));
            activity.onBackPressed();
            click(activity, label);
            assertEquals(id, Shadows.shadowOf(activity).getResultIntent()
                .getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID));
        }
    }

    @Test public void restoredHostIsSelectableForBothProotTranslatorsWithoutPublication() throws Exception {
        String id = "virglrenderer-host-1.1.1-5";
        hostPayload(restore(RuntimeEnvironment.getApplication().getFilesDir(), id));
        for (RuntimeTranslator translator : new RuntimeTranslator[]{RuntimeTranslator.BOX64, RuntimeTranslator.HANGOVER}) {
            try (ActivityController<RuntimeComponentVersionsActivity> host = launch(CustomRuntimeComponent.Kind.VIRGL_HOST,
                    GameRuntimeBackendType.ROOTFS_PROOT, translator)) {
                String label = index().find(id).get().getDisplayName();
                await(host.get(), label); click(host.get(), label);
                assertEquals(id, Shadows.shadowOf(host.get()).getResultIntent()
                    .getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID));
            }
        }
    }

    private ActivityController<RuntimeComponentVersionsActivity> launch(CustomRuntimeComponent.Kind kind,
            GameRuntimeBackendType backend, RuntimeTranslator translator) {
        Context context = RuntimeEnvironment.getApplication();
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(context, kind, backend, "", translator);
        ActivityController<RuntimeComponentVersionsActivity> host = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class, intent);
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        return host.setup().visible();
    }
    private void await(RuntimeComponentVersionsActivity host, String text) throws Exception {
        for (int i=0; i<400; i++) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            if (find(host.findViewById(android.R.id.content), text) != null) return;
            Thread.sleep(10);
        }
        fail("Missing restored component: " + text);
    }
    private void click(RuntimeComponentVersionsActivity host, String text) {
        View view = find(host.findViewById(android.R.id.content), text); assertNotNull(view);
        while (!view.isClickable() && view.getParent() instanceof View) view = (View)view.getParent();
        assertTrue(view.performClick());
    }
    private View find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) {
            View found = find(((ViewGroup)view).getChildAt(i), text); if (found != null) return found;
        }
        return null;
    }
    private View description(View view, String value) {
        if (value.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) {
            View found = description(((ViewGroup)view).getChildAt(i), value); if (found != null) return found;
        }
        return null;
    }
}
