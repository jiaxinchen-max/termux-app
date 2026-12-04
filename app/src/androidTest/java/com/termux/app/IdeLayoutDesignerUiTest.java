package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.equalTo;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeLayoutDesignerUiTest {
    @Test(timeout = 180000) public void designerSuggestsActualAndroidAttributeValuesAndKeepsUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context);
        SharedPreferences recent = context.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> originalRecent = new HashMap<>(recent.getAll());
        File project = new File(context.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        IdeProjectModelStore models = new IdeProjectModelStore(context.getFilesDir());
        String toolchain = new IdeToolchain(context).identity();
        long syncedAt = models.readForLanguage(project, toolchain).getLong("syncedAt");
        IdeJobStore jobs = new IdeJobStore(context);
        Properties originalJob = jobs.read();
        assertFalse(IdeJobStore.active(originalJob));
        File resources = new File(project, "app/src/main/res");
        File layouts = new File(resources, "layout");
        boolean createdResources = !resources.exists();
        boolean createdLayouts = !layouts.exists();
        File layout = new File(layouts, "termux_ide_designer_attr_" + UUID.randomUUID().toString().replace("-", "") + ".xml");
        String disk = "<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' "
            + "android:layout_width='match_parent' android:layout_height='match_parent' android:visibility='visible'/>";
        try {
            Files.createDirectories(layouts.toPath());
            Files.write(layout.toPath(), disk.getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE_NEW);
            IdePreference.setEnabled(context, true);
            assertTrue(recent.edit().putLong(project.getPath(), System.currentTimeMillis()).commit());
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), project.getName()));
                for (String entry : new String[]{"app", "src", "main", "res", "layout", layout.getName()})
                    await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), entry));
                await(scenario, a -> ready(a) && editor(a).getText().toString().equals(disk));
                menu(scenario, context, R.string.ide_layout_designer);
                await(scenario, a -> model(a) != null && canvas() != null);
                press(scenario, context, R.string.ide_designer_properties);
                await(scenario, a -> find(R.id.ide_designer_attribute) != null);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    ((EditText)find(R.id.ide_designer_attribute)).setText("android:visibility");
                    ((EditText)find(R.id.ide_designer_value)).setText("g");
                });
                onView(withText(R.string.ide_designer_suggest_value)).inRoot(isDialog()).perform(click());
                await(scenario, a -> {
                    EditText field = (EditText)find(R.id.ide_designer_value);
                    if (field != null) assertNull("XML value completion failed", field.getError());
                    for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                        ArrayList<View> matches = new ArrayList<>();
                        root.findViewsWithText(matches, "gone", View.FIND_VIEWS_WITH_TEXT);
                        for (View match : matches)
                            if (match.isShown() && match instanceof TextView && "gone".contentEquals(((TextView)match).getText()))
                                return true;
                    }
                    return false;
                });
                onData(equalTo("gone")).inRoot(isDialog()).perform(click());
                scenario.onActivity(a -> {
                    assertEquals("gone", ((EditText)find(R.id.ide_designer_value)).getText().toString());
                    assertFalse(model(a).canUndo());
                });
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, a -> "gone".equals(model(a).element("").getAttributeNS(IdeLayoutDocument.ANDROID, "visibility")));
                press(scenario, context, R.string.ide_undo);
                await(scenario, a -> model(a).xml().equals(disk));

                press(scenario, context, R.string.ide_designer_properties);
                onView(withText(R.string.ide_designer_add_attribute)).inRoot(isDialog()).perform(click());
                await(scenario, a -> dialogChoice("android:showDividers"));
                onData(equalTo("android:showDividers")).inRoot(isDialog()).perform(click());
                await(scenario, a -> "android:showDividers".contentEquals(((EditText)find(R.id.ide_designer_attribute)).getText()));
                onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());
                await(scenario, a -> dialogChoice("middle"));
                onData(equalTo("middle")).inRoot(isDialog()).perform(click());
                scenario.onActivity(a -> {
                    assertEquals("middle", ((EditText)find(R.id.ide_designer_value)).getText().toString());
                    assertEquals(disk, model(a).xml());
                    assertFalse(model(a).canUndo());
                });
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, a -> "middle".equals(model(a).element("").getAttributeNS(IdeLayoutDocument.ANDROID, "showDividers")));
                press(scenario, context, R.string.ide_undo);
                await(scenario, a -> model(a).xml().equals(disk));
                assertEquals(disk, read(layout));
            }
            assertEquals(originalJob, jobs.read());
            assertEquals(syncedAt, models.readForLanguage(project, toolchain).getLong("syncedAt"));
        } finally {
            restore(recent, originalRecent);
            IdePreference.setEnabled(context, enabled);
            Files.deleteIfExists(layout.toPath());
            if (createdLayouts && layouts.isDirectory()) Files.delete(layouts.toPath());
            if (createdResources && resources.isDirectory()) Files.delete(resources.toPath());
        }
    }

    private static boolean dialogChoice(String choice) {
        for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            View list = root.findViewById(androidx.appcompat.R.id.select_dialog_listview);
            if (list instanceof ListView && list.isShown()) {
                ListAdapter adapter = ((ListView) list).getAdapter();
                if (adapter == null) continue;
                for (int i = 0; i < adapter.getCount(); i++)
                    if (choice.equals(adapter.getItem(i))) return true;
            }
        }
        return false;
    }

    @Test(timeout=180000) public void nativeSystemPreviewUsesDesignerDraftAndClosesOnRecreate()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-system-layout-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/ra_main.xml");Map<String,String> files=IdeSystemLayoutPluginDeviceTest.fixture(test);for(Map.Entry<String,String> file:files.entrySet()){File target=new File(res,file.getKey());assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());workspace.write(target,file.getValue());}workspace.write(new File(res.getParentFile(),"AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/ArchiveTheme'/></manifest>");String disk=read(layout);
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","ra_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null);
                clickNode(scenario,"0");property(scenario,context,"android:text","Unsaved native ✓");AtomicReference<String> draft=new AtomicReference<>();scenario.onActivity(a->draft.set(model(a).xml()));press(scenario,context,R.string.ide_designer_system_preview);await(scenario,a->systemPreviewText().equals("Unsaved native ✓"));assertEquals(disk,read(layout));InstrumentationRegistry.getInstrumentation().waitForIdleSync();screenshot(context,"ide-system-layout.png");
                scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(draft.get())&&systemSurface()==null);await(scenario,a->emptySystemTasks(context));press(scenario,context,R.string.ide_designer_system_preview);await(scenario,a->systemPreviewText().equals("Unsaved native ✓"));await(scenario,a->clickLabel(systemSurface().getRootView(),context.getString(android.R.string.cancel)));await(scenario,a->systemSurface()==null&&emptySystemTasks(context));assertEquals(disk,read(layout));
                press(scenario,context,R.string.ide_undo);await(scenario,a->model(a).xml().equals(disk));press(scenario,context,R.string.ide_redo);await(scenario,a->model(a).xml().equals(draft.get()));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft.get()));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));assertEquals(disk,read(layout));
                for(Map.Entry<String,String> file:files.entrySet())assertEquals(file.getValue(),read(new File(res,file.getKey())));
            }
            Files.write(new File(context.getCacheDir(),"ide-system-layout-ui-metrics.json").toPath(),new JSONObject().put("designer_unsaved_draft_in_native_preview",true).put("resources_unchanged",files.size()).put("recreate_closes_and_cleans_native_preview",true).put("reopen_uses_retained_draft",true).put("designer_history_and_editor_single_undo",true).put("gradle_sync_runs",0).toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static FrameLayout systemSurface(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){View view=root.findViewWithTag("ide-system-layout-preview");if(view instanceof FrameLayout&&view.isShown())return (FrameLayout)view;}return null;}
    private static String systemPreviewText(){FrameLayout root=systemSurface();if(root==null||root.getChildCount()!=1||!(root.getChildAt(0) instanceof FrameLayout))return "";ViewGroup frame=(ViewGroup)root.getChildAt(0);if(frame.getWidth()==0||frame.getHeight()==0||frame.getChildCount()!=1||!(frame.getChildAt(0) instanceof LinearLayout)||frame.getChildAt(0).getWidth()==0)return "";return ((TextView)((ViewGroup)frame.getChildAt(0)).getChildAt(0)).getText().toString();}
    private static boolean emptySystemTasks(Context context){File[] files=new File(context.getCacheDir(),"ide-resource-previews").listFiles();return files==null||files.length==0;}
    @Test(timeout=900000) public void selectedGradleSourceSetsOriginalMergeHistoryRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);IdeJobStore jobs=new IdeJobStore(context);assertFalse(IdeJobStore.active(jobs.read()));File jobFile=new File(jobs.root(),"current.properties");byte[] previousJob=jobFile.isFile()?Files.readAllBytes(jobFile.toPath()):null;
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project;try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")){project=IdeTemplate.create(workspace,"ui-layout-source-sets-"+UUID.randomUUID(),"test.designer.sourcesets",wrapper,license);}File src=new File(project,"app/src"),layout=new File(src,"main/res/layout/ss_main.xml"),manifest=new File(src,"main/AndroidManifest.xml");Map<String,byte[]> files=new LinkedHashMap<>();copySourceSetFixture(test,workspace,src,"layout-source-sets/project",files);String disk=read(layout),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.designer.sourcesets'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);File javaSource=new File(src,"main/java/test/designer/sourcesets/MainActivity.java");workspace.write(javaSource,read(javaSource).replace("R.layout.activity_main","R.layout.ss_main"));workspace.write(new File(project,"app/build.gradle"),read(new File(project,"app/build.gradle"))+"\nandroid { sourceSets { main.res.srcDirs=['src/main/res','src/shared/res']; debug.res.srcDirs=['src/debug/res'] } }\n");workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\norg.gradle.vfs.watch=false\n");
        Properties resourcePin=new Properties();try(InputStream in=context.getAssets().open("ide/resources/component.properties")){resourcePin.load(in);}File candidate=new File(context.getFilesDir(),"ide-components/downloads/ide-resource-merger-3.archive");assertFalse(candidate.exists());assertTrue(candidate.getParentFile().isDirectory()||candidate.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("resource-merger.jar")){Files.write(candidate.toPath(),readBytes(in));}
        File drawingCandidate=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-12.archive");assertFalse(drawingCandidate.exists());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(drawingCandidate.toPath(),readBytes(in));}
        try{
            String previousId=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());Properties synced=null;while(SystemClock.uptimeMillis()-start<600000){Properties state=jobs.read();if(state.getProperty("id")!=null&&!state.getProperty("id").equals(previousId)&&!IdeJobStore.active(state)){assertEquals(jobs.log(state),"succeeded",state.getProperty("state"));synced=state;break;}SystemClock.sleep(250);}assertNotNull("Actual AGP sync timed out",synced);
            JSONObject captured=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());Files.write(new File(context.getCacheDir(),"ide-source-sets-real-model.json").toPath(),captured.toString(2).getBytes(StandardCharsets.UTF_8));Files.write(new File(context.getCacheDir(),"ide-source-sets-sync.log").toPath(),jobs.log(synced).getBytes(StandardCharsets.UTF_8));JSONObject metrics=com.termux.ui.ide.IdeSourceSetDeviceChecks.verify(context,test,project,layout).put("real_sync_ms",SystemClock.uptimeMillis()-start);assertNull(com.termux.ui.ide.IdeSourceSetDeviceChecks.resourceTask(context));
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","ss_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);scenario.onActivity(a->{assertEquals("main-title",qualifierTitle().getText().toString());assertTrue(((TextView)find(R.id.ide_designer_resource_source)).getText().toString().contains("debug"));assertFalse(model(a).canUndo());});
                await(scenario,a->find(R.id.ide_designer_drawings).performClick());scenario.recreate();await(scenario,a->model(a)!=null&&canvas()!=null);AtomicBoolean retry=new AtomicBoolean();scenario.onActivity(a->retry.set(find(R.id.ide_designer_drawings)!=null));if(retry.get())await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&qualifierTitle()!=null&&"debug-title".contentEquals(qualifierTitle().getText()));assertNull(com.termux.ui.ide.IdeSourceSetDeviceChecks.resourceTask(context));
                clickNode(scenario,"0");property(scenario,context,"android:textColor","@color/ss_state");clickNode(scenario,"2");press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:src"));onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@drawable/bi_png")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());press(scenario,context,R.string.ide_designer_system_preview);await(scenario,a->systemPreviewText().equals("debug-title")&&((TextView)((ViewGroup)((ViewGroup)systemSurface().getChildAt(0)).getChildAt(0)).getChildAt(0)).getCurrentTextColor()==0xff1255aa&&((ImageView)((ViewGroup)((ViewGroup)systemSurface().getChildAt(0)).getChildAt(0)).getChildAt(2)).getDrawable() instanceof android.graphics.drawable.BitmapDrawable);InstrumentationRegistry.getInstrumentation().waitForIdleSync();screenshot(context,"ide-binary-system-preview.png");await(scenario,a->clickLabel(systemSurface().getRootView(),context.getString(android.R.string.cancel)));await(scenario,a->systemSurface()==null&&emptySystemTasks(context));clickNode(scenario,"0");property(scenario,context,"android:text","@string/ss_shared");await(scenario,a->"shared-root".contentEquals(qualifierTitle().getText()));press(scenario,context,R.string.ide_undo);await(scenario,a->"debug-title".contentEquals(qualifierTitle().getText()));press(scenario,context,R.string.ide_redo);await(scenario,a->"shared-root".contentEquals(qualifierTitle().getText()));AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&"shared-root".contentEquals(qualifierTitle().getText())&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-source-sets.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-source-sets-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"src/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.equals("main/res/layout/ss_main.xml"))assertArrayEquals(path,files.get(path),Files.readAllBytes(new File(src,path).toPath()));Files.write(target.toPath(),Files.readAllBytes(new File(src,path).toPath()));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"src/main/AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));File target=new File(output,"src/main/java/test/designer/sourcesets/MainActivity.java");assertTrue(target.getParentFile().mkdirs());Files.write(target.toPath(),Files.readAllBytes(javaSource.toPath()));metrics.put("preparation_recreate_retried",retry.get());
            }
            metrics.put("native_image_resource_picker_and_system_preview",true).put("native_system_preview_color_from_actual_source_sets",true).put("real_gradle_source_sets",true).put("history_recreate_editor_undo_save",true).put("resource_files_unchanged",files.size()-1).put("native_task_storage_clean",com.termux.ui.ide.IdeSourceSetDeviceChecks.resourceTask(context)==null);Files.write(new File(context.getCacheDir(),"ide-source-sets-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{
            if(candidate.exists())assertTrue(candidate.delete());if(drawingCandidate.exists())assertTrue(drawingCandidate.delete());Properties state=jobs.read();if(IdeJobStore.active(state)&&project.getName().equals(state.getProperty("project"))){IdeBuildService.start(context,"cancel",project.getName());long end=SystemClock.uptimeMillis()+20000;while(IdeJobStore.active(jobs.read())&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100);}
            if(!IdeJobStore.active(jobs.read())){workspace.deleteProject(project);StringBuilder key=new StringBuilder();for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",b&255));for(String suffix:new String[]{".json",".json.bak",".json.new"})Files.deleteIfExists(new File(context.getFilesDir(),"ide-project-models/"+key+suffix).toPath());if(previousJob==null)Files.deleteIfExists(jobFile.toPath());else Files.write(jobFile.toPath(),previousJob);}
            restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);
        }
    }
    private static void copySourceSetFixture(Context test,IdeWorkspace workspace,File destination,String path,Map<String,byte[]> files)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){for(String child:children)copySourceSetFixture(test,workspace,destination,path+"/"+child,files);}else{String name=path.substring("layout-source-sets/project/".length());byte[] data;try(InputStream in=test.getAssets().open(path)){data=readBytes(in);}File target=new File(destination,name);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),data);files.put(name,data);}}
    @Test(timeout=180000) public void originalSwitcherContainersAutoStartDetachHistoryAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-switchers-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/switchers_main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(res.mkdirs());Map<String,String> files=new LinkedHashMap<>();copySwitcherFixture(test,workspace,res,"layout-switchers/res",files);String disk=read(layout),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}assertEquals("10",pin.getProperty("version"));File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-10.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","switchers_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&textWidget(4) instanceof android.widget.ViewFlipper);
                clickNode(scenario,"4");property(scenario,context,"android:autoStart","true");await(scenario,a->((android.widget.ViewFlipper)textWidget(4)).isFlipping());AtomicReference<android.widget.ViewFlipper> old=new AtomicReference<>();AtomicInteger first=new AtomicInteger();scenario.onActivity(a->{old.set((android.widget.ViewFlipper)textWidget(4));first.set(old.get().getDisplayedChild());});await(scenario,a->old.get().getDisplayedChild()!=first.get());
                property(scenario,context,"android:animateFirstView","true");await(scenario,a->!old.get().isAttachedToWindow()&&((android.widget.ViewFlipper)textWidget(4)).getAnimateFirstView());AtomicInteger detached=new AtomicInteger();scenario.onActivity(a->detached.set(old.get().getDisplayedChild()));for(int n=0;n<7;n++){SystemClock.sleep(100);scenario.onActivity(a->{assertFalse(old.get().isAttachedToWindow());assertEquals(detached.get(),old.get().getDisplayedChild());});}
                press(scenario,context,R.string.ide_undo);await(scenario,a->!((android.widget.ViewFlipper)textWidget(4)).getAnimateFirstView());press(scenario,context,R.string.ide_redo);await(scenario,a->((android.widget.ViewFlipper)textWidget(4)).getAnimateFirstView());AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&textWidget(4) instanceof android.widget.ViewFlipper&&((android.widget.ViewFlipper)textWidget(4)).isAutoStart()&&((android.widget.ViewFlipper)textWidget(4)).getAnimateFirstView()&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-switchers.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-switchers-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.equals("layout/switchers_main.xml"))assertEquals(files.get(path),read(new File(res,path)));Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_switcher_adapters",true).put("auto_start_observed",true).put("detached_container_stopped_for_700ms",true).put("history_recreate_editor_undo_save",true).put("resource_files_unchanged",files.size()-1).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-switchers-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static void copySwitcherFixture(Context test,IdeWorkspace workspace,File res,String path,Map<String,String> files)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){for(String child:children)copySwitcherFixture(test,workspace,res,path+"/"+child,files);}else{String name=path.substring("layout-switchers/res/".length()),text;try(InputStream in=test.getAssets().open(path)){text=new String(readBytes(in),StandardCharsets.UTF_8);}File target=new File(res,name);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());workspace.write(target,text);files.put(name,text);}}
    @Test(timeout=180000) public void originalInputImageAdaptersPropertiesHistoryRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-input-image-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/input_image_main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(res.mkdirs());Map<String,String> files=new LinkedHashMap<>();copyInputImageFixture(test,workspace,res,"layout-input-image/res",files);String disk=read(layout),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}assertEquals("9",pin.getProperty("version"));File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-9.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","input_image_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertNull(shapePlugin(a));assertFalse(model(a).canUndo());});await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&textWidget(1) instanceof android.widget.AutoCompleteTextView);
                scenario.onActivity(a->{assertEquals(3,((android.widget.AutoCompleteTextView)textWidget(1)).getThreshold());assertFalse(textWidget(1).isFocusable());assertEquals(context.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());});
                clickNode(scenario,"1");property(scenario,context,"android:completionThreshold","5");await(scenario,a->((android.widget.AutoCompleteTextView)textWidget(1)).getThreshold()==5);press(scenario,context,R.string.ide_undo);await(scenario,a->((android.widget.AutoCompleteTextView)textWidget(1)).getThreshold()==3);press(scenario,context,R.string.ide_redo);await(scenario,a->((android.widget.AutoCompleteTextView)textWidget(1)).getThreshold()==5);
                clickNode(scenario,"5");property(scenario,context,"android:tint","#ff10a0c0");await(scenario,a->((android.widget.ImageView)textWidget(5)).getImageTintList().getDefaultColor()==0xff10a0c0);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&textWidget(1) instanceof android.widget.AutoCompleteTextView&&((android.widget.AutoCompleteTextView)textWidget(1)).getThreshold()==5&&((android.widget.ImageView)textWidget(5)).getImageTintList().getDefaultColor()==0xff10a0c0&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-input-image.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-input-image-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.equals("layout/input_image_main.xml"))assertEquals(files.get(path),read(new File(res,path)));Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_input_image_adapters",true).put("threshold_and_tint",true).put("focus_disabled",true).put("history_recreate_editor_undo_save",true).put("resource_files_unchanged",files.size()-1).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-input-image-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static void copyInputImageFixture(Context test,IdeWorkspace workspace,File res,String path,Map<String,String> files)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){for(String child:children)copyInputImageFixture(test,workspace,res,path+"/"+child,files);}else{String name=path.substring("layout-input-image/res/".length()),text;try(InputStream in=test.getAssets().open(path)){text=new String(readBytes(in),StandardCharsets.UTF_8);}File target=new File(res,name);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());workspace.write(target,text);files.put(name,text);}}
    @Test(timeout=180000) public void qualifiedResourcesOriginalMatcherPreparationHistoryAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-qualified-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/qualifier_main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(res.mkdirs());Map<String,String> files=new LinkedHashMap<>();copyQualifiedFixture(test,workspace,res,"layout-qualified/res",files);String disk=read(layout),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        android.content.res.Configuration profile=new android.content.res.Configuration(context.getResources().getConfiguration());profile.screenWidthDp=360;profile.screenHeightDp=640;profile.smallestScreenWidthDp=360;profile.orientation=android.content.res.Configuration.ORIENTATION_PORTRAIT;profile.uiMode=android.content.res.Configuration.UI_MODE_TYPE_NORMAL|android.content.res.Configuration.UI_MODE_NIGHT_NO;Context nativeResources=test.createConfigurationContext(profile);String expectedTitle=nativeResources.getString(test.getResources().getIdentifier("qualifier_title","string",test.getPackageName())),expectedApi=nativeResources.getString(test.getResources().getIdentifier("qualifier_api","string",test.getPackageName()));
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}assertEquals("8",pin.getProperty("version"));File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-8.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","qualifier_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertNull(shapePlugin(a));assertEquals("default",qualifierTitle().getText().toString());assertFalse(model(a).canUndo());});await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&qualifierTitle()!=null&&expectedTitle.contentEquals(qualifierTitle().getText()));
                scenario.onActivity(a->{assertNotNull(shapePlugin(a).resources());assertEquals(context.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());assertEquals(disk,editor(a).getText().toString());assertFalse(model(a).canUndo());});
                clickNode(scenario,"0");property(scenario,context,"android:text","@string/qualifier_api");await(scenario,a->expectedApi.contentEquals(qualifierTitle().getText()));press(scenario,context,R.string.ide_undo);await(scenario,a->expectedTitle.contentEquals(qualifierTitle().getText()));press(scenario,context,R.string.ide_redo);await(scenario,a->expectedApi.contentEquals(qualifierTitle().getText()));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&qualifierTitle()!=null&&expectedApi.contentEquals(qualifierTitle().getText())&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-qualified.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-qualified-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.equals("layout/qualifier_main.xml"))assertEquals(files.get(path),read(new File(res,path)));Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_resource_plugin_preparation",true).put("qualified_title_matches_native_profile",true).put("resource_files_unchanged",files.size()-1).put("history_recreate_editor_undo_save",true).put("fixed_light_phone_profile",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-qualified-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static TextView qualifierTitle(){ViewGroup c=canvas();if(c==null||c.getChildCount()==0||!(c.getChildAt(0) instanceof ViewGroup))return null;ViewGroup root=(ViewGroup)c.getChildAt(0);return root.getChildCount()>0&&root.getChildAt(0) instanceof TextView?(TextView)root.getChildAt(0):null;}
    private static void copyQualifiedFixture(Context test,IdeWorkspace workspace,File res,String path,Map<String,String> files)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){for(String child:children)copyQualifiedFixture(test,workspace,res,path+"/"+child,files);}else{String name=path.substring("layout-qualified/res/".length()),text;try(InputStream in=test.getAssets().open(path)){text=new String(readBytes(in),StandardCharsets.UTF_8);}File target=new File(res,name);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());workspace.write(target,text);files.put(name,text);}}
    @Test(timeout=180000) public void originalTextSelectionRatingAdaptersPropertiesHistoryAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-text-widgets-"+UUID.randomUUID()),source=new File(project,"app/src/main"),layout=new File(source,"res/layout/text_widgets_main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());String disk;try(InputStream in=test.getAssets().open("layout-text-widgets/res/layout/text_widgets_main.xml")){disk=new String(readBytes(in),StandardCharsets.UTF_8);}workspace.write(layout,disk);String manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}assertEquals("7",pin.getProperty("version"));File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-7.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","text_widgets_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertNull(shapePlugin(a));assertEquals(disk,editor(a).getText().toString());assertFalse(model(a).canUndo());});await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&widgetRating()!=null&&widgetRating().getRating()==1.25f);
                scenario.onActivity(a->{assertNotNull(shapePlugin(a).widgets());assertEquals(7,widgetRating().getNumStars());assertEquals(0.25f,widgetRating().getStepSize(),0f);assertEquals("ENABLED",widgetToggle().getText().toString());assertEquals(context.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());});
                clickNode(scenario,"6");property(scenario,context,"android:rating","2.75");await(scenario,a->widgetRating().getRating()==2.75f);press(scenario,context,R.string.ide_undo);await(scenario,a->widgetRating().getRating()==1.25f);press(scenario,context,R.string.ide_redo);await(scenario,a->widgetRating().getRating()==2.75f);
                clickNode(scenario,"3");property(scenario,context,"android:textOn","ACTIVE");await(scenario,a->"ACTIVE".contentEquals(widgetToggle().getText()));press(scenario,context,R.string.ide_undo);await(scenario,a->"ENABLED".contentEquals(widgetToggle().getText()));press(scenario,context,R.string.ide_redo);await(scenario,a->"ACTIVE".contentEquals(widgetToggle().getText()));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&widgetRating()!=null&&widgetRating().getRating()==2.75f&&"ACTIVE".contentEquals(widgetToggle().getText())&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-text-widgets.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-text-widgets-output/res/layout");assertTrue(output.isDirectory()||output.mkdirs());Files.write(new File(output,"text_widgets_main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));assertEquals(manifestXml,read(manifest));Files.write(new File(output.getParentFile().getParentFile(),"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_text_selection_rating_adapter_plugin_loaded",true).put("rating_and_toggle_properties",true).put("no_plugin_no_download",true).put("history_recreate_editor_undo_save",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-text-widgets-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static View textWidget(int index){ViewGroup c=canvas();if(c==null||c.getChildCount()==0||!(c.getChildAt(0) instanceof ViewGroup))return null;ViewGroup root=(ViewGroup)c.getChildAt(0);return root.getChildCount()>index?root.getChildAt(index):null;}
    private static RatingBar widgetRating(){View view=textWidget(6);return view instanceof RatingBar?(RatingBar)view:null;}
    private static ToggleButton widgetToggle(){View view=textWidget(3);return view instanceof ToggleButton?(ToggleButton)view:null;}
    @Test(timeout=180000) public void upstreamWidgetAdaptersGridPropertiesHistoryRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);SharedPreferences prefs=context.getSharedPreferences("termux_ide_editor",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-widgets-"+UUID.randomUUID()),source=new File(project,"app/src/main"),layout=new File(source,"res/layout/widgets_main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());String disk;try(InputStream in=test.getAssets().open("layout-widgets/res/layout/widgets_main.xml")){disk=new String(readBytes(in),StandardCharsets.UTF_8);}workspace.write(layout,disk);String manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}assertEquals("6",pin.getProperty("version"));File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-6.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","widgets_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertNull(shapePlugin(a));assertEquals(disk,editor(a).getText().toString());assertFalse(model(a).canUndo());});await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&widgetGrid()!=null&&widgetGrid().getColumnCount()==2);
                scenario.onActivity(a->{assertNotNull(shapePlugin(a).widgets());assertEquals(4,widgetGrid().getChildCount());assertEquals(143,((ViewGroup)canvas().getChildAt(0)).getChildAt(0).getMinimumWidth());assertEquals(context.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());});
                clickNode(scenario,"5");property(scenario,context,"android:columnCount","3");await(scenario,a->widgetGrid().getColumnCount()==3);press(scenario,context,R.string.ide_undo);await(scenario,a->widgetGrid().getColumnCount()==2);press(scenario,context,R.string.ide_redo);await(scenario,a->widgetGrid().getColumnCount()==3);
                clickNode(scenario,"0");property(scenario,context,"android:alpha","0.5");await(scenario,a->((ViewGroup)canvas().getChildAt(0)).getChildAt(0).getAlpha()==0.5f);press(scenario,context,R.string.ide_undo);await(scenario,a->((ViewGroup)canvas().getChildAt(0)).getChildAt(0).getAlpha()==0.75f);press(scenario,context,R.string.ide_redo);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&widgetGrid()!=null&&widgetGrid().getColumnCount()==3&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-widgets.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-widgets-output/res/layout");assertTrue(output.isDirectory()||output.mkdirs());Files.write(new File(output,"widgets_main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));assertEquals(manifestXml,read(manifest));Files.write(new File(output.getParentFile().getParentFile(),"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_widget_adapter_plugin_loaded",true).put("grid_palette_and_properties",true).put("no_plugin_no_download",true).put("history_recreate_editor_undo_save",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-widgets-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static GridLayout widgetGrid(){ViewGroup c=canvas();if(c==null||c.getChildCount()==0||!(c.getChildAt(0) instanceof ViewGroup))return null;ViewGroup root=(ViewGroup)c.getChildAt(0);return root.getChildCount()>5&&root.getChildAt(5) instanceof GridLayout?(GridLayout)root.getChildAt(5):null;}
    @Test(timeout=180000) public void progressWidgetsNativeLevelsStylesRtlThumbsHistoryAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-progress-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/progress_main.xml"),manifest=new File(source,"AndroidManifest.xml");
        Map<String,String> files=new LinkedHashMap<>();for(String path:new String[]{"layout/progress_main.xml","values/progress_styles.xml","drawable/progress_layers.xml","drawable/progress_vertical.xml","drawable/progress_scale.xml","drawable/progress_thumb.xml","drawable/progress_tick.xml","drawable/progress_busy.xml"}){
            File file=new File(res,path);assertTrue(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("layout-progress/res/"+path)){String text=new String(readBytes(in),StandardCharsets.UTF_8);files.put(path,text);workspace.write(file,text);}
        }
        String disk=files.get("layout/progress_main.xml"),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application android:theme='@style/ProgressBase'><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}String sha=pin.getProperty("sha256");File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-"+pin.getProperty("version")+".archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","progress_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);scenario.onActivity(a->assertFalse(new File(context.getFilesDir(),"ide-components/install/designer-drawables-"+sha+".jar").exists()));await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&progressWidget(0)!=null&&progressWidget(0).getProgress()==74);
                scenario.onActivity(a->{
                    android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(test.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;Context rtl=new ContextWrapper(test){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}};
                    android.content.res.Resources.Theme theme=test.getResources().newTheme();theme.applyStyle(android.R.style.Theme_Material_Light,true);theme.applyStyle(test.getResources().getIdentifier("ProgressBase","style",test.getPackageName()),true);
                    ViewGroup expected=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(rtl,theme)).inflate(test.getResources().getIdentifier("progress_main","layout",test.getPackageName()),null),actual=(ViewGroup)canvas().getChildAt(0);expected.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));expected.layout(0,0,expected.getMeasuredWidth(),expected.getMeasuredHeight());assertEquals(6,actual.getChildCount());
                    for(int i=0;i<6;i++){
                        ProgressBar n=(ProgressBar)expected.getChildAt(i),d=(ProgressBar)actual.getChildAt(i);assertEquals("left "+i,n.getLeft(),d.getLeft());assertEquals("top "+i,n.getTop(),d.getTop());assertEquals("width "+i,n.getWidth(),d.getWidth());assertEquals("height "+i,n.getHeight(),d.getHeight());assertEquals("min "+i,n.getMin(),d.getMin());assertEquals("max "+i,n.getMax(),d.getMax());assertEquals("progress "+i,n.getProgress(),d.getProgress());assertEquals("secondary "+i,n.getSecondaryProgress(),d.getSecondaryProgress());assertEquals("mode "+i,n.isIndeterminate(),d.isIndeterminate());assertEquals("minWidth "+i,n.getMinWidth(),d.getMinWidth());assertEquals("maxWidth "+i,n.getMaxWidth(),d.getMaxWidth());assertEquals("minHeight "+i,n.getMinHeight(),d.getMinHeight());assertEquals("maxHeight "+i,n.getMaxHeight(),d.getMaxHeight());assertEquals("View minimum width "+i,n.getMinimumWidth(),d.getMinimumWidth());assertEquals("View minimum height "+i,n.getMinimumHeight(),d.getMinimumHeight());assertShapePadding(n,d);
                        if(i<4){int original=n.getProgress();for(int percentage:new int[]{0,25,50,100}){int position=n.getMin()+(n.getMax()-n.getMin())*percentage/100;n.setProgress(position);d.setProgress(position);n.jumpDrawablesToCurrentState();d.jumpDrawablesToCurrentState();assertArrayEquals("widget pixels "+i+" at "+percentage,progressPixels(n),progressPixels(d));}n.setProgress(original);d.setProgress(original);}
                        if(i==4)assertArrayEquals("static indeterminate drawable",progressPixels(n),progressPixels(d));
                    }
                    assertEquals(View.LAYOUT_DIRECTION_RTL,actual.getChildAt(2).getLayoutDirection());android.graphics.drawable.LayerDrawable layers=(android.graphics.drawable.LayerDrawable)progressWidget(0).getProgressDrawable();assertNotNull(layers.findDrawableByLayerId(android.R.id.background));assertTrue(layers.findDrawableByLayerId(android.R.id.progress) instanceof android.graphics.drawable.ClipDrawable);assertTrue(layers.findDrawableByLayerId(android.R.id.secondaryProgress) instanceof android.graphics.drawable.ClipDrawable);assertEquals(android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK,layers.getPaddingMode());
                    SeekBar nativeSeek=(SeekBar)expected.getChildAt(3),seek=(SeekBar)actual.getChildAt(3);assertEquals(nativeSeek.getThumbOffset(),seek.getThumbOffset());assertEquals(nativeSeek.getSplitTrack(),seek.getSplitTrack());assertEquals(nativeSeek.getThumb().getIntrinsicWidth(),seek.getThumb().getIntrinsicWidth());assertEquals(nativeSeek.getTickMark().getIntrinsicHeight(),seek.getTickMark().getIntrinsicHeight());
                    assertEquals(context.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());assertFalse(model(a).canUndo());
                    String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";String[] rejected={"<clip"+ns+"/>","<clip"+ns+" android:drawable='#ffffff' android:clipOrientation='diagonal'/>","<clip"+ns+" android:drawable='#ffffff' android:gravity='bogus'/>","<scale"+ns+"/>","<scale"+ns+" android:drawable='#ffffff' android:scaleWidth='101%'/>","<scale"+ns+" android:drawable='#ffffff' android:scaleWidth='-1%'/>","<scale"+ns+" android:drawable='#ffffff' android:scaleWidth='NaN%'/>","<scale"+ns+" android:drawable='#ffffff' android:scaleHeight='0.5'/>","<layer-list"+ns+"><item android:id='@id/private' android:drawable='#ffffff'/></layer-list>","<layer-list"+ns+" android:paddingMode='other'><item android:drawable='#ffffff'/></layer-list>"};for(String xml:rejected)try{shapePlugin(a).drawable(context,xml);fail("Unsupported level drawable accepted");}catch(IOException expectedError){}
                });
                clickNode(scenario,"0");property(scenario,context,"android:progress","128");await(scenario,a->progressWidget(0).getProgress()==128);press(scenario,context,R.string.ide_undo);await(scenario,a->progressWidget(0).getProgress()==74);press(scenario,context,R.string.ide_redo);await(scenario,a->progressWidget(0).getProgress()==128);
                press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:progressDrawable"));onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@drawable/progress_scale")).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals("@drawable/progress_scale",((EditText)find(R.id.ide_designer_value)).getText().toString()));onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&progressWidget(0)!=null&&progressWidget(0).getProgress()==128&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-progress.png");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertTrue(after.get().contains("@style/ProgressRange"));File output=new File(context.getCacheDir(),"ide-layout-progress-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.startsWith("layout/"))assertEquals(files.get(path),read(new File(res,path)));Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_widgets",6).put("determinate_widgets",4).put("levels_per_determinate_widget",4).put("exact_widget_pixels",true).put("static_indeterminate_drawable_pixels",true).put("native_ranges_sizes_padding",true).put("rtl_scale_gravity",true).put("standard_layer_ids_and_padding_mode",true).put("seekbar_thumb_tick_offset",true).put("rejected_inputs",10).put("history_recreate_editor_undo_save",true).put("resources_unchanged",true).put("gradle_sync_runs",0).put("private_candidate_cache_used",true);Files.write(new File(context.getCacheDir(),"ide-layout-progress-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static ProgressBar progressWidget(int index){if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0)instanceof ViewGroup))return null;ViewGroup root=(ViewGroup)canvas().getChildAt(0);return root.getChildCount()>index&&root.getChildAt(index)instanceof ProgressBar?(ProgressBar)root.getChildAt(index):null;}
    private static int[] progressPixels(View view){view.jumpDrawablesToCurrentState();android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(view.getWidth(),view.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);view.draw(new android.graphics.Canvas(image));int[] colors=new int[image.getWidth()*image.getHeight()];image.getPixels(colors,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());image.recycle();return colors;}
    @Test(timeout=180000) public void compositePluginNativeStatesLayersInsetsThemeHistoryAndSave()throws Exception {checkCompositeFixture(false);}
    @Test(timeout=180000) public void inlineCompositePluginNativeStatesThemesHistoryAndSave()throws Exception {checkCompositeFixture(true);}
    private void checkCompositeFixture(boolean inline)throws Exception {
        String prefix=inline?"inline_":"composite_",themeName=inline?"InlineBase":"CompositeBase",redTheme=inline?"InlineRed":"CompositeRed",fixtureName=prefix+"main",assetRoot=inline?"layout-composite-inline":"layout-composite",evidence=inline?"inline":"composite";
        final int[] vectorQuantization={0,0};
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-composite-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/"+fixtureName+".xml"),manifest=new File(source,"AndroidManifest.xml");
        Map<String,String> files=new LinkedHashMap<>();for(String path:new String[]{"layout/composite_main.xml","values/composite_styles.xml","drawable/composite_base.xml","drawable/composite_accent.xml","drawable/composite_disabled.xml","drawable/composite_selector.xml","drawable/composite_inset.xml","drawable/composite_layers.xml"}){
            path=path.replace("composite_",prefix);File file=new File(res,path);assertTrue(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());try(InputStream in=test.getAssets().open(assetRoot+"/res/"+path)){String text=new String(readBytes(in),StandardCharsets.UTF_8);files.put(path,text);workspace.write(file,text);}
        }
        String disk=files.get("layout/"+fixtureName+".xml"),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application android:theme='@style/"+themeName+"'><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}String sha=pin.getProperty("sha256");File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-"+pin.getProperty("version")+".archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());
        try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.write(cache.toPath(),readBytes(in));}assertEquals(Long.parseLong(pin.getProperty("size")),cache.length());
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout",fixtureName+".xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->assertFalse(new File(context.getFilesDir(),"ide-components/install/designer-drawables-"+sha+".jar").exists()));await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&compositeColor()==0xff2468ac);
                scenario.onActivity(a->{
                    int theme=test.getResources().getIdentifier(themeName,"style",test.getPackageName()),fixture=test.getResources().getIdentifier(fixtureName,"layout",test.getPackageName());assertTrue(theme!=0&&fixture!=0);android.content.res.Resources.Theme local=test.getResources().newTheme();local.applyStyle(theme,true);
                    ViewGroup expected=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(test,local)).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);expected.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));expected.layout(0,0,expected.getMeasuredWidth(),expected.getMeasuredHeight());assertEquals(4,actual.getChildCount());
                    int[][] states={new int[]{android.R.attr.state_enabled},new int[]{android.R.attr.state_enabled,android.R.attr.state_pressed},new int[0],new int[]{android.R.attr.state_enabled,android.R.attr.state_selected}};
                    for(int i=0;i<4;i++){
                        View nativeView=expected.getChildAt(i),got=actual.getChildAt(i);assertEquals("left "+i,nativeView.getLeft(),got.getLeft());assertEquals("top "+i,nativeView.getTop(),got.getTop());assertEquals("width "+i,nativeView.getWidth(),got.getWidth());assertEquals("height "+i,nativeView.getHeight(),got.getHeight());assertShapePadding(nativeView,got);
                        android.graphics.drawable.Drawable nativeDrawing=shapeDrawing(nativeView),drawing=shapeDrawing(got);assertNotNull(drawing);assertTrue(drawing.isStateful());
                        for(int[] state:states){nativeDrawing.setState(state);drawing.setState(state);nativeDrawing.jumpToCurrentState();drawing.jumpToCurrentState();assertEquals("intrinsic width "+i,nativeDrawing.getIntrinsicWidth(),drawing.getIntrinsicWidth());assertEquals("intrinsic height "+i,nativeDrawing.getIntrinsicHeight(),drawing.getIntrinsicHeight());android.graphics.Rect n=new android.graphics.Rect(),d=new android.graphics.Rect();nativeDrawing.getPadding(n);drawing.getPadding(d);assertEquals("drawable padding "+i,n,d);int[] nPixels=vectorPixels(nativeDrawing),dPixels=vectorPixels(drawing);if(inline&&i==3){int changed=0,max=0;for(int at=0;at<nPixels.length;at++){assertEquals("vector alpha "+at,nPixels[at]>>>24,dPixels[at]>>>24);if(nPixels[at]!=dPixels[at])changed++;for(int shift:new int[]{0,8,16})max=Math.max(max,Math.abs((nPixels[at]>>>shift&255)-(dPixels[at]>>>shift&255)));}vectorQuantization[0]=Math.max(vectorQuantization[0],max);vectorQuantization[1]+=changed;assertTrue("Vector cache/direct raster RGB delta="+max+", changed pixels="+changed,max<=1);}else assertArrayEquals("state pixels "+i+Arrays.toString(state),nPixels,dPixels);}
                        nativeDrawing.setState(states[0]);drawing.setState(states[0]);
                    }
                    assertNotSame(actual.getChildAt(0).getBackground(),actual.getChildAt(1).getBackground());assertEquals(0xffac3424,vectorPixels(actual.getChildAt(1).getBackground())[24*48+24]);assertEquals(0xff2468ac,compositeColor());
                    String ns=" xmlns:android='http://schemas.android.com/apk/res/android'",head="<selector"+ns+">";String[] rejected={"<selector/>",head+"<item android:drawable='#ffffff' android:state_imaginary='true'/></selector>",head+"<item android:drawable='#ffffff' android:state_pressed='1'/></selector>",head+"<item><shape/><shape/></item></selector>","<selector"+ns+" android:constantSize='true'><item android:drawable='#ffffff'/></selector>","<inset"+ns+" android:drawable='#ffffff' android:insetLeft='-1dp'/>","<inset"+ns+" android:drawable='#ffffff' android:insetLeft='20%'/>","<inset"+ns+"/>","<layer-list"+ns+"><item android:drawable='#ffffff' android:gravity='center'/></layer-list>","<layer-list"+ns+"><item android:drawable='#ffffff' android:left='NaNdp'/></layer-list>","<layer-list"+ns+"><item android:drawable='@drawable/missing'/></layer-list>","<!DOCTYPE selector [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>"+head+"</selector>"};
                    for(String xml:rejected)try{shapePlugin(a).drawable(context,xml);fail("Unsupported composite accepted: "+xml);}catch(IOException expectedError){}
                    if(inline){
                        String[] badInline={"<inset"+ns+" android:drawable='#123456'><shape/></inset>","<inset"+ns+"><shape/><shape/></inset>",head+"<item><level-list/></item></selector>","<inset"+ns+"><shape xmlns:x='urn:unexpected' x:shape='oval'/></inset>"};
                        for(String xml:badInline)try{shapePlugin(a).drawable(context,xml);fail("Invalid inline drawable accepted");}catch(IOException expectedError){}
                        Map<String,String> collision=Collections.singletonMap("@drawable/__termux_inline_1","<shape"+ns+"><solid android:color='#cc2244'/></shape>");
                        try{android.graphics.drawable.Drawable isolated=shapePlugin(a).drawable(context,"<layer-list"+ns+"><item><shape><solid android:color='#2244cc'/></shape></item><item android:left='24px' android:drawable='@drawable/__termux_inline_1'/></layer-list>",collision);
                        int[] color=vectorPixels(isolated);assertEquals(0xff2244cc,color[24*48+12]);assertEquals(0xffcc2244,color[24*48+36]);}catch(IOException error){throw new AssertionError(error);}
                    }
                    assertTrue(((TextView)find(R.id.ide_designer_status)).getText().toString().contains(context.getString(R.string.ide_designer_ready)));assertFalse(model(a).canUndo());
                });
                clickNode(scenario,"0");property(scenario,context,"android:theme","@style/"+redTheme);await(scenario,a->compositeColor()==0xffac3424);press(scenario,context,R.string.ide_undo);await(scenario,a->compositeColor()==0xff2468ac);press(scenario,context,R.string.ide_redo);await(scenario,a->compositeColor()==0xffac3424);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&compositeColor()==0xffac3424&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-"+evidence+".png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                File output=new File(context.getCacheDir(),"ide-layout-"+evidence+"-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());if(!path.startsWith("layout/"))assertEquals(files.get(path),read(new File(res,path)));Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}assertEquals(manifestXml,read(manifest));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_drawable_instances",4).put("states_per_instance",4).put("native_pixels_intrinsics_padding_geometry",true).put("separate_widget_themes_and_instances",true).put("history_recreate_editor_undo_save",true).put("resources_unchanged",true).put("rejected_inputs",inline?16:12).put("inline_children",inline).put("vector_max_rgb_delta",vectorQuantization[0]).put("vector_changed_pixel_samples",vectorQuantization[1]).put("vector_alpha_exact",true).put("private_name_collision_isolated",inline).put("gradle_sync_runs",0).put("private_candidate_cache_used",true);Files.write(new File(context.getCacheDir(),"ide-layout-"+evidence+"-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static byte[] readBytes(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}
    private static int compositeColor(){if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0)instanceof ViewGroup))return 0;ViewGroup root=(ViewGroup)canvas().getChildAt(0);if(root.getChildCount()<1||root.getChildAt(0).getBackground()==null)return 0;return vectorPixels(root.getChildAt(0).getBackground())[24*48+24];}
    @Test(timeout=180000) public void shapePluginNativeGeometryPixelsThemePaddingHistoryAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-shape-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/shape_main.xml"),manifest=new File(source,"AndroidManifest.xml");
        Map<String,String> files=new LinkedHashMap<>();for(String path:new String[]{"layout/shape_main.xml","values/shape_styles.xml","drawable/shape_panel.xml","drawable/shape_round.xml","drawable/shape_gradient2.xml","drawable/shape_gradient3.xml","drawable/shape_oval.xml","drawable/shape_dash.xml","drawable/shape_mark.xml"}){
            File file=new File(res,path);assertTrue(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());String text=shapeAsset(test,path);files.put(path,text);workspace.write(file,text);
        }
        String disk=files.get("layout/shape_main.xml"),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application android:theme='@style/ShapeBase'><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}String sha=pin.getProperty("sha256");File cache=new File(context.getFilesDir(),"ide-components/downloads/ide-designer-drawables-"+pin.getProperty("version")+".archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());
        try(InputStream in=test.getAssets().open("designer-drawables.jar");OutputStream out=new FileOutputStream(cache)){byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);}assertEquals(Long.parseLong(pin.getProperty("size")),cache.length());
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","shape_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertFalse(new File(context.getFilesDir(),"ide-components/install/designer-drawables-"+sha+".jar").exists());assertFalse(model(a).canUndo());});await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->find(R.id.ide_designer_drawings)==null&&shapeColor()==0xff2468ac);
                scenario.onActivity(a->{
                    int theme=test.getResources().getIdentifier("ShapeBase","style",test.getPackageName()),fixture=test.getResources().getIdentifier("shape_main","layout",test.getPackageName());assertTrue(theme!=0&&fixture!=0);android.content.res.Resources.Theme local=test.getResources().newTheme();local.applyStyle(theme,true);
                    ViewGroup expected=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(test,local)).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);expected.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));expected.layout(0,0,expected.getMeasuredWidth(),expected.getMeasuredHeight());
                    assertArrayEquals("panel pixels",vectorPixels(expected.getBackground()),vectorPixels(actual.getBackground()));assertShapePadding(expected,actual);assertEquals(6,actual.getChildCount());
                    for(int i=0;i<6;i++){
                        View nativeView=expected.getChildAt(i),got=actual.getChildAt(i);assertEquals("left "+i,nativeView.getLeft(),got.getLeft());assertEquals("top "+i,nativeView.getTop(),got.getTop());assertEquals("width "+i,nativeView.getWidth(),got.getWidth());assertEquals("height "+i,nativeView.getHeight(),got.getHeight());
                        android.graphics.drawable.Drawable nativeDrawing=shapeDrawing(nativeView),drawing=shapeDrawing(got);assertEquals(nativeDrawing.getIntrinsicWidth(),drawing.getIntrinsicWidth());assertEquals(nativeDrawing.getIntrinsicHeight(),drawing.getIntrinsicHeight());
                        if(i==0)assertArrayEquals(((android.graphics.drawable.GradientDrawable)nativeDrawing).getCornerRadii(),((android.graphics.drawable.GradientDrawable)drawing).getCornerRadii(),0.001f);
                        assertArrayEquals("drawable pixels "+i,vectorPixels(nativeDrawing),vectorPixels(drawing));assertShapePadding(nativeView,got);
                    }
                    String ns=" xmlns:android='http://schemas.android.com/apk/res/android'",head="<shape"+ns+">",gradient=" android:startColor='#123456' android:endColor='#abcdef'";
                    String[] rejected={head+"<gradient"+gradient+" android:type='radial'/></shape>","<shape"+ns+" android:shape='ring'/>",head+"<solid android:color='@color/missing'/></shape>",head+"<gradient"+gradient+" android:angle='13'/></shape>",head+"<solid><solid/></solid></shape>",head+"<solid/><solid/></shape>",head+"<stroke android:dashWidth='0dp' android:dashGap='1dp'/></shape>",head+"<padding android:left='999999dp'/></shape>",head+"<corners android:radius='NaNdp'/></shape>","<shape"+ns+" android:tint='#ffffff'/>","<selector/>","<!DOCTYPE shape [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>"+head+"</shape>",head+"<gradient"+gradient+" android:centerX='50%'/></shape>",head+"<gradient"+gradient+" android:useLevel='true'/></shape>"};
                    for(String xml:rejected)try{shapePlugin(a).drawable(context,xml);fail("Unsupported XML accepted: "+xml);}catch(IOException expectedError){}
                    assertTrue(((TextView)find(R.id.ide_designer_status)).getText().toString().contains(context.getString(R.string.ide_designer_ready)));assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());
                });
                clickNode(scenario,"0");property(scenario,context,"android:theme","@style/ShapeRed");await(scenario,a->shapeColor()==0xffac3424);press(scenario,context,R.string.ide_undo);await(scenario,a->shapeColor()==0xff2468ac);press(scenario,context,R.string.ide_redo);await(scenario,a->shapeColor()==0xffac3424);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&shapeColor()==0xffac3424&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-shape.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                for(Map.Entry<String,String> entry:files.entrySet())if(!entry.getKey().equals("layout/shape_main.xml"))assertEquals(entry.getValue(),read(new File(res,entry.getKey())));assertEquals(manifestXml,read(manifest));File output=new File(context.getCacheDir(),"ide-layout-shape-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_pixel_instances",7).put("shape_instances",6).put("vector_compatibility",true).put("native_intrinsics_geometry_padding",true).put("asymmetric_fractional_corners_and_fallback",true).put("two_three_color_gradient_defaults",true).put("fractional_dashes_and_argb_shorthand",true).put("rejected_cases",14).put("widget_theme_history_recreate_save",true).put("resources_unchanged",true).put("private_verified_candidate_cache",true).put("real_public_download_verified",false).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-shape-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static String shapeAsset(Context context,String path)throws IOException{try(InputStream in=context.getAssets().open("layout-shape/res/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private static android.graphics.drawable.Drawable shapeDrawing(View view){return view instanceof ImageView?((ImageView)view).getDrawable():view.getBackground();}
    private static void assertShapePadding(View expected,View actual){assertEquals(expected.getPaddingLeft(),actual.getPaddingLeft());assertEquals(expected.getPaddingTop(),actual.getPaddingTop());assertEquals(expected.getPaddingRight(),actual.getPaddingRight());assertEquals(expected.getPaddingBottom(),actual.getPaddingBottom());}
    private static int shapeColor(){if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0)instanceof ViewGroup))return 0;ViewGroup root=(ViewGroup)canvas().getChildAt(0);if(root.getChildCount()<1||!(root.getChildAt(0).getBackground()instanceof android.graphics.drawable.GradientDrawable))return 0;android.content.res.ColorStateList color=((android.graphics.drawable.GradientDrawable)root.getChildAt(0).getBackground()).getColor();return color==null?0:color.getDefaultColor();}
    private static com.termux.ide.plugin.api.DrawablePlugin shapePlugin(IdeActivity a){try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("session");f.setAccessible(true);return((IdeEditorSession)f.get(a)).layoutDesign.drawablePlugin;}catch(Exception error){throw new AssertionError(error);}}
    @Test(timeout=180000) public void onDemandVectorPluginNativePixelsThemesHistoryRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-vector-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/vector_main.xml"),manifest=new File(source,"AndroidManifest.xml");
        Map<String,String> files=new LinkedHashMap<>();for(String path:new String[]{"layout/vector_main.xml","layout/vector_rows.xml","values/vector_theme.xml","drawable/vector_icon.xml","drawable/vector_unsupported.xml"}){
            File file=new File(res,path);assertTrue(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());String text=vectorAsset(test,"res/"+path);files.put(path,text);workspace.write(file,text);
        }
        String disk=files.get("layout/vector_main.xml"),manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='com.termux.ide.designerfixture'><application android:theme='@style/VectorBase'><activity android:name='.MainActivity' android:exported='true'/></application></manifest>";workspace.write(manifest,manifestXml);
        File downloads=new File(context.getFilesDir(),"ide-components/downloads"),cache=new File(downloads,"ide-designer-drawables-"+vectorPluginVersion(context)+".archive");assertFalse("Do not replace a previous download",cache.exists());assertTrue(downloads.isDirectory()||downloads.mkdirs());
        Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){pin.load(in);}String sha=pin.getProperty("sha256");
        // Private verified staging of the candidate. The UI still invokes the production downloader/cache path.
        try(InputStream in=test.getAssets().open("designer-drawables.jar");OutputStream out=new FileOutputStream(cache)){byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);}
        assertEquals(Long.parseLong(pin.getProperty("size")),cache.length());
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","vector_main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&find(R.id.ide_designer_drawings)!=null);
                scenario.onActivity(a->{assertFalse(model(a).canUndo());assertFalse(new File(context.getFilesDir(),"ide-components/install/designer-drawables-"+sha+".jar").exists());assertEquals(disk,model(a).xml());});
                await(scenario,a->find(R.id.ide_designer_drawings).performClick());await(scenario,a->canvas()!=null&&find(R.id.ide_designer_drawings)==null&&vectorColor(0)==0xff2468ac);
                scenario.onActivity(a->{
                    int theme=test.getResources().getIdentifier("VectorBase","style",test.getPackageName()),fixture=test.getResources().getIdentifier("vector_main","layout",test.getPackageName());assertTrue(theme!=0&&fixture!=0);android.content.res.Resources.Theme local=test.getResources().newTheme();local.applyStyle(theme,true);
                    ViewGroup nativeRoot=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(test,local)).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);
                    nativeRoot.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));nativeRoot.layout(0,0,nativeRoot.getMeasuredWidth(),nativeRoot.getMeasuredHeight());
                    assertEquals(6,actual.getChildCount());for(int i=0;i<5;i++){
                        View expected=nativeRoot.getChildAt(i),got=actual.getChildAt(i);assertEquals("width "+i,expected.getWidth(),got.getWidth());assertEquals("height "+i,expected.getHeight(),got.getHeight());
                        android.graphics.drawable.Drawable expectedDrawing=expected instanceof ImageView?((ImageView)expected).getDrawable():expected.getBackground(),gotDrawing=got instanceof ImageView?((ImageView)got).getDrawable():got.getBackground();
                        assertArrayEquals("vector pixels "+i,vectorPixels(expectedDrawing),vectorPixels(gotDrawing));
                        if(expected instanceof ImageView){assertEquals(((ImageView)expected).getScaleType(),((ImageView)got).getScaleType());assertEquals(((ImageView)expected).getAdjustViewBounds(),((ImageView)got).getAdjustViewBounds());}
                    }
                    assertEquals(0xffac3424,vectorColor(1));assertEquals(0xffac3424,vectorColor(3));assertNotSame(((ImageView)actual.getChildAt(1)).getDrawable(),((ImageView)actual.getChildAt(3)).getDrawable());assertTrue(((TextView)find(R.id.ide_designer_status)).getText().toString().contains("vector_unsupported"));assertFalse(model(a).canUndo());
                });
                clickNode(scenario,"0");property(scenario,context,"android:theme","@style/VectorRed");await(scenario,a->vectorColor(0)==0xffac3424);press(scenario,context,R.string.ide_undo);await(scenario,a->vectorColor(0)==0xff2468ac);press(scenario,context,R.string.ide_redo);await(scenario,a->vectorColor(0)==0xffac3424);
                // Resource picker keeps a reference; @null clears the rendered image without removing XML data.
                press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:src"));onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@null")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->((ImageView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getDrawable()==null);press(scenario,context,R.string.ide_undo);await(scenario,a->vectorColor(0)==0xffac3424);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&vectorColor(0)==0xffac3424&&find(R.id.ide_designer_drawings)==null);screenshot(context,"ide-layout-vector.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertTrue(after.get().contains("@drawable/vector_icon"));assertTrue(after.get().contains("?attr/vectorDrawable"));for(Map.Entry<String,String> entry:files.entrySet())if(!entry.getKey().equals("layout/vector_main.xml"))assertEquals(entry.getValue(),read(new File(res,entry.getKey())));assertEquals(manifestXml,read(manifest));
                File output=new File(context.getCacheDir(),"ide-layout-vector-output");assertTrue(output.isDirectory()||output.mkdirs());for(String path:files.keySet()){File target=new File(output,"res/"+path);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),read(new File(res,path)).getBytes(StandardCharsets.UTF_8));}Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_vector_drawables",5).put("pixel_equality",true).put("no_install_before_enable",true).put("production_prepare_from_private_verified_cache",true).put("widget_theme_and_include_merge",true).put("image_scale_and_adjust",true).put("unsupported_selector_warning",true).put("reference_picker_null_clear",true).put("history_recreate_editor_undo_save",true).put("resource_files_unchanged",true).put("gradle_sync_runs",0).put("real_public_download_verified",false).put("candidate_plugin_kept_installed",true);Files.write(new File(context.getCacheDir(),"ide-layout-vector-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static String vectorPluginVersion(Context context)throws IOException{Properties p=new Properties();try(InputStream in=context.getAssets().open("ide/drawables/component.properties")){p.load(in);}return p.getProperty("version");}
    private static String vectorAsset(Context context,String path)throws IOException{try(InputStream in=context.getAssets().open("layout-vector/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private static int[] vectorPixels(android.graphics.drawable.Drawable drawable){assertNotNull(drawable);android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888);android.graphics.Rect bounds=new android.graphics.Rect(drawable.getBounds());drawable.setBounds(0,0,48,48);drawable.draw(new android.graphics.Canvas(bitmap));drawable.setBounds(bounds);int[] pixels=new int[48*48];bitmap.getPixels(pixels,0,48,0,0,48,48);bitmap.recycle();return pixels;}
    private static int vectorColor(int at){if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0)instanceof ViewGroup))return 0;ViewGroup root=(ViewGroup)canvas().getChildAt(0);if(root.getChildCount()<=at||!(root.getChildAt(at)instanceof ImageView))return 0;ImageView image=(ImageView)root.getChildAt(at);if(image.getDrawable()==null||image.getDrawable().getClass().getName().startsWith("android."))return 0;return vectorPixels(image.getDrawable())[24*48+24];}
    @Test(timeout=240000) public void parentLayoutParamsNativeParityFallbackMergeRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),testContext=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-params-theme-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String disk=paramsThemeAsset(testContext,"layout/params_theme_probe.xml"),styles=paramsThemeAsset(testContext,"values/params_theme.xml"),panel=paramsThemeAsset(testContext,"layout/params_theme_panel.xml"),rows=paramsThemeAsset(testContext,"layout/params_theme_rows.xml");String manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/ParamsProbeTheme'><activity android:name='com.termux.ide.designerfixture.MainActivity' android:exported='true'/></application></manifest>";
        workspace.write(layout,disk);workspace.write(manifest,manifestXml);workspace.write(new File(res,"values/params_theme.xml"),styles);workspace.write(new File(res,"layout/params_theme_panel.xml"),panel);workspace.write(new File(res,"layout/params_theme_rows.xml"),rows);
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null&&canvas().getChildCount()==1&&((ViewGroup)canvas().getChildAt(0)).getChildCount()==11);
                scenario.onActivity(a->{
                    int theme=testContext.getResources().getIdentifier("ParamsProbeTheme","style",testContext.getPackageName()),fixture=testContext.getResources().getIdentifier("params_theme_probe","layout",testContext.getPackageName());assertTrue(theme!=0&&fixture!=0);android.content.res.Resources.Theme local=testContext.getResources().newTheme();local.applyStyle(theme,true);ViewGroup expected=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(testContext,local)).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);expected.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));expected.layout(0,0,expected.getMeasuredWidth(),expected.getMeasuredHeight());assertEquals(17,assertParamsTree("root",expected,actual));assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());
                    ViewGroup relative=(ViewGroup)actual.getChildAt(9);assertEquals(relative.getChildAt(0).getId(),((RelativeLayout.LayoutParams)relative.getChildAt(1).getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));
                });
                clickNode(scenario,"0");property(scenario,context,"android:layout_width","120dp");await(scenario,a->paramsFirst().getWidth()==Math.round(120*a.getResources().getDisplayMetrics().density));scenario.onActivity(a->assertEquals(Math.round(17*a.getResources().getDisplayMetrics().density),paramsFirst().getPaddingLeft()));press(scenario,context,R.string.ide_undo);await(scenario,a->paramsFirst().getWidth()==Math.round(96*a.getResources().getDisplayMetrics().density));press(scenario,context,R.string.ide_redo);await(scenario,a->paramsFirst().getWidth()==Math.round(120*a.getResources().getDisplayMetrics().density));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&paramsFirst().getWidth()==Math.round(120*a.getResources().getDisplayMetrics().density));screenshot(context,"ide-layout-params-theme.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(styles,read(new File(res,"values/params_theme.xml")));assertEquals(panel,read(new File(res,"layout/params_theme_panel.xml")));assertEquals(rows,read(new File(res,"layout/params_theme_rows.xml")));assertEquals(manifestXml,read(manifest));assertTrue(after.get().contains("?attr/paramsStyle"));assertTrue(after.get().contains("?attr/paramsHeight"));assertFalse(after.get().contains("777dp"));
                File output=new File(context.getCacheDir(),"ide-layout-params-theme-output");assertTrue(output.isDirectory()||output.mkdirs());for(String name:new String[]{"main.xml","params_theme_panel.xml","params_theme_rows.xml"})Files.write(new File(output,name).toPath(),read(new File(res,"layout/"+name)).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"params_theme.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_android_parity_views",17).put("native_geometry_margins_padding_text_color",true).put("separate_view_and_parent_layout_contexts",true).put("dynamic_style_separate_resolution",true).put("include_override_partial_and_unresolved_fallback",true).put("merge_actual_parent_context",true).put("nested_linear_frame_gravity_relative_anchor",true).put("direct_theme_defaults_ignore_widget_layout_defaults",true).put("edit_history_recreate_single_editor_undo",true).put("resource_and_manifest_bytes_unchanged",true).put("references_preserved_on_save",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-params-theme-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static TextView paramsFirst(){return(TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0);}
    private static int assertParamsTree(String path,View expected,View actual){
        assertEquals(path+" width",expected.getWidth(),actual.getWidth());assertEquals(path+" height",expected.getHeight(),actual.getHeight());assertEquals(path+" left",expected.getLeft(),actual.getLeft());assertEquals(path+" top",expected.getTop(),actual.getTop());assertEquals(path+" padding",expected.getPaddingLeft(),actual.getPaddingLeft());
        if(expected.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){assertTrue(path,actual.getLayoutParams() instanceof ViewGroup.MarginLayoutParams);ViewGroup.MarginLayoutParams e=(ViewGroup.MarginLayoutParams)expected.getLayoutParams(),a=(ViewGroup.MarginLayoutParams)actual.getLayoutParams();assertEquals(path+" lp.width",e.width,a.width);assertEquals(path+" lp.height",e.height,a.height);assertEquals(path+" margin.left",e.leftMargin,a.leftMargin);assertEquals(path+" margin.top",e.topMargin,a.topMargin);assertEquals(path+" margin.right",e.rightMargin,a.rightMargin);assertEquals(path+" margin.bottom",e.bottomMargin,a.bottomMargin);}
        if(expected instanceof TextView){assertTrue(path,actual instanceof TextView);assertEquals(path+" color",((TextView)expected).getCurrentTextColor(),((TextView)actual).getCurrentTextColor());assertEquals(path+" text",((TextView)expected).getText().toString(),((TextView)actual).getText().toString());}
        int count=1;if(expected instanceof ViewGroup){assertTrue(path,actual instanceof ViewGroup);ViewGroup e=(ViewGroup)expected,a=(ViewGroup)actual;assertEquals(path+" children",e.getChildCount(),a.getChildCount());for(int i=0;i<e.getChildCount();i++)count+=assertParamsTree(path+"/"+i,e.getChildAt(i),a.getChildAt(i));}return count;
    }
    private static String paramsThemeAsset(Context context,String path)throws IOException{try(InputStream in=context.getAssets().open("layout-params-theme/res/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    @Test(timeout=240000) public void styleThemeNativeParityPickerIncludeRecreateAndSave()throws Exception {styleThemeNativeParityBody(false);}
    @Test(timeout=240000) public void originalIncludeThemeParityPickerRecreateAndSave()throws Exception {styleThemeNativeParityBody(true);}
    private void styleThemeNativeParityBody(boolean original)throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),testContext=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-style-theme-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String fixtureXml=styleThemeAsset(testContext,"layout/style_theme_probe.xml");String disk=original?fixtureXml.replaceFirst("<LinearLayout ","<LinearLayout android:alpha=\"1\" "):fixtureXml,styles=styleThemeAsset(testContext,"values/style_theme.xml"),panel=styleThemeAsset(testContext,"layout/style_theme_panel.xml"),rows=styleThemeAsset(testContext,"layout/style_theme_rows.xml");
        String manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/OverlayProbeTheme'><activity android:name='com.termux.ide.designerfixture.MainActivity' android:exported='true'/></application></manifest>";
        workspace.write(layout,disk);workspace.write(manifest,manifestXml);workspace.write(new File(res,"values/style_theme.xml"),styles);workspace.write(new File(res,"layout/style_theme_panel.xml"),panel);workspace.write(new File(res,"layout/style_theme_rows.xml"),rows);
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);
                if(original){onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());await(scenario,a->canvas()!=null&&canvas().getChildCount()==1&&canvas().getChildAt(0).getTag(R.id.ide_designer_widget_models)!=null);}
                await(scenario,a->model(a)!=null&&canvas()!=null&&canvas().getChildCount()==1&&((ViewGroup)canvas().getChildAt(0)).getChildCount()==9);
                scenario.onActivity(a->{
                    int theme=testContext.getResources().getIdentifier("OverlayProbeTheme","style",testContext.getPackageName()),fixture=testContext.getResources().getIdentifier("style_theme_probe","layout",testContext.getPackageName());assertTrue(theme!=0&&fixture!=0);android.content.res.Resources.Theme local=testContext.getResources().newTheme();local.applyStyle(theme,true);
                    ViewGroup expected=(ViewGroup)LayoutInflater.from(new android.view.ContextThemeWrapper(testContext,local)).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);expected.measure(View.MeasureSpec.makeMeasureSpec(canvas().getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(canvas().getHeight(),View.MeasureSpec.EXACTLY));expected.layout(0,0,expected.getMeasuredWidth(),expected.getMeasuredHeight());assertEquals(9,expected.getChildCount());
                    for(int i=0;i<9;i++){
                        TextView nativeText=(TextView)(i==0?((ViewGroup)expected.getChildAt(0)).getChildAt(0):expected.getChildAt(i)),previewText=(TextView)(i==0?((ViewGroup)actual.getChildAt(0)).getChildAt(0):actual.getChildAt(i));assertEquals("node "+i+" color",nativeText.getCurrentTextColor(),previewText.getCurrentTextColor());assertEquals("node "+i+" text",nativeText.getText().toString(),previewText.getText().toString());
                    }
                    for(int i:new int[]{4,5,6}){assertEquals("include "+i+" width",expected.getChildAt(i).getWidth(),actual.getChildAt(i).getWidth());assertEquals("include "+i+" margin",expected.getChildAt(i).getLeft(),actual.getChildAt(i).getLeft());}
                    if(original)try{
                        Object owner=actual.getTag(R.id.ide_designer_widget_models);assertNotNull(owner);Object root=owner.getClass().getMethod("boundModel",View.class).invoke(owner,actual);
                        assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",root.getClass().getMethod("get",int.class).invoke(root,4).getClass().getName());
                        assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",root.getClass().getMethod("get",int.class).invoke(root,5).getClass().getName());
                        assertEquals("com.itsaky.androidide.inflater.internal.ViewImpl",root.getClass().getMethod("get",int.class).invoke(root,6).getClass().getName());
                    }catch(ReflectiveOperationException error){throw new AssertionError(error);}
                    assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());
                });
                clickNode(scenario,"0");press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("style"));onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@style/OverlayWrapGreen")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->styleThemeSubtreeColor()==0xff287038);
                press(scenario,context,R.string.ide_undo);await(scenario,a->styleThemeSubtreeColor()==0xff2468ac);press(scenario,context,R.string.ide_redo);await(scenario,a->styleThemeSubtreeColor()==0xff287038);AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&styleThemeSubtreeColor()==0xff287038);screenshot(context,"ide-layout-style-theme.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(styles,read(new File(res,"values/style_theme.xml")));assertEquals(panel,read(new File(res,"layout/style_theme_panel.xml")));assertEquals(rows,read(new File(res,"layout/style_theme_rows.xml")));assertEquals(manifestXml,read(manifest));assertEquals("@style/OverlayWrapGreen",new IdeLayoutDocument(after.get()).element("0").getAttribute("style"));assertTrue(after.get().contains("?attr/overlayPanelStyle"));assertFalse(after.get().contains("#287038"));
                File output=new File(context.getCacheDir(),"ide-layout-style-theme-output");assertTrue(output.isDirectory()||output.mkdirs());for(String name:new String[]{"main.xml","style_theme_panel.xml","style_theme_rows.xml"})Files.write(new File(output,name).toPath(),read(new File(res,"layout/"+name)).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"style_theme.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("original_include_model_wrappers",original).put("native_android_parity_nodes",9).put("style_inherited_overlay_and_xml_precedence",true).put("explicit_null_blocks_style_overlay",true).put("theme_selected_once_style_re_resolved",true).put("include_root_suppression_and_merge_propagation",true).put("native_include_params",true).put("widget_defaults_and_appearance_do_not_select_overlay",true).put("style_picker_history_and_recreate",true).put("single_editor_undo_redo",true).put("resources_and_manifest_unchanged",true).put("references_preserved_on_save",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),original?"ide-original-include-ui.json":"ide-layout-style-theme-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static int styleThemeSubtreeColor(){return((TextView)((ViewGroup)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getChildAt(0)).getCurrentTextColor();}
    private static String styleThemeAsset(Context context,String path)throws IOException{try(InputStream in=context.getAssets().open("layout-style-theme/res/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    @Test(timeout=240000) public void manifestApplicationActivityThemeSourcesNoneRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-manifest-theme-"+UUID.randomUUID()),source=new File(project,"app/src/main"),res=new File(source,"res"),layout=new File(res,"layout/main.xml"),manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";
        String disk="<LinearLayout"+ns+" android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><!-- theme comes from Manifest --><TextView style='?attr/widgetStyle' android:text='Manifest default'/></LinearLayout>";
        String manifestXml="<manifest"+ns+" package='com.termux.ide.designerfixture'><application android:label='Manifest theme fixture' android:theme='@style/AppTheme'><activity android:name='.MainActivity' android:theme='@style/ActivityTheme' android:exported='true'/><activity android:name='android.app.Activity'/></application></manifest>";
        String styles="<resources><attr name='widgetStyle' format='reference'/><style name='AppTheme' parent=''><item name='android:colorAccent'>#2468ac</item><item name='widgetStyle'>@style/Tile</item><item name='android:windowBackground'>#f0f4ff</item></style><style name='ActivityTheme' parent='AppTheme'><item name='android:colorAccent'>#b02030</item><item name='android:windowBackground'>#fff4f0</item></style><style name='Tile' parent=''><item name='android:layout_width'>200dp</item><item name='android:layout_height'>56dp</item><item name='android:textAppearance'>@style/Appearance</item><item name='android:padding'>8dp</item></style><style name='Appearance' parent=''><item name='android:textColor'>?android:attr/colorAccent</item><item name='android:textSize'>18sp</item></style></resources>";
        workspace.write(layout,disk);workspace.write(manifest,manifestXml);workspace.write(new File(res,"values/styles.xml"),styles);
        workspace.write(new File(res, "values/runtime.xml"),
            "<resources><style name='Runtime.Theme' parent='ActivityTheme'>"
            + "<item name='android:colorAccent'>#246030</item><item name='android:windowBackground'>#efffef</item>"
            + "</style></resources>");
        workspace.write(new File(res, "layout/activity_home.xml"),
            "<LinearLayout" + ns + " android:layout_width='match_parent' android:layout_height='match_parent'>"
            + "<include layout='@layout/home_panel'/></LinearLayout>");
        workspace.write(new File(res, "layout/home_panel.xml"), "<merge><include layout='@layout/main'/></merge>");
        workspace.write(new File(source, "java/com/termux/ide/designerfixture/MainActivity.java"),
            "package com.termux.ide.designerfixture; import com.termux.ide.designerfixture.databinding.ActivityHomeBinding;"
            + " class MainActivity extends android.app.Activity { protected void onCreate(android.os.Bundle state) {"
            + " super.onCreate(state); setTheme(getIntent().getBooleanExtra(\"green\", false) ? R.style.Runtime_Theme : R.style.ActivityTheme);"
            + " ActivityHomeBinding binding = ActivityHomeBinding.inflate(getLayoutInflater()); setContentView(binding.getRoot()); } }");
        String autoLabel = context.getString(R.string.ide_designer_theme_automatic_activity,
            "com.termux.ide.designerfixture.MainActivity", "@style/ActivityTheme");
        String runtimeLabel=context.getString(R.string.ide_designer_runtime_theme,"@style/Runtime.Theme");
        String appLabel=context.getString(R.string.ide_designer_theme_application,"@style/AppTheme"),activityLabel=context.getString(R.string.ide_designer_theme_activity,"com.termux.ide.designerfixture.MainActivity","@style/ActivityTheme"),inheritedLabel=context.getString(R.string.ide_designer_theme_activity,"android.app.Activity","@style/AppTheme"),none=context.getString(R.string.ide_designer_theme_none);
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);
                await(scenario,a->manifestTheme(0xffb02030,0xfffff4f0,autoLabel));scenario.onActivity(a->{assertEquals(disk,model(a).xml());assertFalse(model(a).changed());assertFalse(model(a).canUndo());});
                selectTheme(scenario,context,runtimeLabel);await(scenario,a->manifestTheme(0xff246030,0xffefffef,runtimeLabel));
                scenario.recreate();await(scenario,a->model(a)!=null&&manifestTheme(0xff246030,0xffefffef,runtimeLabel));
                selectTheme(scenario,context,appLabel);await(scenario,a->manifestTheme(0xff2468ac,0xfff0f4ff,appLabel));
                selectTheme(scenario,context,context.getString(R.string.ide_designer_theme_automatic));
                await(scenario,a->manifestTheme(0xffb02030,0xfffff4f0,autoLabel));
                selectTheme(scenario,context,activityLabel);await(scenario,a->manifestTheme(0xffb02030,0xfffff4f0,activityLabel));scenario.recreate();await(scenario,a->model(a)!=null&&manifestTheme(0xffb02030,0xfffff4f0,activityLabel));
                // Equal theme references retain distinct source choices (Activity versus manual style).
                selectTheme(scenario,context,"@style/ActivityTheme");await(scenario,a->manifestTheme(0xffb02030,0xfffff4f0,"@style/ActivityTheme"));scenario.recreate();await(scenario,a->model(a)!=null&&manifestTheme(0xffb02030,0xfffff4f0,"@style/ActivityTheme"));
                selectTheme(scenario,context,none);await(scenario,a->themeSourceText().equals(none)&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==android.graphics.Color.WHITE);scenario.recreate();await(scenario,a->model(a)!=null&&canvas()!=null&&themeSourceText().equals(none)&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==android.graphics.Color.WHITE);
                selectTheme(scenario,context,inheritedLabel);await(scenario,a->manifestTheme(0xff2468ac,0xfff0f4ff,inheritedLabel));selectTheme(scenario,context,appLabel);await(scenario,a->manifestTheme(0xff2468ac,0xfff0f4ff,appLabel));scenario.onActivity(a->{assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());});
                clickNode(scenario,"0");property(scenario,context,"android:text","Edited Manifest sample");AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&manifestTheme(0xff2468ac,0xfff0f4ff,appLabel));screenshot(context,"ide-layout-manifest-theme.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(manifestXml,read(manifest));assertEquals(styles,read(new File(res,"values/styles.xml")));assertTrue(after.get().contains("?attr/widgetStyle"));assertFalse(after.get().contains("AppTheme"));assertFalse(after.get().contains("#2468ac"));
                File output=new File(context.getCacheDir(),"ide-layout-manifest-theme-output");assertTrue(output.isDirectory()||output.mkdirs());Files.write(new File(output,"main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"styles.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"AndroidManifest.xml").toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("automatic_activity_from_binding_and_include",true).put("conditional_runtime_choice_and_recreate",true).put("manual_activity_theme_and_application_fallback",true).put("manual_style_and_activity_source_distinct",true).put("source_caption",true).put("none_and_sources_survive_recreate",true).put("choices_do_not_modify_xml_or_undo",true).put("manifest_and_styles_unchanged",true).put("single_editor_undo_redo",true).put("saved_references_preserved",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-manifest-theme-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static String themeSourceText(){View source=find(R.id.ide_designer_theme_source);return source instanceof TextView?((TextView)source).getText().toString():"";}
    private static boolean manifestTheme(int textColor,int background,String label){return canvas()!=null&&canvas().getChildCount()==1&&canvas().getChildAt(0) instanceof ViewGroup&&((ViewGroup)canvas().getChildAt(0)).getChildCount()==1&&appearanceFirst().getCurrentTextColor()==textColor&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==background&&themeSourceText().equals(label);}
    @Test(timeout=240000) public void textAppearanceNativeParityPickerRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext(),testContext=InstrumentationRegistry.getInstrumentation().getContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-appearance-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String disk=appearanceAsset(testContext,"layout/appearance_probe.xml"),styles=appearanceAsset(testContext,"values/appearance.xml");workspace.write(layout,disk);workspace.write(new File(res,"values/appearance.xml"),styles);
        try{
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->model(a)!=null&&canvas()!=null);
                selectTheme(scenario,context,"@style/AppearanceProbeTheme");await(scenario,a->canvas()!=null&&((ViewGroup)canvas().getChildAt(0)).getChildCount()==3);
                scenario.onActivity(a->{
                    int theme=testContext.getResources().getIdentifier("AppearanceProbeTheme","style",testContext.getPackageName()),fixture=testContext.getResources().getIdentifier("appearance_probe","layout",testContext.getPackageName());assertTrue(theme!=0&&fixture!=0);
                    // Compare local values only; framework parent theme resolution is outside this preview subset.
                    android.content.res.Resources.Theme local=testContext.getResources().newTheme();local.applyStyle(theme,true);
                    android.view.ContextThemeWrapper themed=new android.view.ContextThemeWrapper(testContext,local);
                    ViewGroup nativeRoot=(ViewGroup)LayoutInflater.from(themed).inflate(fixture,null),actual=(ViewGroup)canvas().getChildAt(0);
                    for(int i=0;i<3;i++)assertAppearanceEquals("node "+i,(TextView)nativeRoot.getChildAt(i),(TextView)actual.getChildAt(i));
                    assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());assertEquals(0,actual.getChildAt(0).getPaddingLeft());
                });
                clickNode(scenario,"0");press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:textAppearance"));
                onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@style/AppearanceLarge")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->appearanceFirst().getTypeface().equals(android.graphics.Typeface.create("serif",android.graphics.Typeface.ITALIC)));
                scenario.onActivity(a->{assertEquals(0xff105030,appearanceFirst().getCurrentTextColor());assertEquals(Math.round(20*a.getResources().getDisplayMetrics().scaledDensity),appearanceFirst().getTextSize(),.1f);assertNull(appearanceFirst().getTransformationMethod());});
                press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:textColor"));onView(withId(android.R.id.button3)).inRoot(isDialog()).perform(click());await(scenario,a->appearanceFirst().getCurrentTextColor()==0xff226688);
                press(scenario,context,R.string.ide_undo);await(scenario,a->appearanceFirst().getCurrentTextColor()==0xff105030);press(scenario,context,R.string.ide_redo);await(scenario,a->appearanceFirst().getCurrentTextColor()==0xff226688);
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&canvas()!=null&&appearanceFirst().getCurrentTextColor()==0xff226688);scenario.onActivity(a->assertEquals(android.graphics.Typeface.create("serif",android.graphics.Typeface.ITALIC),appearanceFirst().getTypeface()));screenshot(context,"ide-layout-appearance.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(styles,read(new File(res,"values/appearance.xml")));IdeLayoutDocument saved=new IdeLayoutDocument(read(layout));assertEquals("@style/AppearanceLarge",saved.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"textAppearance"));assertEquals("?attr/appearanceChoice",saved.element("1").getAttributeNS(IdeLayoutDocument.ANDROID,"textAppearance"));assertFalse(saved.element("0").hasAttributeNS(IdeLayoutDocument.ANDROID,"fontFamily"));
                File output=new File(context.getCacheDir(),"ide-layout-appearance-output");assertTrue(output.isDirectory()||output.mkdirs());Files.write(new File(output,"main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"appearance.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("native_android_parity_nodes",3).put("native_android_color_size_typeface_hint_caps_spacing",true).put("xml_style_widget_theme_over_appearance",true).put("inherited_appearance_picker",true).put("appearance_does_not_supply_layout_params",true).put("explicit_override_remove_and_designer_history",true).put("theme_and_appearance_survive_recreate",true).put("single_editor_undo_redo",true).put("resource_file_unchanged",true).put("references_preserved_on_save",true).put("gradle_sync_runs",0);Files.write(new File(context.getCacheDir(),"ide-layout-appearance-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static String appearanceAsset(Context context,String path)throws IOException{try(InputStream in=context.getAssets().open("layout-appearance/res/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private static TextView appearanceFirst(){return(TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0);}
    private static String transformed(TextView view){return view.getTransformationMethod()==null?view.getText().toString():view.getTransformationMethod().getTransformation(view.getText(),view).toString();}
    private static void assertAppearanceEquals(String label,TextView expected,TextView actual){assertEquals(label+" color",expected.getCurrentTextColor(),actual.getCurrentTextColor());assertEquals(label+" hint",expected.getCurrentHintTextColor(),actual.getCurrentHintTextColor());assertEquals(label+" size",expected.getTextSize(),actual.getTextSize(),.1f);assertEquals(label+" typeface",expected.getTypeface(),actual.getTypeface());assertEquals(label+" spacing",expected.getLetterSpacing(),actual.getLetterSpacing(),.001f);assertEquals(label+" caps",transformed(expected),transformed(actual));}
    @Test(timeout=240000) public void previewThemePickerOverlayRecreateNoneAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-theme-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";
        String disk="<LinearLayout"+ns+" android:orientation='vertical' android:layout_width='match_parent' android:layout_height='match_parent'><!-- keep theme reference --><TextView style='?attr/widgetStyle' android:layout_width='160dp' android:text='Theme sample'/><LinearLayout android:theme='@style/Overlay' android:layout_width='match_parent' android:layout_height='64dp'><TextView style='@style/Tile' android:text='Subtree overlay'/></LinearLayout><include layout='@layout/panel' android:theme='@style/Overlay' android:layout_width='180dp' android:layout_height='56dp'/></LinearLayout>";
        String panel="<TextView"+ns+" android:theme='@style/RootTheme' style='@style/Tile' android:text='Included overlay'/>";
        String styles="<resources><attr name='tone' format='color'/><attr name='widgetStyle' format='reference'/><style name='PreviewBlue' parent=''><item name='tone'>#2468ac</item><item name='widgetStyle'>@style/Tile</item><item name='android:windowBackground'>#f0f4ff</item></style><style name='PreviewRed' parent='PreviewBlue'><item name='tone'>#b02030</item></style><style name='Overlay' parent=''><item name='tone'>#287038</item><item name='android:windowBackground'>#000000</item></style><style name='RootTheme' parent=''><item name='tone'>#ff00ff</item></style><style name='Tile' parent=''><item name='android:layout_width'>180dp</item><item name='android:layout_height'>56dp</item><item name='android:layout_marginLeft'>9dp</item><item name='android:textColor'>?attr/tone</item><item name='android:textSize'>18sp</item><item name='android:padding'>8dp</item></style></resources>";
        workspace.write(layout,disk);workspace.write(new File(res,"layout/panel.xml"),panel);workspace.write(new File(res,"values/styles.xml"),styles);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);
                await(scenario,a->model(a)!=null&&canvas()!=null);selectTheme(scenario,context,"@style/PreviewBlue");await(scenario,a->themeGeometry(a,0xff2468ac));
                scenario.onActivity(a->{assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());assertFalse(model(a).changed());assertFalse(((Button)find(android.R.id.button1)).isEnabled());});
                selectTheme(scenario,context,"@style/PreviewRed");await(scenario,a->themeGeometry(a,0xffb02030));
                scenario.recreate();await(scenario,a->model(a)!=null&&themeGeometry(a,0xffb02030));
                selectTheme(scenario,context,context.getString(R.string.ide_designer_theme_none));
                await(scenario,a->canvas()!=null&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==android.graphics.Color.WHITE);
                scenario.recreate();await(scenario,a->model(a)!=null&&canvas()!=null&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==android.graphics.Color.WHITE);
                scenario.onActivity(a->{assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());});
                selectTheme(scenario,context,"@style/PreviewBlue");await(scenario,a->themeGeometry(a,0xff2468ac));
                clickNode(scenario,"0");property(scenario,context,"android:text","Edited theme sample");AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));
                scenario.recreate();await(scenario,a->model(a)!=null&&themeGeometry(a,0xff2468ac)&&model(a).xml().equals(after.get()));screenshot(context,"ide-layout-theme.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertTrue(after.get().contains("?attr/widgetStyle"));assertEquals("@style/Overlay",new IdeLayoutDocument(after.get()).element("1").getAttributeNS(IdeLayoutDocument.ANDROID,"theme"));assertFalse(after.get().contains("#2468ac"));assertEquals(panel,read(new File(res,"layout/panel.xml")));assertEquals(styles,read(new File(res,"values/styles.xml")));
                File output=new File(context.getCacheDir(),"ide-layout-theme-output");assertTrue(output.isDirectory()||output.mkdirs());
                Files.write(new File(output,"main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"panel.xml").toPath(),panel.getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"styles.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("preview_theme_picker",true).put("theme_attributes_and_widget_style",true).put("subtree_overlay_isolation",true).put("include_theme_overrides_root",true).put("include_layout_params",true).put("selected_window_background_only",true).put("selection_and_none_survive_recreate",true).put("theme_selection_does_not_edit_xml_or_history",true).put("single_editor_undo_redo",true).put("resource_files_unchanged",true).put("references_preserved_on_save",true).put("gradle_sync_runs",0);
            Files.write(new File(context.getCacheDir(),"ide-layout-theme-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static void selectTheme(ActivityScenario<IdeActivity> scenario,Context context,String reference){press(scenario,context,R.string.ide_designer_theme);onData(equalTo(reference)).inRoot(isDialog()).perform(click());}
    private static boolean themeGeometry(IdeActivity activity,int color){
        if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0) instanceof LinearLayout))return false;ViewGroup root=(ViewGroup)canvas().getChildAt(0);if(root.getChildCount()!=3)return false;
        if(!(root.getChildAt(0) instanceof TextView)||!(root.getChildAt(1) instanceof ViewGroup)||!(root.getChildAt(2) instanceof TextView))return false;ViewGroup subtree=(ViewGroup)root.getChildAt(1);if(subtree.getChildCount()!=1)return false;
        TextView first=(TextView)root.getChildAt(0),nested=(TextView)subtree.getChildAt(0),included=(TextView)root.getChildAt(2);float density=activity.getResources().getDisplayMetrics().density;
        return first.getCurrentTextColor()==color&&nested.getCurrentTextColor()==0xff287038&&included.getCurrentTextColor()==0xff287038&&first.getWidth()==Math.round(160*density)&&first.getHeight()==Math.round(56*density)&&included.getWidth()==Math.round(180*density)&&included.getHeight()==Math.round(56*density)&&included.getLeft()==0&&((android.graphics.drawable.ColorDrawable)canvas().getBackground()).getColor()==0xfff0f4ff;
    }
    @Test(timeout=240000) public void localStyleInheritancePickerExplicitOverrideRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-layout-style-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";
        String disk="<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<LinearLayout"+ns+" android:orientation='vertical' android:layout_width='match_parent' android:layout_height='match_parent'><!-- keep 😀 --><TextView style='@style/Tile' android:layout_width='140dp' android:text='Explicit' android:textColor='#105030'/><include layout='@layout/panel' style='@style/Slot' android:id='@+id/styled_panel'/></LinearLayout>";
        String panel="<TextView"+ns+" style='@style/Tile.Warm'/>";
        String styles="<resources><color name='accent'>#2468ac</color><color name='warm'>#b02030</color><dimen name='gap'>8dp</dimen><style name='Tile' parent=''><item name='android:layout_width'>120dp</item><item name='android:layout_height'>48dp</item><item name='android:textColor'>@color/accent</item><item name='android:textSize'>16sp</item><item name='android:textStyle'>bold</item><item name='android:padding'>@dimen/gap</item><item name='android:text'>From base</item></style><style name='Tile.Warm'><item name='android:textColor'>@color/warm</item><item name='android:textStyle'>italic</item><item name='android:text'>Warm style</item></style><style name='Slot' parent=''><item name='android:layout_width'>160dp</item><item name='android:layout_height'>64dp</item><item name='android:layout_marginTop'>10dp</item></style></resources>";
        workspace.write(layout,disk);workspace.write(new File(res,"layout/panel.xml"),panel);workspace.write(new File(res,"values/styles.xml"),styles);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_layout_designer);
                await(scenario,a->styleGeometry(a));
                scenario.onActivity(a->{
                    TextView first=(TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0),included=(TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(1);
                    assertEquals("Explicit",first.getText().toString());assertEquals(0xff105030,first.getCurrentTextColor());assertEquals(android.graphics.Typeface.BOLD,first.getTypeface().getStyle());
                    assertEquals(Math.round(8*a.getResources().getDisplayMetrics().density),first.getPaddingLeft());
                    assertEquals(16*a.getResources().getDisplayMetrics().scaledDensity,first.getTextSize(),.1f);
                    assertEquals("Warm style",included.getText().toString());assertEquals(0xffb02030,included.getCurrentTextColor());assertEquals(android.graphics.Typeface.ITALIC,included.getTypeface().getStyle());
                    assertEquals(a.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());
                });
                clickNode(scenario,"0");press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);
                scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("style"));
                onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@style/Tile.Warm")).inRoot(isDialog()).perform(click());
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->styleGeometry(a)&&((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getTypeface().getStyle()==android.graphics.Typeface.ITALIC);
                scenario.onActivity(a->{assertEquals(0xff105030,((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getCurrentTextColor());assertEquals("@style/Tile.Warm",model(a).element("0").getAttribute("style"));assertFalse(model(a).element("0").hasAttributeNS(IdeLayoutDocument.ANDROID,"padding"));});
                // Removing an explicit XML override reveals the inherited style; it does not
                // materialize computed attributes into the source document.
                press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);
                scenario.onActivity(a->((EditText)find(R.id.ide_designer_attribute)).setText("android:textColor"));
                onView(withId(android.R.id.button3)).inRoot(isDialog()).perform(click());
                await(scenario,a->styleGeometry(a)&&((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getCurrentTextColor()==0xffb02030);
                press(scenario,context,R.string.ide_undo);await(scenario,a->((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getCurrentTextColor()==0xff105030);
                press(scenario,context,R.string.ide_redo);assertEquals(disk,read(layout));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));
                scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&styleGeometry(a));
                scenario.onActivity(a->assertEquals(0xffb02030,((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getCurrentTextColor()));
                screenshot(context,"ide-layout-style.png");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_save);
                await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(panel,read(new File(res,"layout/panel.xml")));assertEquals(styles,read(new File(res,"values/styles.xml")));
                assertTrue(after.get().contains("@style/Tile.Warm"));assertTrue(after.get().contains("<!-- keep 😀 -->"));assertFalse(after.get().contains("textColor"));
                File output=new File(context.getCacheDir(),"ide-layout-style-output");assertTrue(output.isDirectory()||output.mkdirs());
                Files.write(new File(output,"main.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"panel.xml").toPath(),panel.getBytes(StandardCharsets.UTF_8));Files.write(new File(output,"styles.xml").toPath(),styles.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("local_style_inheritance",true).put("explicit_xml_overrides_style",true).put("style_reference_picker",true).put("remove_override_reveals_parent_style",true)
                .put("styled_include_layout_params",true).put("text_color_size_weight_padding",true).put("snapshot_survives_recreate",true).put("single_editor_undo_redo",true)
                .put("style_and_layout_references_not_flattened",true).put("resource_files_unchanged",true).put("gradle_sync_runs",0);
            Files.write(new File(context.getCacheDir(),"ide-layout-style-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static boolean styleGeometry(IdeActivity activity){
        if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0) instanceof LinearLayout))return false;
        ViewGroup root=(ViewGroup)canvas().getChildAt(0);if(root.getChildCount()!=2)return false;View first=root.getChildAt(0),second=root.getChildAt(1);float density=activity.getResources().getDisplayMetrics().density;
        return first instanceof TextView&&second instanceof TextView&&first.getWidth()==Math.round(140*density)&&first.getHeight()==Math.round(48*density)&&second.getWidth()==Math.round(160*density)&&second.getHeight()==Math.round(64*density)&&second.getTop()==first.getBottom()+Math.round(10*density);
    }
    @Test(timeout=240000) public void includedMergeSelectionReferencePickerDragRecreateAndSave()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-layout-includes-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";
        String disk="<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<LinearLayout"+ns+" android:orientation='vertical' android:layout_width='match_parent' android:layout_height='match_parent'><!-- keep 😀 --><include layout='@layout/rows'/><include layout='@layout/panel' android:id='@+id/panel'/><TextView android:layout_width='match_parent' android:layout_height='48dp' android:text='Tail'/></LinearLayout>";
        String rows="<merge"+ns+"><TextView android:layout_width='match_parent' android:layout_height='48dp' android:text='@string/title'/><TextView android:layout_width='match_parent' android:layout_height='48dp' android:text='Row two'/></merge>";
        String panel="<LinearLayout"+ns+" android:orientation='vertical' android:layout_width='match_parent' android:layout_height='48dp'><TextView android:layout_width='match_parent' android:layout_height='48dp' android:text='Panel one'/></LinearLayout>";
        String alternate="<TextView"+ns+" android:layout_width='match_parent' android:layout_height='48dp' android:text='Alternate'/>";
        String values="<resources><string name='title'>Included row</string></resources>";
        workspace.write(layout,disk);workspace.write(new File(res,"layout/rows.xml"),rows);workspace.write(new File(res,"layout/panel.xml"),panel);workspace.write(new File(res,"layout/alternate.xml"),alternate);workspace.write(new File(res,"values/values.xml"),values);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->includedChildren(4));
                scenario.onActivity(a->{
                    ViewGroup root=(ViewGroup)canvas().getChildAt(0);assertEquals("Included row",((TextView)root.getChildAt(0)).getText().toString());
                    assertEquals("0",root.getChildAt(0).getTag());assertEquals("0",root.getChildAt(1).getTag());
                    assertEquals(a.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());
                });
                int[] tap=new int[2];scenario.onActivity(a->{
                    View panelText=((ViewGroup)((ViewGroup)canvas().getChildAt(0)).getChildAt(2)).getChildAt(0);
                    panelText.getLocationOnScreen(tap);tap[0]+=Math.round(panelText.getWidth()*canvas().getScaleX()/2);tap[1]+=Math.round(panelText.getHeight()*canvas().getScaleY()/2);
                });
                android.app.UiAutomation automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();long tapTime=SystemClock.uptimeMillis();
                event(automation,tapTime,MotionEvent.ACTION_DOWN,tap[0],tap[1]);event(automation,tapTime,MotionEvent.ACTION_UP,tap[0],tap[1]);
                scenario.onActivity(a->assertEquals("1",model(a).selected()));
                press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);
                scenario.onActivity(a->assertEquals("layout",((EditText)find(R.id.ide_designer_attribute)).getText().toString()));
                onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());
                onData(equalTo("@layout/alternate")).inRoot(isDialog()).perform(click());
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->includedChildren(4)&&((ViewGroup)canvas().getChildAt(0)).getChildAt(2) instanceof TextView);
                scenario.onActivity(a->assertEquals("Alternate",((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(2)).getText().toString()));
                press(scenario,context,R.string.ide_undo);await(scenario,a->includedChildren(4)&&((ViewGroup)canvas().getChildAt(0)).getChildAt(2) instanceof LinearLayout);
                press(scenario,context,R.string.ide_redo);
                // The palette chooses a valid layout before adding any XML node; cancel is atomic.
                clickNode(scenario,"");scenario.onActivity(a->((Spinner)find(R.id.ide_designer_palette)).setSelection(IdeLayoutDocument.WIDGETS.indexOf("include")));
                AtomicReference<String> beforeAdd=new AtomicReference<>();scenario.onActivity(a->beforeAdd.set(model(a).xml()));
                press(scenario,context,R.string.ide_designer_add);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                scenario.onActivity(a->assertEquals(beforeAdd.get(),model(a).xml()));
                press(scenario,context,R.string.ide_designer_add);onData(equalTo("@layout/panel")).inRoot(isDialog()).perform(click());
                await(scenario,a->includedChildren(5));scenario.onActivity(a->assertEquals("@layout/panel",model(a).element("3").getAttribute("layout")));
                // Five rendered children represent four XML siblings: moving the merge include
                // to the end must use the original sibling boundary, not the rendered count.
                closeSoftKeyboard();clickNode(scenario,"0");SystemClock.sleep(150);int[] points=new int[4];
                scenario.onActivity(a->{View source=node("0"),target=(View)canvas().getParent();int[] origin=new int[2];source.getLocationOnScreen(origin);points[0]=origin[0]+source.getWidth()/2;points[1]=origin[1]+source.getHeight()/2;target.getLocationOnScreen(origin);float scale=canvas().getScaleY();points[2]=origin[0]+Math.round(40*a.getResources().getDisplayMetrics().density*scale);points[3]=origin[1]+Math.round(canvas().getHeight()*scale*.9f);});
                drag(points);await(scenario,a->model(a)!=null&&model(a).element("3").getAttribute("layout").equals("@layout/rows"));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));
                scenario.recreate();await(scenario,a->model(a)!=null&&model(a).selected().equals("3")&&includedChildren(5));
                scenario.onActivity(a->{ViewGroup root=(ViewGroup)canvas().getChildAt(0);assertEquals("Included row",((TextView)root.getChildAt(3)).getText().toString());assertEquals("3",root.getChildAt(4).getTag());assertTrue(model(a).canUndo());});
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));assertEquals(disk,read(layout));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_save);
                await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                assertEquals(rows,read(new File(res,"layout/rows.xml")));assertEquals(panel,read(new File(res,"layout/panel.xml")));assertEquals(alternate,read(new File(res,"layout/alternate.xml")));assertEquals(values,read(new File(res,"values/values.xml")));
                assertTrue(after.get().contains("<!-- keep 😀 -->"));assertTrue(after.get().contains("<include"));assertFalse(after.get().contains("Included row"));
                File output=new File(context.getCacheDir(),"ide-layout-includes-output");assertTrue(output.isDirectory()||output.mkdirs());
                for(String filename:new String[]{"main.xml","rows.xml","panel.xml","alternate.xml"})Files.write(new File(output,filename).toPath(),Files.readAllBytes(new File(res,"layout/"+filename).toPath()));
                Files.write(new File(output,"values.xml").toPath(),values.getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("transparent_merge_children",true).put("included_text_selects_original_include",true).put("layout_reference_picker",true)
                .put("include_palette_choose_cancel_add",true).put("physical_drag_maps_expanded_to_xml_indices",true).put("snapshot_and_selection_survive_recreate",true)
                .put("single_editor_undo_redo",true).put("referenced_files_unchanged",true).put("saved_xml_retains_include_references",true).put("gradle_sync_runs",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-layout-includes-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static boolean includedChildren(int count){return canvas()!=null&&canvas().getChildCount()==1&&canvas().getChildAt(0) instanceof LinearLayout&&((LinearLayout)canvas().getChildAt(0)).getChildCount()==count;}
    @Test(timeout=180000) public void rtlPreviewReordersHorizontalChildrenAtAuthoredIncludeBoundaries() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        SharedPreferences recent=app.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=prefs.getAll(),previousRecent=recent.getAll();
        boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-rtl-layout-drag-"+UUID.randomUUID());
        File layout=new File(project,"app/src/main/res/layout/main.xml"),rows=new File(layout.getParentFile(),"rows.xml");
        assertTrue(layout.getParentFile().mkdirs());
        String namespace=" xmlns:android='http://schemas.android.com/apk/res/android'";
        String child="<TextView android:layout_width='64dp' android:layout_height='64dp' android:text='%s'/>";
        String disk="<LinearLayout"+namespace+" android:layout_width='match_parent' android:layout_height='match_parent'>"
            +String.format(child,"Source")+"<include layout='@layout/rows'/>"+String.format(child,"End")+"</LinearLayout>";
        String merged="<merge"+namespace+">"+String.format(child,"One")+String.format(child,"Two")+"</merge>";
        workspace.write(layout,disk);
        workspace.write(rows,merged);
        try {
            IdePreference.setEnabled(app,true);
            prefs.edit().putBoolean("automaticXmlCompletion",false).putBoolean("treeSitter",false).commit();
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})
                    await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,app,R.string.ide_layout_designer);
                press(scenario,app,R.string.ide_designer_configuration);
                scenario.onActivity(a->{
                    ArrayList<View> options=new ArrayList<>();
                    for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())
                        root.findViewsWithText(options,app.getString(R.string.ide_designer_direction),View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                    for(View option:options)if(option instanceof Spinner&&option.isShown()){
                        ((Spinner)option).setSelection(2);
                        return;
                    }
                    fail("Layout direction selector");
                });
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->{
                    if(!includedChildren(4))return false;
                    LinearLayout root=(LinearLayout)canvas().getChildAt(0);
                    return root.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL
                        && root.getChildAt(0).getContext().getPackageName().equals(com.termux.ide.plugin.api.LayoutArchivePlugin.PACKAGE)
                        && root.getChildAt(0).getLeft()>root.getChildAt(3).getLeft();
                });
                closeSoftKeyboard();
                clickNode(scenario,"0");
                int[] points=new int[4];
                scenario.onActivity(a->{
                    View source=node("0"), rendered=((ViewGroup)canvas().getChildAt(0)).getChildAt(3);
                    int[] origin=new int[2];
                    source.getLocationOnScreen(origin);
                    points[0]=origin[0]+source.getWidth()/2;
                    points[1]=origin[1]+source.getHeight()/2;
                    rendered.getLocationOnScreen(origin);
                    points[2]=origin[0]+Math.max(2,Math.round(rendered.getWidth()*canvas().getScaleX()/5));
                    points[3]=origin[1]+Math.round(rendered.getHeight()*canvas().getScaleY()/2);
                });
                drag(points);
                await(scenario,a->model(a).element("0").getTagName().equals("include")
                    && model(a).element("2").getAttributeNS(IdeLayoutDocument.ANDROID,"text").equals("Source"));
                AtomicReference<String> reordered=new AtomicReference<>();
                scenario.onActivity(a->reordered.set(model(a).xml()));
                press(scenario,app,R.string.ide_designer_xml);
                onView(isAssignableFrom(IdeCodeEditor.class)).inRoot(isDialog()).check((view, error)->{
                    if(error!=null)throw error;
                    IdeCodeEditor preview=(IdeCodeEditor)view;
                    assertFalse(preview.isEditable());
                    assertEquals(reordered.get(),preview.getText().toString());
                });
                ClipboardManager clipboard=app.getSystemService(ClipboardManager.class);
                AtomicReference<ClipData> previousClip=new AtomicReference<>();
                scenario.onActivity(a->previousClip.set(clipboard.getPrimaryClip()));
                try {
                    onView(withText(R.string.ide_designer_copy_xml)).inRoot(isDialog()).perform(click());
                    await(scenario,a->{
                        ClipData clip=clipboard.getPrimaryClip();
                        return clip!=null&&reordered.get().contentEquals(clip.getItemAt(0).getText());
                    });
                } finally {
                    scenario.onActivity(a->{
                        ClipData prior=previousClip.get();
                        if(prior==null)clipboard.clearPrimaryClip();else clipboard.setPrimaryClip(prior);
                    });
                }
                press(scenario,app,R.string.ide_undo);
                await(scenario,a->model(a).xml().equals(disk));
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            }
            assertEquals(disk,read(layout));
            assertEquals(merged,read(rows));
        } finally {
            restore(prefs,previous);
            restore(recent,previousRecent);
            IdePreference.setEnabled(app,enabled);
            workspace.deleteProject(project);
        }
    }

    @Test(timeout=180000) public void relativeLayoutRtlPropertiesRecreateAndEditorUndo()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-relative-layout-"+UUID.randomUUID()),layout=new File(project,"app/src/main/res/layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());
        String disk="<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<RelativeLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\" android:layoutDirection=\"rtl\"><!-- keep 😀 --><TextView android:id=\"@+id/anchor\" android:layout_width=\"40dp\" android:layout_height=\"20dp\" android:layout_alignParentStart=\"true\" android:layout_marginStart=\"8dp\" android:text=\"Anchor\"/><TextView android:id=\"@+id/follower\" android:layout_width=\"40dp\" android:layout_height=\"20dp\" android:layout_toEndOf=\"@id/anchor\" android:layout_below=\"@id/anchor\" android:text=\"Follower\"/></RelativeLayout>";
        workspace.write(layout,disk);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->editor(a).restoreSelection(0,1));
                menu(scenario,context,R.string.ide_layout_designer);
                await(scenario,a->relativeGeometry(a,8));
                scenario.onActivity(a->{
                    assertEquals(0,a.getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL);
                    assertTrue(IdeLayoutDocument.WIDGETS.contains("RelativeLayout"));
                    assertEquals(a.getString(R.string.ide_designer_ready),((TextView)find(R.id.ide_designer_status)).getText().toString());
                });
                // Check the actual properties dialog, rather than the model list alone.
                clickNode(scenario,"1");press(scenario,context,R.string.ide_designer_properties);
                await(scenario,a->find(R.id.ide_designer_attribute)!=null);
                scenario.onActivity(a->{
                    ViewGroup fields=(ViewGroup)find(R.id.ide_designer_attribute).getParent();Spinner properties=(Spinner)fields.getChildAt(0);
                    Set<String> names=new HashSet<>();for(int i=0;i<properties.getCount();i++)names.add(String.valueOf(properties.getItemAtPosition(i)));
                    assertTrue(names.contains("android:layout_below"));assertTrue(names.contains("android:layout_alignParentEnd"));
                    ((EditText)find(R.id.ide_designer_attribute)).setText("android:layout_below");
                    ((EditText)find(R.id.ide_designer_value)).setText("");
                });
                onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());
                onData(equalTo("@id/anchor")).inRoot(isDialog()).perform(click());
                scenario.onActivity(a->assertEquals("@id/anchor",((EditText)find(R.id.ide_designer_value)).getText().toString()));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                scenario.onActivity(a->{assertEquals(disk,model(a).xml());assertFalse(model(a).canUndo());});
                clickNode(scenario,"0");property(scenario,context,"android:layout_marginStart","20dp");
                await(scenario,a->relativeGeometry(a,20));
                assertEquals(disk,read(layout));
                // Add a relative container through the real palette and retain its history.
                clickNode(scenario,"");scenario.onActivity(a->((Spinner)find(R.id.ide_designer_palette)).setSelection(IdeLayoutDocument.WIDGETS.indexOf("RelativeLayout")));
                press(scenario,context,R.string.ide_designer_add);
                scenario.onActivity(a->assertEquals("RelativeLayout",model(a).element("2").getTagName()));
                press(scenario,context,R.string.ide_undo);await(scenario,a->relativeGeometry(a,20));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->after.set(model(a).xml()));
                scenario.recreate();await(scenario,a->model(a)!=null&&model(a).xml().equals(after.get())&&relativeGeometry(a,20));
                scenario.onActivity(a->assertTrue(model(a).canRedo()));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                assertEquals(disk,read(layout));assertTrue(after.get().contains("<!-- keep 😀 -->"));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_save);
                await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException error){return false;}});
                new IdeLayoutDocument(read(layout));
                Files.write(new File(context.getCacheDir(),"ide-relative-layout-output.xml").toPath(),read(layout).getBytes(StandardCharsets.UTF_8));
            }
            JSONObject metrics=new JSONObject().put("relative_native_geometry",true).put("rtl_with_host_rtl_disabled",true)
                .put("relative_property_picker",true).put("sibling_anchor_value_picker",true).put("relative_palette_add_undo",true).put("staged_history_survives_recreate",true)
                .put("single_editor_undo_redo",true).put("disk_unchanged_until_save",true).put("saved_xml_parse",true).put("gradle_sync_runs",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-relative-layout-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static boolean relativeGeometry(IdeActivity activity,int startMargin) {
        if(canvas()==null||canvas().getChildCount()!=1||!(canvas().getChildAt(0) instanceof RelativeLayout))return false;
        RelativeLayout root=(RelativeLayout)canvas().getChildAt(0);if(root.getWidth()==0||root.getChildCount()!=2)return false;
        View anchor=root.getChildAt(0),follower=root.getChildAt(1);
        return root.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL&&anchor.getRight()==root.getWidth()-Math.round(startMargin*activity.getResources().getDisplayMetrics().density)
            &&follower.getRight()==anchor.getLeft()&&follower.getTop()==anchor.getBottom();
    }
    @Test(timeout=240000) public void nativeDesignerEditDragHistoryRecreateApplySaveAndCancel()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-layout-designer-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/main.xml");
        assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(res,"values").mkdir());
        String disk="<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" xmlns:app=\"urn:test\" android:orientation=\"vertical\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\"><!-- keep 😀 --><TextView android:layout_width=\"wrap_content\" android:layout_height=\"48dp\" android:text=\"@string/title\" app:custom=\"keep\"/><Button android:layout_width=\"wrap_content\" android:layout_height=\"48dp\" android:text=\"Button\"/><LinearLayout android:layout_width=\"match_parent\" android:layout_height=\"100dp\" android:background=\"@color/panel\" android:orientation=\"vertical\"/><com.example.Custom android:layout_width=\"match_parent\" android:layout_height=\"48dp\" app:unknown=\"preserved\"/></LinearLayout>";
        workspace.write(layout,disk);workspace.write(new File(res,"values/designer.xml"),"<resources><string name='title'>Designer resource title</string><color name='panel'>#ddeeff</color></resources>");
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","res","layout","main.xml"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->editor(a).restoreSelection(0,1));
                menu(scenario,context,R.string.ide_layout_designer);
                await(scenario,a->canvas()!=null&&canvas().getHeight()>0);
                scenario.onActivity(a->{assertTrue(canvas().getParent() instanceof ViewGroup);assertTrue(((View)canvas().getParent()).getHeight()>100);assertEquals("Designer resource title",((TextView)((ViewGroup)canvas().getChildAt(0)).getChildAt(0)).getText().toString());assertTrue(((TextView)find(R.id.ide_designer_status)).getText().toString().contains("com.example.Custom"));});
                clickNode(scenario,"0");property(scenario,context,"android:text","Changed <&> 😀");
                scenario.onActivity(a->assertEquals("Changed <&> 😀",model(a).element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"text")));
                // Add/delete use the same staged document and do not touch editor/disk.
                clickNode(scenario,"");scenario.onActivity(a->((Spinner)find(R.id.ide_designer_palette)).setSelection(IdeLayoutDocument.WIDGETS.indexOf("CheckBox")));
                press(scenario,context,R.string.ide_designer_add);scenario.onActivity(a->assertEquals("CheckBox",model(a).element("4").getTagName()));
                press(scenario,context,R.string.ide_designer_remove);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                press(scenario,context,R.string.ide_undo);scenario.onActivity(a->assertEquals("CheckBox",model(a).element("4").getTagName()));press(scenario,context,R.string.ide_redo);
                // Physical long press/drag through Android's drag-and-drop dispatcher.
                clickNode(scenario,"0");SystemClock.sleep(150);int[] points=new int[4];scenario.onActivity(a->{View source=node("0"),target=(View)canvas().getParent();int[] origin=new int[2];source.getLocationOnScreen(origin);points[0]=origin[0]+source.getWidth()/2;points[1]=origin[1]+source.getHeight()/2;target.getLocationOnScreen(origin);float scale=canvas().getScaleY();points[2]=origin[0]+Math.round(40*a.getResources().getDisplayMetrics().density*scale);points[3]=origin[1]+Math.round(canvas().getHeight()*scale*.9f);});
                drag(points);await(scenario,a->model(a)!=null&&model(a).element("3").getTagName().equals("TextView"));
                press(scenario,context,R.string.ide_undo);scenario.onActivity(a->assertEquals("TextView",model(a).element("0").getTagName()));press(scenario,context,R.string.ide_redo);
                scenario.recreate();await(scenario,a->canvas()!=null&&model(a)!=null&&model(a).selected().equals("3"));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->{after.set(model(a).xml());assertTrue(model(a).canUndo());assertEquals(disk,editor(a).getText().toString());});
                screenshot(context);
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                assertEquals(disk,read(layout));assertTrue(after.get().contains("<!-- keep 😀 -->"));assertTrue(after.get().contains("app:custom=\"keep\""));assertTrue(after.get().contains("app:unknown=\"preserved\""));
                scenario.onActivity(a->{assertEquals(0,editor(a).getSelectionStart());assertEquals(1,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_layout_designer);await(scenario,a->canvas()!=null);clickNode(scenario,"3");property(scenario,context,"android:text","discarded");
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                scenario.onActivity(a->assertEquals(after.get(),editor(a).getText().toString()));
                menu(scenario,context,R.string.ide_save);await(scenario,a->{try{return read(layout).equals(after.get());}catch(IOException e){return false;}});
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));new IdeLayoutDocument(read(layout));
                // Invalid editor drafts must not open a designer or overwrite the saved file.
                for(String invalid:new String[]{"<LinearLayout>","<!DOCTYPE View [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><View>&x;</View>"}){
                    scenario.onActivity(a->editor(a).getText().replace(0,editor(a).length(),invalid));menu(scenario,context,R.string.ide_layout_designer);SystemClock.sleep(500);
                    scenario.onActivity(a->{assertNull(canvas());assertNull(model(a));assertEquals(invalid,editor(a).getText().toString());});assertEquals(after.get(),read(layout));
                }
            }
            JSONObject metrics=new JSONObject().put("native_widgets_and_local_resources",true).put("unsupported_data_preserved",true).put("attribute_add_remove_history",true).put("physical_native_drag_reorder",true).put("staged_history_selection_survive_recreate",true).put("single_editor_undo_redo_and_selection",true).put("cancel_without_editor_change",true).put("explicit_save_reopen_parse",true).put("invalid_xml_and_dtd_rejected",true).put("gradle_sync_runs",0).put("project_build_verified",false).put("new_component_builds",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-layout-designer-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static IdeLayoutDocument model(IdeActivity a){try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("session");f.setAccessible(true);IdeLayoutDesigner.Pending pending=((IdeEditorSession)f.get(a)).layoutDesign;return pending==null?null:pending.model;}catch(Exception e){throw new AssertionError(e);}}
    private static View find(int id){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){View v=root.findViewById(id);if(v!=null&&v.isShown())return v;}return null;}
    private static FrameLayout canvas(){return(FrameLayout)find(R.id.ide_designer_canvas);}
    private static View node(String path){ViewGroup tree=(ViewGroup)find(R.id.ide_designer_tree);if(tree!=null)for(int i=0;i<tree.getChildCount();i++)if(("layout-node:"+path).contentEquals(tree.getChildAt(i).getContentDescription()))return tree.getChildAt(i);return null;}
    private static void clickNode(ActivityScenario<IdeActivity> scenario,String path){await(scenario,a->{View v=node(path);return v!=null&&v.performClick();});}
    private static void press(ActivityScenario<IdeActivity> scenario,Context context,int label){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.findViewById(R.id.ide_designer_canvas)!=null)return clickLabel(root,context.getString(label));return false;});}
    private static void property(ActivityScenario<IdeActivity> scenario,Context context,String name,String value){press(scenario,context,R.string.ide_designer_properties);await(scenario,a->find(R.id.ide_designer_attribute)!=null);scenario.onActivity(a->{((EditText)find(R.id.ide_designer_attribute)).setText(name);((EditText)find(R.id.ide_designer_value)).setText(value);});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());}
    private static void drag(int[] p){android.app.UiAutomation ui=InstrumentationRegistry.getInstrumentation().getUiAutomation();long down=SystemClock.uptimeMillis();event(ui,down,MotionEvent.ACTION_DOWN,p[0],p[1]);SystemClock.sleep(1200);for(int i=1;i<=20;i++){event(ui,down,MotionEvent.ACTION_MOVE,p[0]+(p[2]-p[0])*i/20f,p[1]+(p[3]-p[1])*i/20f);SystemClock.sleep(30);}SystemClock.sleep(200);event(ui,down,MotionEvent.ACTION_UP,p[2],p[3]);SystemClock.sleep(300);}
    private static void event(android.app.UiAutomation ui,long down,int action,float x,float y){MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);try{assertTrue(ui.injectInputEvent(e,true));}finally{e.recycle();}}
    private static void screenshot(Context context)throws IOException{screenshot(context,"ide-layout-designer.png");}
    private static void screenshot(Context context,String name)throws IOException{SystemClock.sleep(200);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),name))){assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output));}finally{bitmap.recycle();}}
    private static void restore(SharedPreferences preferences,Map<String,?> previous){SharedPreferences.Editor edit=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)edit.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)edit.putInt(item.getKey(),(Integer)value);else if(value instanceof String)edit.putString(item.getKey(),(String)value);else if(value instanceof Long)edit.putLong(item.getKey(),(Long)value);else if(value instanceof Float)edit.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)edit.putStringSet(item.getKey(),(Set<String>)value);}assertTrue(edit.commit());}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+20000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Layout designer UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
