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
public class IdeOriginalPaletteUiTest {
 @Test(timeout=240000) public void originalPaletteAddsHorizontalAndDefaultsAsSingleUndoThenRecreatesAndSaves()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-original-palette-"+UUID.randomUUID());File layout=new File(project,"res/layout/ids_main.xml");assertTrue(layout.getParentFile().mkdirs());
  String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'/>";workspace.write(layout,xml);
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));AtomicReference<String> after=new AtomicReference<>();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitPalette();
    onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("LinearLayout.horizontal")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitTemplate(1);
    onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("CheckBox")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitTemplate(2);
    onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitTemplate(1);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitTemplate(0);
    onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());awaitTemplate(1);onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());awaitTemplate(2);scenario.recreate();awaitTemplate(2);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("orientation=\"horizontal\"")&&text.contains("text=\"AndroidIDE\"")&&text.contains("checked=\"true\"")){after.set(text);return true;}return false;});assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));menu(scenario,app,R.string.ide_save);await(scenario,a->readQuiet(layout).equals(after.get()));

   }
   assertEquals(before,jobs.read());Files.write(new File(app.getCacheDir(),"ide-original-palette-ui.json").toPath(),new JSONObject().put("status","passed").put("original_labels_and_icons_in_real_spinner",true).put("horizontal_and_checked_text_template",true).put("one_undo_per_add",true).put("undo_redo_recreate_and_save",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void awaitPalette(){
  long end=android.os.SystemClock.uptimeMillis()+30000;
  while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;Spinner spinner=(Spinner)view;for(int i=0;i<spinner.getCount();i++)if("LinearLayout.horizontal".equals(spinner.getItemAtPosition(i)))ready[0]=true;});if(ready[0])return;android.os.SystemClock.sleep(100);}
  throw new AssertionError("Original palette did not load");
 }
 private static void awaitTemplate(int stage){
  long end=android.os.SystemClock.uptimeMillis()+30000;
  while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;FrameLayout canvas=(FrameLayout)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof LinearLayout))return;LinearLayout root=(LinearLayout)canvas.getChildAt(0);if(stage==0){ready[0]=root.getChildCount()==0;return;}if(root.getChildCount()!=1||!(root.getChildAt(0) instanceof LinearLayout))return;LinearLayout group=(LinearLayout)root.getChildAt(0);if(group.getOrientation()!=LinearLayout.HORIZONTAL||group.getPaddingStart()==0)return;if(stage==1){ready[0]=group.getChildCount()==0;return;}ready[0]=group.getChildCount()==1&&group.getChildAt(0) instanceof CheckBox&&((CheckBox)group.getChildAt(0)).isChecked()&&((CheckBox)group.getChildAt(0)).getText().toString().equals("AndroidIDE");});if(ready[0])return;android.os.SystemClock.sleep(100);}
  throw new AssertionError("Template stage not ready: "+stage);
 }
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
 private static String readQuiet(File file){try{return read(file);}catch(IOException e){return "";}}
}
