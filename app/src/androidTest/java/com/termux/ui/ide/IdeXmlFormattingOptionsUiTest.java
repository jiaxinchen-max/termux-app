package com.termux.ui.ide;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.util.*;
import org.hamcrest.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeXmlFormattingOptionsUiTest {
 @Test(timeout=240000) public void originalOptionsFollowSettingsWithCancelValidationPersistenceAndDraftHistory()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-xml-options-"+UUID.randomUUID()),file=new File(project,"values.xml");
  String disk="<resources/>\n",inner=" Hello <b>😀</b>  &amp; ",draft="<resources><!--first\nsecond--><string name='s'>"+inner+"</string><empty /></resources>";workspace.write(file,disk);
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));long started=SystemClock.elapsedRealtime();
  try {
   IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.tabWidth=2;settings.softTabs=true;settings.save(app);IdeXmlFormattingSettings.defaults().save(app);String defaults=IdeXmlFormattingSettings.load(app).identity();
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);IdeManifestSourcesUiTest.replace(scenario,draft);scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).restoreSelection(11,17));
    options(scenario,app);onView(withText(app.getString(R.string.ide_xml_join_comments))).inRoot(isDialog()).perform(scrollTo(),click());number(R.id.ide_xml_line_width,"120");onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertEquals(defaults,IdeXmlFormattingSettings.load(app).identity());scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(draft,e.getText().toString());assertEquals(11,e.getSelectionStart());assertEquals(17,e.getCursor().getRight());});
    options(scenario,app);onView(withText(app.getString(R.string.ide_xml_join_comments))).inRoot(isDialog()).perform(scrollTo(),click());number(R.id.ide_xml_line_width,"0");number(R.id.ide_xml_preserved_lines,"4");number(R.id.ide_xml_attribute_indent,"6");emptyMode(app,R.string.ide_xml_empty_expand);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());assertEquals(defaults,IdeXmlFormattingSettings.load(app).identity());onView(withId(R.id.ide_xml_line_width)).inRoot(isDialog()).perform(scrollTo(),replaceText("120"));closeSoftKeyboard();onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    JSONObject profile=IdeXmlFormattingSettings.load(app).json();assertTrue(profile.getBoolean("joinCommentLines"));assertEquals("Expand",profile.getString("emptyElementsBehavior"));assertEquals(120,profile.getInt("maxLineWidth"));assertEquals(4,profile.getInt("preservedNewLines"));assertEquals(6,profile.getInt("splitAttributesIndentSize"));String saved=IdeXmlFormattingSettings.load(app).identity();
    scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertEquals(saved,IdeXmlFormattingSettings.load(app).identity());menu(scenario,app,R.string.ide_xml_format);await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();return text.contains("first second")&&text.contains("<empty></empty>")&&text.contains(inner);});scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("<empty></empty>"));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    options(scenario,app);onView(withText(app.getString(R.string.ide_xml_empty_space))).inRoot(isDialog()).perform(scrollTo(),click());emptyMode(app,R.string.ide_xml_empty_collapse);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());menu(scenario,app,R.string.ide_xml_format);await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();return text.contains("<empty/>")&&text.contains("first second")&&text.contains(inner);});scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(before,jobs.read());IdeManifestSourcesUiTest.cache(app,"ide-xml-format-options-ui.json",new JSONObject().put("status","passed").put("actual_settings_dialog_boolean_three_numbers_and_empty_modes",true).put("cancel_keeps_profile_draft_and_selection",true).put("invalid_values_do_not_commit_or_dismiss",true).put("original_native_join_and_expand_collapse_space_output",true).put("settings_and_single_undo_survive_recreation",true).put("android_mixed_string_content_preserved",true).put("source_disk_unchanged",true).put("gradle_jobs",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally {restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void number(int id,String value){onView(withId(id)).inRoot(isDialog()).perform(scrollTo(),replaceText(value));closeSoftKeyboard();}
 private static void emptyMode(Context app,int label){onView(withId(R.id.ide_xml_empty_mode)).inRoot(isDialog()).perform(scrollTo(),click());onData(equalTo(app.getString(label))).inRoot(isPlatformPopup()).perform(click());}
 private static void options(ActivityScenario<IdeActivity> scenario,Context app){
  closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions),false));String label=app.getString(R.string.ide_xml_options);
  onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object item){return item instanceof MenuItem&&label.contentEquals(((MenuItem)item).getTitle());}public void describeTo(Description d){d.appendText(label);}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center XML options menu";}public void perform(androidx.test.espresso.UiController c,View v){android.view.ViewParent p=v.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(v),Math.max(0,(list.getHeight()-v.getHeight())/2));c.loopMainThreadForAtLeast(250);}},click());
 }
}
