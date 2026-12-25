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
    @Test public void emptyPageHasNoInstructionOrTextPlaceholder() throws Exception {
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->summary(host.get())!=null);
            assertEquals(View.GONE,summary(host.get()).getVisibility());
            assertEquals("",summary(host.get()).getText().toString());
            View choose=find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_choose));
            while(!choose.isClickable()&&choose.getParent() instanceof View)choose=(View)choose.getParent();
            assertNull(choose.getTooltipText());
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
    @Test public void orphanWorkIsAutomaticallyReclaimedWhenPageOpens() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());
        OfflineBundleStore.Job job=store.create();
        Files.write(new File(store.work(job.id),"partial.archive").toPath(),new byte[]{1,2,3});
        Files.write(new File(store.root(),"tasks/"+job.id+".properties").toPath(),"schemaVersion=4\nbroken=true".getBytes(StandardCharsets.UTF_8));
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->!store.hasTemporaryFiles());
            await(()->summary(host.get())!=null&&summary(host.get()).getVisibility()==View.GONE);
            assertNull(find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_clear)));
        }
    }
    @Test public void queueRemovesSuccessAndKeepsFailureAfterCatalogIsDeleted() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());
        OfflineBundleStore.Job job=store.create();job.phase=OfflineBundleStore.Phase.INSTALLING;job.frozen=true;
        job.selected.add("one");job.selected.add("two");job.effective.addAll(job.selected);job.total=2;
        OfflineBundleStore.Item one=new OfflineBundleStore.Item("one","Component One");one.phase=OfflineBundleStore.ItemPhase.VERIFYING;
        one.bytes=25;one.totalBytes=100;job.items.put(one.id,one);
        OfflineBundleStore.Item two=new OfflineBundleStore.Item("two","Component Two");job.items.put(two.id,two);store.save(job);
        assertTrue(OfflineBundleRunner.reserve(job.id));
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one")!=null);
            android.widget.ProgressBar first=host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one");
            assertEquals(25,first.getProgress());assertFalse(first.isIndeterminate());
            one.phase=OfflineBundleStore.ItemPhase.INSTALLING;store.save(job);
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
            await(first::isIndeterminate);
            assertSame(first,host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one"));
            android.widget.ProgressBar second=host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:two");
            one.phase=OfflineBundleStore.ItemPhase.COMPLETE;job.completed=1;two.phase=OfflineBundleStore.ItemPhase.DEPLOYING;store.save(job);
            tick();await(()->host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one")==null);
            assertNull(first.getParent().getParent());
            assertNull(find(host.get().findViewById(android.R.id.content),"Component One"));
            assertSame(second,host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:two"));
            assertTrue(second.isIndeterminate());
            one.phase=OfflineBundleStore.ItemPhase.COMPLETE;two.phase=OfflineBundleStore.ItemPhase.FAILED;
            job.phase=OfflineBundleStore.Phase.FAILED;job.completed=1;job.cleanup=OfflineBundleStore.Cleanup.COMPLETE;store.save(job);
            OfflineBundleArchive.delete(store.work(job.id));OfflineBundleRunner.release(job.id);
            host.recreate();
            await(()->find(host.get().findViewById(android.R.id.content),"Component Two")!=null);
            assertNull(host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one"));
            assertNull(find(host.get().findViewById(android.R.id.content),"Component One"));
            assertNotNull(find(host.get().findViewById(android.R.id.content),"Component Two"));
            assertNull(find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_clear)));
        } finally {OfflineBundleRunner.release(job.id);}
    }
    @Test public void allSuccessfulRowsAreRemovedAndStayRemovedAfterRecreation() throws Exception {
        completeQueue();
    }
    @Test @Config(qualifiers="zh-rCN-w800dp-h420dp-land-mdpi")
    public void landscapeAllSuccessfulRowsAreRemovedAndStayRemovedAfterRecreation() throws Exception {
        completeQueue();
    }
    private void completeQueue() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());
        OfflineBundleStore.Job job=queue(store);assertTrue(OfflineBundleRunner.reserve(job.id));
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->queueView(host.get())!=null&&queueView(host.get()).getChildCount()==2);
            job.items.get("one").phase=OfflineBundleStore.ItemPhase.COMPLETE;job.completed=1;store.save(job);
            tick();await(()->queueView(host.get()).getChildCount()==1);
            job.items.get("two").phase=OfflineBundleStore.ItemPhase.COMPLETE;job.completed=2;
            job.phase=OfflineBundleStore.Phase.COMPLETE;job.cleanup=OfflineBundleStore.Cleanup.COMPLETE;
            job.bytes=100;job.totalBytes=100;job.component="two";store.save(job);
            OfflineBundleArchive.delete(store.work(job.id));OfflineBundleRunner.release(job.id);
            String expected=host.get().getString(R.string.offline_components_complete)+" · "+host.get().getString(R.string.offline_components_progress,2,2);
            tick();await(()->expected.contentEquals(summary(host.get()).getText()));
            assertEquals(0,queueView(host.get()).getChildCount());
            assertNull(find(host.get().findViewById(android.R.id.content),"Component Two"));
            host.recreate();
            await(()->queueView(host.get())!=null&&queueView(host.get()).getChildCount()==0);
            assertEquals(expected,summary(host.get()).getText().toString());
        } finally {OfflineBundleRunner.release(job.id);}
    }
    @Test public void finalVerificationFailureReappearsAndRetryRestoresWholeQueue() throws Exception {
        android.app.Application app=RuntimeEnvironment.getApplication();OfflineBundleStore store=new OfflineBundleStore(app.getFilesDir());
        OfflineBundleStore.Job job=queue(store);job.items.get("one").phase=OfflineBundleStore.ItemPhase.COMPLETE;
        job.items.get("two").phase=OfflineBundleStore.ItemPhase.DEPLOYING;job.completed=1;store.save(job);
        assertTrue(OfflineBundleRunner.reserve(job.id));
        try(ActivityController<LocalGamesActivity> host=launch()) {
            await(()->queueView(host.get())!=null&&queueView(host.get()).getChildCount()==1);
            View second=host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:two");
            job.items.get("one").phase=OfflineBundleStore.ItemPhase.FAILED;
            job.items.get("one").error="offline_completed_component_changed";job.completed=0;store.save(job);
            tick();await(()->queueView(host.get()).getChildCount()==2);
            assertSame(second,host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:two"));
            View first=host.get().findViewById(android.R.id.content).findViewWithTag("offline-progress:one");
            assertSame(queueView(host.get()).getChildAt(0),first.getParent());
            assertTrue(((TextView)((ViewGroup)first.getParent()).getChildAt(1)).getText().toString().contains("offline_completed_component_changed"));
            job.items.get("one").phase=OfflineBundleStore.ItemPhase.COMPLETE;
            job.items.get("one").error="";job.items.get("two").phase=OfflineBundleStore.ItemPhase.FAILED;
            job.phase=OfflineBundleStore.Phase.FAILED;job.completed=1;job.cleanup=OfflineBundleStore.Cleanup.COMPLETE;store.save(job);
            OfflineBundleArchive.delete(store.work(job.id));OfflineBundleRunner.release(job.id);
            tick();await(()->find(host.get().findViewById(android.R.id.content),host.get().getString(R.string.offline_components_retry))!=null);
            click(host.get(),R.string.offline_components_retry);
            Intent request,retry=null;
            while((request=Shadows.shadowOf((android.app.Application)app).getNextStartedService())!=null)
                if(OfflineComponentBundles.RETRY.equals(request.getAction()))retry=request;
            assertNotNull(retry);assertEquals(job.id,retry.getStringExtra(OfflineComponentBundles.ID));
            for(OfflineBundleStore.Item item:job.items.values()) { item.phase=OfflineBundleStore.ItemPhase.WAITING;item.error=""; }
            job.phase=OfflineBundleStore.Phase.INSTALLING;job.cleanup=OfflineBundleStore.Cleanup.NONE;job.completed=0;
            assertTrue(OfflineBundleRunner.reserve(job.id));store.save(job);
            tick();await(()->queueView(host.get()).getChildCount()==2);
            assertNotNull(find(host.get().findViewById(android.R.id.content),"Component One"));
            assertEquals(new LinkedHashSet<>(Arrays.asList("one","two")),store.load(job.id).selected);
        } finally {OfflineBundleRunner.release(job.id);}
    }
    private OfflineBundleStore.Job queue(OfflineBundleStore store) throws Exception {
        OfflineBundleStore.Job job=store.create();job.phase=OfflineBundleStore.Phase.INSTALLING;job.frozen=true;
        job.selected.addAll(Arrays.asList("one","two"));job.effective.addAll(job.selected);job.total=2;
        job.items.put("one",new OfflineBundleStore.Item("one","Component One"));
        job.items.put("two",new OfflineBundleStore.Item("two","Component Two"));store.save(job);return job;
    }
    private static void tick() { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)); }
    private static TextView summary(LocalGamesActivity host) { return host.findViewById(android.R.id.content).findViewWithTag("offline-progress-summary"); }
    private static android.widget.LinearLayout queueView(LocalGamesActivity host) { return host.findViewById(android.R.id.content).findViewWithTag("offline-install-queue"); }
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
