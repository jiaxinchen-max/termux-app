package com.termux.ui.ide;

import android.content.*;
import android.view.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.util.*;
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
public class IdeXmlIndentUiTest {
 @Test(timeout=240000) public void commonEditorIndentPreferencesDriveOriginalXmlFormatterAndPreserveDrafts()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-xml-indent-"+UUID.randomUUID()),file=new File(project,"values.xml");String disk="<resources/>\n",draft="<resources><style name='A'><item name='x'>red</item></style><string name='s'> Hello <b>😀</b>  &amp; </string></resources>";workspace.write(file,disk);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.tabWidth=2;settings.softTabs=true;settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));long started=android.os.SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),draft);e.setSelectionRegion(0,11,0,17);});
    width(scenario,app,"8");onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertEquals(2,IdeEditorSettings.load(app).tabWidth);scenario.onActivity(a->{assertEquals(11,editor(a.findViewById(android.R.id.content)).getSelectionStart());assertEquals(17,editor(a.findViewById(android.R.id.content)).getCursor().getRight());});format(scenario,app,"  ");menu(scenario,app,R.string.ide_undo);await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    width(scenario,app,"8");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());assertEquals(8,IdeEditorSettings.load(app).tabWidth);format(scenario,app,"        ");scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n        <style"));assertEquals(8,IdeEditorSettings.load(app).tabWidth);scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    menu(scenario,app,R.string.ide_editor_settings);onView(withText(app.getString(R.string.ide_editor_soft_tabs))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());assertFalse(IdeEditorSettings.load(app).softTabs);format(scenario,app,"\t");scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n\t<style"));assertFalse(IdeEditorSettings.load(app).softTabs);scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(before,jobs.read());IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-xml-indent-ui.json"),new JSONObject().put("status","passed").put("actual_editor_settings_two_eight_spaces_and_tabs",true).put("cancel_does_not_change_preference_or_selection",true).put("drafts_recreation_and_single_undo",true).put("mixed_string_content_and_disk_unchanged",true).put("gradle_jobs",0).put("elapsed_ms",android.os.SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 static void width(ActivityScenario<IdeActivity> scenario,Context app,String width){menu(scenario,app,R.string.ide_editor_settings);onView(withId(R.id.ide_editor_tab_width)).inRoot(isDialog()).perform(click());onData(equalTo(width)).inRoot(isPlatformPopup()).perform(click());}
 static void format(ActivityScenario<IdeActivity> scenario,Context app,String indent){menu(scenario,app,R.string.ide_xml_format);await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();return text.contains("\n"+indent+"<style")&&text.contains("\n"+indent+indent+"<item")&&text.contains(" Hello <b>😀</b>  &amp; ");});}
}
