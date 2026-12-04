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
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static org.hamcrest.Matchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourceReloadUiTest {
 @Test(timeout=240000) public void resourceEditsNewQualifierAndManifestReloadWithoutLosingDraftOrHistory()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-resource-reload-"+UUID.randomUUID());File layout=new File(project,"res/layout/ids_main.xml");assertTrue(layout.getParentFile().mkdirs());
  File values=new File(project,"res/values/strings.xml"),child=new File(project,"res/layout/child.xml"),manifest=new File(project,"AndroidManifest.xml");assertTrue(values.getParentFile().mkdirs());
  String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><include layout='@layout/child'/></LinearLayout>";workspace.write(layout,xml);workspace.write(child,"<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='@string/title'/>");workspace.write(values,values("Before"));workspace.write(manifest,manifest("One"));
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));AtomicReference<String> after=new AtomicReference<>();
  AtomicReference<ResourcePlugin.TableRegistry> registryBeforeRecreate=new AtomicReference<>();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitPreview("Before",0xffff0000);
    onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(replaceText("android:padding"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(replaceText("13dp"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitPreview("Before",0xffff0000);
    workspace.write(values,values("After"));awaitPreview("After",0xffff0000);workspace.write(child,"<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='Included @string/title'/>");awaitPreview("Included @string/title",0xffff0000);
    workspace.write(child,"<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='@string/title'/>");awaitPreview("After",0xffff0000);workspace.write(manifest,manifest("Two"));awaitPreview("After",0xff00ff00);
    File qualified=new File(project,"res/values-v1/strings.xml");assertTrue(qualified.getParentFile().mkdirs());workspace.write(qualified,"<resources><string name='title'>Qualified</string></resources>");awaitPreview("Qualified",0xff00ff00);assertTrue(qualified.delete());assertTrue(qualified.getParentFile().delete());awaitPreview("After",0xff00ff00);
    onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());assertPadding(false);awaitPreview("After",0xff00ff00);onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());assertPadding(true);
    scenario.onActivity(activity->registryBeforeRecreate.set(registry(activity)));
    assertNotNull(registryBeforeRecreate.get());
    scenario.recreate();awaitPreview("After",0xff00ff00);assertPadding(true);
    scenario.onActivity(activity->{ResourcePlugin.TableRegistry current=registry(activity);assertNotNull(current);assertNotSame(registryBeforeRecreate.get(),current);});
    assertThrows(IOException.class,()->registryBeforeRecreate.get().compile("closed",app.getResources().getConfiguration(),"",Collections.emptyMap(),Collections.emptyList(),null));
    workspace.write(values,values("Latest"));awaitPreview("Latest",0xff00ff00);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitPreview("Latest",0xff00ff00);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("padding=\"13dp\"")){after.set(text);return true;}return false;});assertEquals(xml,read(layout));assertTrue(after.get().contains("layout=\"@layout/child\""));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));menu(scenario,app,R.string.ide_save);await(scenario,a->readQuiet(layout).equals(after.get()));assertEquals(values("Latest"),read(values));assertEquals(manifest("Two"),read(manifest));

   }
   assertEquals(before,jobs.read());Files.write(new File(app.getCacheDir(),"ide-resource-reload-ui.json").toPath(),new JSONObject().put("status","passed").put("values_and_include_file_events",true).put("new_and_removed_qualified_directory",true).put("source_manifest_application_theme_reloaded",true).put("draft_history_and_recreate_preserved",true).put("designer_registry_recreated_and_previous_closed",true).put("manual_refresh_uses_existing_plugin",true).put("single_editor_history_and_save",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static ResourcePlugin.TableRegistry registry(IdeActivity activity){
  try{
   java.lang.reflect.Field designer=IdeActivity.class.getDeclaredField("layoutDesigner");designer.setAccessible(true);
   java.lang.reflect.Field registry=IdeLayoutDesigner.class.getDeclaredField("resourceRegistry");registry.setAccessible(true);
   return (ResourcePlugin.TableRegistry)registry.get(designer.get(activity));
  }catch(ReflectiveOperationException error){throw new AssertionError(error);}
 }
 private static String values(String title){return "<resources><string name='title'>"+title+"</string><style name='One'><item name='android:windowBackground'>#ffff0000</item></style><style name='Two'><item name='android:windowBackground'>#ff00ff00</item></style></resources>";}
 private static String manifest(String theme){return "<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/"+theme+"'/></manifest>";}
 private static void awaitPreview(String text,int color){
  long end=android.os.SystemClock.uptimeMillis()+30000;AtomicReference<String> status=new AtomicReference<>("");
  while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView info=view.getRootView().findViewById(R.id.ide_designer_status);status.set(info==null?"":info.getText().toString());Button refresh=view.getRootView().findViewById(R.id.ide_designer_drawings);boolean idle=refresh.getText().toString().equals(view.getContext().getString(R.string.ide_designer_refresh_resources));ready[0]=idle&&findText(view,text)&&view.getBackground() instanceof android.graphics.drawable.ColorDrawable&&((android.graphics.drawable.ColorDrawable)view.getBackground()).getColor()==color;});if(ready[0])return;android.os.SystemClock.sleep(100);}
  throw new AssertionError("Resource preview not ready: "+text+" "+status.get());
 }
 private static void assertPadding(boolean expected){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View root=((ViewGroup)view).getChildAt(0);assertEquals(expected,root.getPaddingLeft()>0);});}
 private static boolean findText(View view,String text){if(view instanceof TextView&&((TextView)view).getText().toString().equals(text))return true;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(findText(((ViewGroup)view).getChildAt(i),text))return true;return false;}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
 private static String readQuiet(File file){try{return read(file);}catch(IOException e){return "";}}
}
