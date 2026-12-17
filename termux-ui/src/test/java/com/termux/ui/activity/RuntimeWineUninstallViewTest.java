package com.termux.ui.activity;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class RuntimeWineUninstallViewTest {
    private ActivityController<RuntimeComponentVersionsActivity> controller;
    private RuntimeComponentVersionsActivity activity;
    private Class rowType;

    @Before public void setup() throws Exception {
        LocalGames.install(context -> new LocalGamesHost() { public boolean isRuntimeAvailable() { return true; } });
        android.content.Context context = RuntimeEnvironment.getApplication();
        controller = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class,
            RuntimeComponentVersionsActivity.createManageIntent(context, CustomRuntimeComponent.Kind.WINE,
                GameRuntimeBackendType.GLIBC_TERMUX_BOX));
        activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.setup().visible();
        ExecutorService io = ReflectionHelpers.getField(activity, "ioExecutor");
        io.submit(() -> { }).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        rowType = Class.forName(RuntimeComponentVersionsActivity.class.getName() + "$Row");
    }
    @After public void close() { if (controller != null) controller.close(); }

    private Object row(String id, boolean installed) throws Exception {
        java.lang.reflect.Constructor ctor = rowType.getDeclaredConstructor(String.class, String.class,
            ComponentDescriptor.class, ComponentTask.class, boolean.class);
        ctor.setAccessible(true);
        return ctor.newInstance(id, "Wine test", null, null, installed);
    }

    @Test public void uninstallConfirmsCDriveDeletionWithoutAKeepDataSwitchAndCancelDoesNotDispatch() throws Exception {
        while (Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService() != null) { }
        ReflectionHelpers.callInstanceMethod(activity, "uninstall", ReflectionHelpers.ClassParameter.from(rowType, row("glibc_wine_10.0", true)));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        assertEquals(activity.getString(R.string.component_uninstall_wine_confirm, "Wine test"),
            ((TextView)dialog.findViewById(android.R.id.message)).getText().toString());
        assertFalse(hasCheckbox(dialog.getWindow().getDecorView()));
        dialog.getButton(Dialog.BUTTON_NEGATIVE).performClick();
        assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }

    @Test public void unavailableWineStillOffersUninstallForResidualFiles() throws Exception {
        View anchor = new View(activity); activity.addContentView(anchor, new ViewGroup.LayoutParams(40, 40));
        ReflectionHelpers.callInstanceMethod(activity, "showActions", ReflectionHelpers.ClassParameter.from(View.class, anchor),
            ReflectionHelpers.ClassParameter.from(rowType, row("glibc_wine_10.0", false)));
        android.widget.PopupMenu popup = ShadowPopupMenu.getLatestPopupMenu();
        assertNotNull(popup.getMenu().findItem(1));
        assertNotNull(popup.getMenu().findItem(3));
    }

    @Test public void builtInHangoverOffersDataCleanupWithoutAnEngineReinstall() throws Exception {
        View anchor = new View(activity); activity.addContentView(anchor, new ViewGroup.LayoutParams(40, 40));
        ReflectionHelpers.callInstanceMethod(activity, "showActions", ReflectionHelpers.ClassParameter.from(View.class, anchor),
            ReflectionHelpers.ClassParameter.from(rowType, row("rootfs_hangover_11.16", true)));
        android.widget.PopupMenu popup = ShadowPopupMenu.getLatestPopupMenu();
        assertEquals(activity.getString(R.string.component_actions_clear_wine_data), popup.getMenu().findItem(1).getTitle());
        assertNull(popup.getMenu().findItem(2)); assertNull(popup.getMenu().findItem(3));
    }

    private boolean hasCheckbox(View view) {
        if (view instanceof CheckBox) return true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (hasCheckbox(((ViewGroup)view).getChildAt(i))) return true;
        return false;
    }
}
