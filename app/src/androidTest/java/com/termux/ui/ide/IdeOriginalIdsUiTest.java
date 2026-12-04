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
public class IdeOriginalIdsUiTest {
 @Test(timeout=240000) public void checkedButtonPickerIncludesResourcesRecreatesAndSavesReference()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-original-ids-"+UUID.randomUUID());File layout=new File(project,"res/layout/ids_main.xml"),third=new File(project,"res/layout/ids_third.xml");assertTrue(layout.getParentFile().mkdirs());
  String ns="http://schemas.android.com/apk/res/android";String xml="<LinearLayout xmlns:android='"+ns+"' android:layout_width='match_parent' android:layout_height='match_parent'><RadioGroup android:layout_width='match_parent' android:layout_height='wrap_content' android:checkedButton='@id/first'><RadioButton android:id='@+id/first' android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='First'/><RadioButton android:id='@+id/second' android:layout_width='wrap_content' android:layout_height='wrap_content' android:checked='true' android:text='Second'/><include layout='@layout/ids_third'/></RadioGroup></LinearLayout>";
  String included="<RadioButton xmlns:android='"+ns+"' android:id='@+id/third' android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='Third from include'/>";workspace.write(layout,xml);workspace.write(third,included);
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));AtomicReference<String> after=new AtomicReference<>();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitChecked(scenario,0);
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(replaceText("android:checkedButton"));onView(withText(R.string.ide_designer_choose_value)).inRoot(isDialog()).perform(click());onData(equalTo("@id/third")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitChecked(scenario,2);
    onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitChecked(scenario,0);onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());awaitChecked(scenario,2);scenario.recreate();awaitChecked(scenario,2);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("checkedButton=\"@id/third\"")){after.set(text);return true;}return false;});assertEquals(xml,read(layout));assertTrue(after.get().contains("layout=\"@layout/ids_third\""));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));menu(scenario,app,R.string.ide_save);await(scenario,a->readQuiet(layout).equals(after.get()));assertEquals(included,read(third));
   }
   assertEquals(before,jobs.read());Files.write(new File(app.getCacheDir(),"ide-original-ids-ui.json").toPath(),new JSONObject().put("status","passed").put("original_checkedButton_overrides_child_default",true).put("picker_contains_included_radio_id",true).put("preview_undo_redo_recreate",true).put("single_editor_history_and_save_reference",true).put("included_resource_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void awaitChecked(ActivityScenario<IdeActivity> scenario,int selected){
  long end=android.os.SystemClock.uptimeMillis()+30000;AtomicReference<String> state=new AtomicReference<>("");
  while(android.os.SystemClock.uptimeMillis()<end){final boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView status=view.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());RadioGroup group=findRadio(view);if(group==null||group.getChildCount()!=3)return;for(int i=0;i<3;i++)if(((RadioButton)group.getChildAt(i)).isChecked()!=(i==selected))return;ready[0]=group.getCheckedRadioButtonId()==group.getChildAt(selected).getId();});if(ready[0])return;android.os.SystemClock.sleep(100);}
  throw new AssertionError("RadioGroup selection not ready: "+state.get());
 }
 private static RadioGroup findRadio(View view){if(view instanceof RadioGroup)return(RadioGroup)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){RadioGroup found=findRadio(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
 private static String readQuiet(File file){try{return read(file);}catch(IOException e){return "";}}
}
