package com.termux.ui.activity;

import android.content.*;
import android.view.*;
import android.widget.TextView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.termux.ui.R;
import com.termux.ui.api.OfflineComponentBundles;
import com.termux.ui.components.offline.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import com.termux.ui.components.index.*;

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
    @Test public void portraitPickerUsesSharedStorageAndKeepsSettingsHierarchy() throws Exception {
        try(ActivityController<LocalGamesActivity> host=launch()) {
            // The common permission flow initializes links before opening the in-app chooser.
            java.lang.reflect.Method complete=com.termux.ui.platform.ExternalStorageAccess.class.getDeclaredMethod("complete",boolean.class);
            complete.setAccessible(true);complete.invoke(null,true);
            click(host.get(), R.string.offline_components_choose);
            complete.invoke(null,true);
            await(()->androidx.appcompat.app.AlertDialog.class.isInstance(org.robolectric.shadows.ShadowDialog.getLatestDialog()) &&
                org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
            Intent intent;
            while((intent=Shadows.shadowOf(host.get()).getNextStartedActivity())!=null)
                assertFalse("No system document picker",Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction()));
            assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
            host.recreate();
            assertFalse(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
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
    @Test public void permissionRefusalShowsErrorWithoutCreatingAnOfflineTask() throws Exception {
        try(ActivityController<LocalGamesActivity> host=launch()) {
            click(host.get(),R.string.offline_components_choose);
            java.lang.reflect.Method complete=com.termux.ui.platform.ExternalStorageAccess.class.getDeclaredMethod("complete",boolean.class);
            complete.setAccessible(true);complete.invoke(null,false);
            await(()->find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_source_unreadable))!=null);
            assertNull(new OfflineBundleStore(host.get().getFilesDir()).latest());
            assertNull(org.robolectric.shadows.ShadowDialog.getLatestDialog());
        }
    }
    @Test public void categoriesSupportPartialSelectionBackAndPersistedNavigation() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();
        OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());OfflineBundleStore.Job job=store.create();
        ComponentIndex index;
        try(InputStream input=app.getAssets().open("termux-app-packages/index-v1.json")) { index=new ComponentIndexParser().parse(input); }
        JSONArray entries=new JSONArray();
        for(ComponentDescriptor d:index.getComponents()) entries.put(new JSONObject().put("id",d.getId()).put("version",d.getVersion())
            .put("size",d.getSize()).put("sha256",d.getSha256()).put("path",OfflineBundleManifest.path(d)));
        assertTrue(store.catalog(job.id).mkdir());
        Files.write(new File(store.catalog(job.id),"bundle.json").toPath(),new JSONObject().put("schemaVersion",2).put("components",entries).toString().getBytes(StandardCharsets.UTF_8));
        job.phase=OfflineBundleStore.Phase.READY;store.save(job);
        String chosen=index.find("shared-dxvk-2.7.1").get().getDisplayName();
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->find(host.get().findViewById(android.R.id.content),"DirectX")!=null);
            assertEquals(MaterialCheckBox.STATE_UNCHECKED,box(host.get().findViewById(android.R.id.content),"DirectX").getCheckedState());
            tap(host.get(),"DirectX");tap(host.get(),"DXVK");
            MaterialCheckBox checkbox=box(host.get().findViewById(android.R.id.content),chosen);assertNotNull(checkbox);checkbox.performClick();
            await(()->store.load(job.id).selected.contains("shared-dxvk-2.7.1"));
            host.get().getOnBackPressedDispatcher().onBackPressed();
            assertEquals(MaterialCheckBox.STATE_INDETERMINATE,box(host.get().findViewById(android.R.id.content),"DXVK").getCheckedState());
            await(()->store.load(job.id).menuPath.equals("directx"));
            host.recreate();
            await(()->box(host.get().findViewById(android.R.id.content),"DXVK")!=null);
            assertEquals(MaterialCheckBox.STATE_INDETERMINATE,box(host.get().findViewById(android.R.id.content),"DXVK").getCheckedState());
        }
        try(ActivityController<LocalGamesActivity> restored=launch()) {
            await(()->box(restored.get().findViewById(android.R.id.content),"DXVK")!=null);
            assertEquals(MaterialCheckBox.STATE_INDETERMINATE,box(restored.get().findViewById(android.R.id.content),"DXVK").getCheckedState());
            tap(restored.get(),"DXVK");
            assertEquals(MaterialCheckBox.STATE_CHECKED,box(restored.get().findViewById(android.R.id.content),chosen).getCheckedState());
        }
    }
    private interface Condition { boolean done() throws Exception; }
    @Test public void orphanCleanupIsVisibleWithoutJobAndBusyErrorDisappearsAfterSuccess() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();
        OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());
        OfflineBundleStore.Job job=store.create();
        Files.write(new File(store.work(job.id), "partial.archive").toPath(),new byte[]{1,2,3});
        Files.write(new File(store.root(),"tasks/"+job.id+".properties").toPath(),"schemaVersion=3\nbroken=true".getBytes(StandardCharsets.UTF_8));
        assertTrue(OfflineBundleRunner.reserve(job.id));
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_clear))!=null);
            click(host.get(),R.string.offline_components_clear);
            await(()->find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_busy))!=null);
            assertTrue(new File(store.work(job.id), "partial.archive").isFile());
            OfflineBundleRunner.release(job.id);
            click(host.get(),R.string.offline_components_clear);
            await(()->!store.hasTemporaryFiles());
            await(()->find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_empty))!=null);
            assertNull(find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_busy)));
        } finally { OfflineBundleRunner.release(job.id); }
    }
    private static void await(Condition condition) throws Exception {
        long end=System.currentTimeMillis()+5000;
        while(System.currentTimeMillis()<end) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();if(condition.done())return;Thread.sleep(20); }
        fail("Timed out waiting for offline catalog/selection");
    }
    private static MaterialCheckBox box(View view,String label) {
        if(view instanceof MaterialCheckBox && label.contentEquals(view.getContentDescription()))return (MaterialCheckBox)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){MaterialCheckBox result=box(((ViewGroup)view).getChildAt(i),label);if(result!=null)return result;}
        return null;
    }
    private static void tap(LocalGamesActivity host,String label) {
        View view=find(host.findViewById(android.R.id.content),label);assertNotNull(label,view);
        while(!view.isClickable()&&view.getParent() instanceof View)view=(View)view.getParent();assertTrue(view.performClick());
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
