package com.termux.ui.activity;

import android.content.*;
import android.view.*;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.api.OfflineComponentBundles;
import com.termux.ui.components.offline.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=30, qualifiers="zh-rCN-w420dp-h800dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OfflineComponentsPageTest {
    private ActivityController<LocalGamesActivity> launch() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(app.getPackageName()+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        ActivityController<LocalGamesActivity> host = Robolectric.buildActivity(LocalGamesActivity.class,
            new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings));
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        host.setup().visible();
        click(host.get(), R.string.local_games_settings_core_components);
        click(host.get(), R.string.offline_components_title);
        return host;
    }
    @Test public void portraitPickerUsesSafAndKeepsSettingsHierarchy() {
        try(ActivityController<LocalGamesActivity> host=launch()) {
            click(host.get(), R.string.offline_components_choose);
            Intent intent, picker=null;
            while((intent=Shadows.shadowOf(host.get()).getNextStartedActivity())!=null) {
                if(Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())) picker=intent;
                assertFalse("No extra settings Activity", intent.getComponent()!=null && intent.getComponent().getClassName().contains("Offline"));
            }
            assertNotNull(picker); assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
            assertEquals("*/*", picker.getType());
            assertEquals(com.termux.ui.data.SettingsPage.CORE_COMPONENTS, com.termux.ui.data.SettingsPage.OFFLINE_COMPONENTS.parent());
            host.get().getOnBackPressedDispatcher().onBackPressed();
            assertNotNull(find(host.get().findViewById(R.id.local_games_settings_menu), host.get().getString(R.string.offline_components_title)));
        }
    }
    @Test @Config(qualifiers="zh-rCN-w800dp-h420dp-land-mdpi") public void landscapeOfflinePageUsesExistingSplitSettings() {
        try(ActivityController<LocalGamesActivity> host=launch()) {
            assertEquals(View.VISIBLE, host.get().findViewById(R.id.local_games_settings_categories_scroll).getVisibility());
            assertNotNull(find(host.get().findViewById(R.id.local_games_settings_menu), host.get().getString(R.string.offline_components_choose)));
            assertTrue(OfflineComponentBundles.handles(OfflineComponentBundles.PREPARE));
            assertFalse(OfflineComponentBundles.handles("com.termux.ui.ENQUEUE"));
        }
    }
    private static void click(LocalGamesActivity host,int label) {
        View view=find(host.findViewById(android.R.id.content),host.getString(label)); assertNotNull(host.getString(label),view);
        while(!view.isClickable() && view.getParent() instanceof View)view=(View)view.getParent(); assertTrue(view.performClick());
    }
    private static View find(View view,String text) {
        if(view instanceof TextView && text.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View result=find(((ViewGroup)view).getChildAt(i),text);if(result!=null)return result;}
        return null;
    }
}
