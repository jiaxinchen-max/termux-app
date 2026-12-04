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
public class IdeJavaFormatterStyleUiTest {
 @Test(timeout=240000) public void originalAospGoogleSettingsDriveNativeFormattingImportsAndPreserveDraftHistory()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-java-format-style-"+UUID.randomUUID()),file=new File(project,"Demo.java");String disk="class Demo {}\n",draft="class Demo{String value=\"😀\";int f(){return 3;}}";workspace.write(file,disk);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.googleJavaStyle=false;settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));long started=android.os.SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),draft);e.setSelectionRegion(0,11,0,17);});
    styleToggle(scenario,app);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertFalse(IdeEditorSettings.load(app).googleJavaStyle);styleToggle(scenario,app);scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).isEditable());assertFalse(IdeEditorSettings.load(app).googleJavaStyle);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(draft,e.getText().toString());assertEquals(11,e.getSelectionStart());assertEquals(17,e.getCursor().getRight());});
    menu(scenario,app,R.string.ide_java_format);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n    String value = \"😀\";"));menu(scenario,app,R.string.ide_undo);await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    styleToggle(scenario,app);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());assertTrue(IdeEditorSettings.load(app).googleJavaStyle);scenario.onActivity(a->assertEquals(draft,editor(a.findViewById(android.R.id.content)).getText().toString()));menu(scenario,app,R.string.ide_java_format);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n  String value = \"😀\";"));scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n  String value = \"😀\";"));assertTrue(IdeEditorSettings.load(app).googleJavaStyle);menu(scenario,app,R.string.ide_undo);await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   String imports="import org.example.Other;\nimport java.util.List;\nimport android.view.View;\nclass Demo {}\n";String google=new IdeNativeLanguageClient().request(app,project,file,imports,1,0,new JSONArray(),"sort-imports").getString("formatted");settings=IdeEditorSettings.load(app);settings.googleJavaStyle=false;settings.save(app);String aosp=new IdeNativeLanguageClient().request(app,project,file,imports,1,0,new JSONArray(),"sort-imports").getString("formatted");assertNotEquals(google,aosp);assertTrue(google.indexOf("java.util")<google.indexOf("org.example"));assertTrue(aosp.indexOf("org.example")<aosp.indexOf("java.util"));assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(before,jobs.read());IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-java-format-style-ui.json"),new JSONObject().put("status","passed").put("original_aosp_four_google_two_space_styles",true).put("actual_native_import_order_follows_preference",true).put("cancel_and_settings_recreation_do_not_commit",true).put("selection_draft_single_undo_and_editor_recreation",true).put("no_implicit_save",true).put("gradle_jobs",0).put("elapsed_ms",android.os.SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 static void styleToggle(ActivityScenario<IdeActivity> scenario,Context app){menu(scenario,app,R.string.ide_editor_settings);onView(withText(app.getString(R.string.ide_java_google_style))).inRoot(isDialog()).perform(scrollTo(),click());}
}
