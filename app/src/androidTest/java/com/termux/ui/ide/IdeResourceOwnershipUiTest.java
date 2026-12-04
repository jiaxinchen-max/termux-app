package com.termux.ui.ide;

import android.content.*;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourceOwnershipUiTest {
 @Test(timeout=240000) public void sharedLayoutUsesDeclaredLibraryResourcesThemeAndReloadAcrossRecreation()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-resource-owner-"+UUID.randomUUID()),application=new File(project,"app"),library=new File(project,"library"),shared=new File(application,"shared/res"),own=new File(library,"src/main/res"),appRes=new File(application,"src/main/res"),layout=new File(shared,"layout/main.xml"),values=new File(own,"values/data.xml"),manifest=new File(library,"build/merged/AndroidManifest.xml");String xml="<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='200dp' a:layout_height='wrap_content' a:text='@string/title' a:textColor='?android:attr/textColorPrimary'/>";
  workspace.write(layout,xml);workspace.write(values,values("library-title"));workspace.write(new File(appRes,"values/data.xml"),"<resources><string name='title'>wrong-app-title</string><style name='WrongTheme'><item name='android:textColorPrimary'>#ffcc0000</item></style></resources>");workspace.write(manifest,"<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.owner.library'><application android:theme='@style/OwnerTheme'/></manifest>");workspace.write(new File(project,"settings.gradle"),"include ':app', ':library'\n");
  JSONObject applicationModel=module(application,":app","debug",appRes),libraryModel=module(library,":library","release",own);applicationModel.put("libraries",new JSONObject().put("library",new JSONObject().put("type","PROJECT").put("projectInfo",new JSONObject().put("projectPath",":library"))));libraryModel.put("gradleResourceInputs",new JSONObject().put("status","ok").put("agp","8.6.1").put("variant","release").put("layers",new JSONArray().put(new JSONObject().put("dependency",false).put("roots",new JSONArray().put(shared.getCanonicalPath()).put(own.getCanonicalPath())))).put("manifestInput",new JSONObject().put("status","ok").put("engine","AGP SingleArtifact.MERGED_MANIFEST").put("variant","release").put("path",manifest.getCanonicalPath())));
  JSONObject model=new JSONObject().put("project",project.getCanonicalPath()).put("configurationFingerprint",IdeModelFingerprint.capture(project)).put("toolchainIdentity",new IdeToolchain(app).identity()).put("syncedAt",1234).put("modules",new JSONArray().put(applicationModel).put(libraryModel));IdeProjectModelStore store=new IdeProjectModelStore(app.getFilesDir());store.write(project,model);
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  try{
   assertEquals(":app",new IdeModuleContexts(model).forFile(layout).path);assertEquals(":library",new IdeModuleContexts(model).forResourceFile(layout).path);assertEquals(Collections.singletonList(manifest.getCanonicalFile()),IdeMergedManifest.watchFiles(app,project,layout));
   IdeLayoutSourceSets selected=IdeLayoutSourceSets.detect(app,project,layout);assertNotNull(selected);assertTrue(selected.needed);assertEquals("test.owner.library",selected.namespace);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"app","shared","res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitTitle("library-title");assertOwner(scenario);scenario.recreate();awaitTitle("library-title");assertOwner(scenario);workspace.write(values,values("library-next"));awaitTitle("library-next");assertOwner(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
   }
   assertEquals(before,jobs.read());assertEquals(xml,new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8));assertEquals(1234,store.readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));Files.write(new File(app.getCacheDir(),"ide-resource-ownership-ui.json").toPath(),new JSONObject().put("status","passed").put("cached_agp_schema_fixture_not_new_gradle_sync",true).put("layout_physically_under_app_owned_by_library_release",true).put("original_agp_merger_native_color_and_text",true).put("manifest_and_watch_paths_share_declared_owner",true).put("recreate_and_values_observer_reload",true).put("author_xml_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);StringBuilder key=new StringBuilder();for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",b&255));for(String suffix:new String[]{".json",".json.bak",".json.new"})Files.deleteIfExists(new File(app.getFilesDir(),"ide-project-models/"+key+suffix).toPath());workspace.deleteProject(project);}
 }
 private static JSONObject module(File dir,String path,String variant,File... roots)throws Exception{JSONArray res=new JSONArray();for(File root:roots)res.put(root.getCanonicalPath());return new JSONObject().put("type","Android").put("variant",variant).put("metadata",new JSONObject().put("projectPath",path).put("projectDir",dir.getCanonicalPath()).put("namespace","test.owner."+path.substring(1))).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("name","main").put("resDirectories",res)));}
 private static String values(String title){return "<resources><string name='title'>"+title+"</string><style name='OwnerTheme'><item name='android:textColorPrimary'>#ff224466</item></style></resources>";}
 private static void assertOwner(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> error=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("layoutDesigner");f.setAccessible(true);Object designer=f.get(a);f=IdeLayoutDesigner.class.getDeclaredField("pending");f.setAccessible(true);IdeLayoutDesigner.Pending p=(IdeLayoutDesigner.Pending)f.get(designer);assertEquals("release",p.sourceSets.variant);assertTrue(p.sourceSetsPrepared);assertEquals("AGP :library · release",p.resources.manifest.source);assertEquals("@style/OwnerTheme",p.previewTheme);}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
 private static void awaitTitle(String expected){long end=android.os.SystemClock.uptimeMillis()+45000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;FrameLayout canvas=(FrameLayout)view;TextView status=view.getRootView().findViewById(R.id.ide_designer_status);TextView source=view.getRootView().findViewById(R.id.ide_designer_resource_source);last.set(status.getText()+" / "+source.getText());if(canvas.getChildCount()==1&&canvas.getChildAt(0) instanceof TextView){TextView text=(TextView)canvas.getChildAt(0);ready[0]=expected.contentEquals(text.getText())&&text.getCurrentTextColor()==0xff224466;last.set(last.get()+" / "+text.getText()+" / "+Integer.toHexString(text.getCurrentTextColor()));}});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Declared owner preview missing: "+expected+" "+last.get());}
}
