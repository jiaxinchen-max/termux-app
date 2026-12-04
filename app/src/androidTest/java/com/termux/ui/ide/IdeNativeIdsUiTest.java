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
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import java.io.*;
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
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeNativeIdsUiTest {
 @Test(timeout=240000) public void qualifiedRadioChoicesSurviveUnsavedEditRecreationAndSingleHistory()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-native-ids-"+UUID.randomUUID()),source=new File(project,"app/src/main"),layout=new File(source,"res/layout/main.xml");String xml="<RadioGroup xmlns:android='http://schemas.android.com/apk/res/android' android:checkedButton='@android:id/button1' android:layout_width='match_parent' android:layout_height='wrap_content'><RadioButton android:id='@android:id/button1' android:text='framework' android:layout_width='wrap_content' android:layout_height='wrap_content'/><RadioButton android:id='@+id/button1' android:text='project' android:layout_width='wrap_content' android:layout_height='wrap_content'/></RadioGroup>";workspace.write(layout,xml);workspace.write(new File(source,"AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.native.ui.ids'><application/></manifest>");
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitRadio(false);checkChoices(scenario);scenario.recreate();awaitRadio(false);onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(replaceText("android:checkedButton"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(replaceText("@id/button1"));onView(org.hamcrest.Matchers.allOf(withId(android.R.id.button1),withText(android.R.string.ok))).inRoot(isDialog()).perform(click());awaitRadio(true);scenario.recreate();awaitRadio(true);
    onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitRadio(false);onView(withText(app.getString(R.string.ide_redo))).inRoot(isDialog()).perform(click());awaitRadio(true);onView(withText(app.getString(R.string.ide_designer_apply))).inRoot(isDialog()).perform(click());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("checkedButton=\"@id/button1\""));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->xml.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(before,jobs.read());assertEquals(xml,IdeManifestSourcesUiTest.read(layout));IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-native-ids-ui.json"),new JSONObject().put("status","passed").put("framework_and_local_picker_choices_distinct",true).put("actual_native_checked_ids_after_unsaved_change",true).put("recreation_and_designer_history",true).put("single_editor_undo_and_no_implicit_save",true).put("gradle_jobs",0).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 static void checkChoices(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> error=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("layoutDesigner");field.setAccessible(true);Object designer=field.get(a);java.lang.reflect.Method method=IdeLayoutDesigner.class.getDeclaredMethod("checkedButtonChoices");method.setAccessible(true);assertEquals(Arrays.asList("@null","@android:id/button1","@id/button1"),method.invoke(designer));}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
 static void awaitRadio(boolean local){long end=android.os.SystemClock.uptimeMillis()+90000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View root=view;while(root instanceof FrameLayout&&((FrameLayout)root).getChildCount()==1)root=((FrameLayout)root).getChildAt(0);if(root instanceof RadioGroup&&((RadioGroup)root).getChildCount()==2){RadioGroup group=(RadioGroup)root;int selected=group.getChildAt(local?1:0).getId();last.set("checked="+group.getCheckedRadioButtonId()+" target="+selected);ready[0]=LayoutArchivePlugin.PACKAGE.equals(group.getContext().getPackageName())&&group.getChildAt(0).getId()==android.R.id.button1&&group.getChildAt(1).getId()>0x00ffffff&&group.getChildAt(1).getId()!=android.R.id.button1&&group.getCheckedRadioButtonId()==selected;}});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Native IDs missing: "+last.get());}
}
