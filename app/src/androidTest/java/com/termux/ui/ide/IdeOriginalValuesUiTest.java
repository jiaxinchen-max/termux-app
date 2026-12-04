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
public class IdeOriginalValuesUiTest {
 @Test(timeout=240000) public void compiledValuesAndArraysReloadRetainDraftAndSaveReferences()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-original-values-"+UUID.randomUUID());File layout=new File(project,"res/layout/ids_main.xml");assertTrue(layout.getParentFile().mkdirs());
  File values=new File(project,"res/values/data.xml");assertTrue(values.getParentFile().mkdirs());String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><TextView android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='@string/alias' android:textColor='@color/ink'/><TextView android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='@string/literal'/><Spinner android:layout_width='wrap_content' android:layout_height='wrap_content' android:entries='@array/menu'/></LinearLayout>";workspace.write(layout,xml);workspace.write(values,IdeOriginalValuesDeviceTest.values("Before\\nSnow \\u2603"));
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));AtomicReference<String> after=new AtomicReference<>();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitValues("Before\nSnow ☃");assertNoNativeArchive(scenario);
    onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(replaceText("android:padding"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(replaceText("9dp"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitValues("Before\nSnow ☃");workspace.write(values,IdeOriginalValuesDeviceTest.values("After\\nSnow \\u2603"));awaitValues("After\nSnow ☃");scenario.recreate();awaitValues("After\nSnow ☃");assertNoNativeArchive(scenario);
    onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitValues("After\nSnow ☃");onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());awaitValues("After\nSnow ☃");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("padding=\"9dp\"")){after.set(text);return true;}return false;});assertEquals(xml,read(layout));assertTrue(after.get().contains("text=\"@string/alias\""));assertTrue(after.get().contains("entries=\"@array/menu\""));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));menu(scenario,app,R.string.ide_save);await(scenario,a->readQuiet(layout).equals(after.get()));assertEquals(IdeOriginalValuesDeviceTest.values("After\\nSnow \\u2603"),read(values));

   }
   assertEquals(before,jobs.read());Files.write(new File(app.getCacheDir(),"ide-original-values-ui.json").toPath(),new JSONObject().put("status","passed").put("original_compiled_text_escapes_color_and_array_rows",true).put("literal_reference_text_not_resolved_twice",true).put("no_aapt_image_archive",true).put("source_reload_recreate_and_draft_history",true).put("save_keeps_references_and_resource_source",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void assertNoNativeArchive(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("layoutDesigner");field.setAccessible(true);Object designer=field.get(a);field=IdeLayoutDesigner.class.getDeclaredField("pending");field.setAccessible(true);IdeLayoutDesigner.Pending pending=(IdeLayoutDesigner.Pending)field.get(designer);assertNotNull(pending.resources.styles.originalValues);assertNull(pending.images);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 private static void awaitValues(String expected){long end=android.os.SystemClock.uptimeMillis()+30000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;FrameLayout canvas=(FrameLayout)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof LinearLayout))return;LinearLayout root=(LinearLayout)canvas.getChildAt(0);TextView status=view.getRootView().findViewById(R.id.ide_designer_status);last.set(status.getText().toString());if(root.getChildCount()!=3||!(root.getChildAt(0) instanceof TextView)||!(root.getChildAt(1) instanceof TextView)||!(root.getChildAt(2) instanceof Spinner))return;TextView text=(TextView)root.getChildAt(0),literal=(TextView)root.getChildAt(1);android.widget.Adapter adapter=((Spinner)root.getChildAt(2)).getAdapter();ready[0]=expected.equals(text.getText().toString())&&text.getCurrentTextColor()==0xff112233&&"@string/title".equals(literal.getText().toString())&&adapter!=null&&adapter.getCount()==3&&expected.equals(adapter.getItem(0))&&"One\nItem".equals(adapter.getItem(1))&&"@string/title".equals(adapter.getItem(2));});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Compiled values not ready: "+expected+" "+last.get());}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
 private static String readQuiet(File file){try{return read(file);}catch(IOException e){return "";}}
}
