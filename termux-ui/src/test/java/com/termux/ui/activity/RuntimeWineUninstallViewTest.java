package com.termux.ui.activity;

import android.app.Dialog;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class RuntimeWineUninstallViewTest {
    private ActivityController<RuntimeComponentVersionsActivity> controller;
    private RuntimeComponentVersionsActivity activity;
    private RuntimeComponentVersionsView browser;
    private Class rowType;

    private void openBrowser(CustomRuntimeComponent.Kind kind, GameRuntimeBackendType backend) throws Exception {
        LocalGames.install(context -> new LocalGamesHost() { public boolean isRuntimeAvailable() { return true; } });
        android.content.Context context = RuntimeEnvironment.getApplication();
        controller = Robolectric.buildActivity(RuntimeComponentVersionsActivity.class,
            RuntimeComponentVersionsActivity.createManageIntent(context, kind, backend));
        activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.create().start().visible();
        browser = ReflectionHelpers.getField(activity, "browser");
        rowType = Class.forName(RuntimeComponentVersionsView.class.getName() + "$Row");
    }
    @After public void close() { if (controller != null) controller.close(); }

    private Object row(String id, boolean installed) throws Exception {
        java.lang.reflect.Constructor ctor = rowType.getDeclaredConstructor(String.class, String.class,
            ComponentDescriptor.class, ComponentTask.class, boolean.class);
        ctor.setAccessible(true);
        return ctor.newInstance(id, "Wine test", null, null, installed);
    }

    @Test public void uninstallConfirmsCDriveDeletionWithoutAKeepDataSwitchAndCancelDoesNotDispatch() throws Exception {
        openBrowser(CustomRuntimeComponent.Kind.WINE, GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        while (Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService() != null) { }
        ReflectionHelpers.callInstanceMethod(browser, "uninstall", ReflectionHelpers.ClassParameter.from(rowType, row("glibc_wine_10.0", true)));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        assertEquals(activity.getString(R.string.component_uninstall_wine_confirm, "Wine test"),
            ((TextView)dialog.findViewById(android.R.id.message)).getText().toString());
        assertFalse(hasCheckbox(dialog.getWindow().getDecorView()));
        dialog.getButton(Dialog.BUTTON_NEGATIVE).performClick();
        assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }

    @Test public void unavailableWineStillOffersUninstallForResidualFiles() throws Exception {
        openBrowser(CustomRuntimeComponent.Kind.WINE, GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        openDetails(row("glibc_wine_10.0", false), false);
        assertActions(R.string.component_actions_uninstall, R.string.local_games_component_install);
    }

    @Test public void builtInHangoverOffersDataCleanupWithoutAnEngineReinstall() throws Exception {
        openBrowser(CustomRuntimeComponent.Kind.WINE, GameRuntimeBackendType.ROOTFS_PROOT);
        openDetails(row(RuntimeComponentVersions.PREINSTALLED_HANGOVER, true), true);
        assertActions(R.string.component_actions_clear_wine_data);
    }

    @Test public void componentDetailsRefreshInstallActionWithoutAStatusRow() throws Exception {
        openBrowser(CustomRuntimeComponent.Kind.DXVK, GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        String id = "shared-dxvk-3.2.1";
        Object missing = row(id, false);
        openDetails(missing, false);
        assertActions(R.string.local_games_component_install);

        render(row(id, true), true);
        assertActions(R.string.component_actions_uninstall, R.string.local_games_component_reinstall);

        render(missing, false);
        assertActions(R.string.local_games_component_install);
    }

    private void openDetails(Object row, boolean installed) {
        render(row, installed);
        ReflectionHelpers.callInstanceMethod(browser, "openOperations", ReflectionHelpers.ClassParameter.from(rowType, row));
    }

    private void render(Object row, boolean installed) {
        List<?> versions = Collections.singletonList(row);
        List<?> empty = Collections.emptyList();
        ReflectionHelpers.callInstanceMethod(browser, "render",
            ReflectionHelpers.ClassParameter.from(List.class, installed ? versions : empty),
            ReflectionHelpers.ClassParameter.from(List.class, installed ? empty : versions));
    }

    private void assertActions(int... labels) {
        ViewGroup content = ReflectionHelpers.getField(browser, "content");
        List<String> actual = new ArrayList<>();
        for (int i = 0; i < content.getChildCount(); i++) {
            View action = content.getChildAt(i);
            assertTrue(action.isClickable());
            collectText(action, actual);
        }
        List<String> expected = new ArrayList<>();
        for (int label : labels) expected.add(activity.getString(label));
        assertEquals(expected, actual);
    }

    private void collectText(View view, List<String> text) {
        if (view instanceof TextView) text.add(((TextView) view).getText().toString());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), text);
        }
    }

    private boolean hasCheckbox(View view) {
        if (view instanceof CheckBox) return true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (hasCheckbox(((ViewGroup)view).getChildAt(i))) return true;
        return false;
    }
}
