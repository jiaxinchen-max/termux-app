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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hamcrest.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeAutoImportsUiTest {
 @Test(timeout=300000) public void batchImportsChooseCancelPreviewRecreateAndUndoWithPeerDraft()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
  File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();
  JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  String id=UUID.randomUUID().toString().replace("-",""),name="AutoImportsProbe"+id,pkg="autoimports"+id;
  File root=new File(project,"app/src/main/java"),file=new File(root,name+".java"),folder=new File(root,pkg),helper=new File(folder,"Q.java");
  String disk="class "+name+" {}\r\n",helperDisk="package "+pkg+"; class DiskQ {}\n",helperDraft="package "+pkg+"; public class Q {}\n";
  String draft="/* license 😀 */\r\n/** keep */\r\nclass "+name+" { Date date; List<Q> values; Q again; }\r\n";
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);
  Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);long started=SystemClock.elapsedRealtime();
  assertFalse(file.exists());assertTrue(folder.mkdir());
  try {
   Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));Files.write(helper.toPath(),helperDisk.getBytes(StandardCharsets.UTF_8));
   IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,helper,helperDisk);IdeManifestSourcesUiTest.replace(scenario,helperDraft);
    IdeManifestSourcesUiTest.openPath(scenario,file,disk);IdeManifestSourcesUiTest.replace(scenario,draft);
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));int at=draft.indexOf("values");e.restoreSelection(at,at+6);});
    start(scenario,app);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertDraft(scenario,draft);
    start(scenario,app);choose();preview(scenario,pkg);assertDraft(scenario,draft);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertDraft(scenario,draft);
    start(scenario,app);choose();preview(scenario,pkg);scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertDraft(scenario,draft);scenario.onActivity(a->assertEquals("",previewText()));
    start(scenario,app);choose();preview(scenario,pkg);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("import "+pkg+".Q;"));
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));String text=e.getText().toString();assertTrue(text.startsWith("/* license 😀 */\r\n"));assertTrue(text.endsWith(draft.substring(draft.indexOf("/** keep */"))));assertFalse(text.replace("\r\n","").contains("\n"));for(String q:new String[]{"java.util.Date","java.util.List",pkg+".Q"}){String declaration="import "+q+";";assertTrue(text.contains(declaration));assertEquals(text.indexOf(declaration),text.lastIndexOf(declaration));}assertEquals(text.indexOf("values"),e.getSelectionStart());assertEquals(text.indexOf("values")+6,e.getCursor().getRight());});
    scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("import "+pkg+".Q;"));
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertDraft(scenario,draft);
    IdeManifestSourcesUiTest.openPath(scenario,helper,helperDraft);
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(helperDisk,IdeManifestSourcesUiTest.read(helper));assertEquals(before,jobs.read());assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));
   IdeManifestSourcesUiTest.cache(app,"ide-auto-imports-ui.json",new JSONObject().put("status","passed").put("ambiguity_chooser_and_cancel",true).put("batch_single_character_and_other_unsaved_source",true).put("preview_cancel_and_recreation_do_not_apply",true).put("crlf_license_body_and_selection",true).put("single_undo_after_recreation",true).put("disk_unchanged",true).put("gradle_jobs",0).put("synced_at",model.getLong("syncedAt")).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally {Files.deleteIfExists(file.toPath());Files.deleteIfExists(helper.toPath());Files.deleteIfExists(folder.toPath());restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
 }
 private static void assertDraft(ActivityScenario<IdeActivity> scenario,String draft){scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(draft,e.getText().toString());assertEquals(draft.indexOf("values"),e.getSelectionStart());assertEquals(draft.indexOf("values")+6,e.getCursor().getRight());});}
 private static void start(ActivityScenario<IdeActivity> scenario,Context app){
  closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions),false));String label=app.getString(R.string.ide_java_auto_imports);
  onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object item){return item instanceof MenuItem&&label.contentEquals(((MenuItem)item).getTitle());}public void describeTo(Description d){d.appendText(label);}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center batch import menu";}public void perform(androidx.test.espresso.UiController c,View v){android.view.ViewParent p=v.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(v),Math.max(0,(list.getHeight()-v.getHeight())/2));c.loopMainThreadForAtLeast(250);}},click());
  waitFor(scenario,()->hasChoice("java.util.Date"));
 }
 private static boolean hasChoice(String value){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(hasChoice(root,value))return true;return false;}
 private static boolean hasChoice(View v,String value){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(value.equals(String.valueOf(list.getItemAtPosition(i))))return true;}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(hasChoice(((ViewGroup)v).getChildAt(i),value))return true;return false;}
 private static void choose(){onData(equalTo("java.util.Date")).inRoot(isDialog()).perform(click());}
 private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView v=root.findViewById(R.id.ide_import_action_after);if(v!=null&&v.isShown())return v.getText().toString();}return "";}
 private static void preview(ActivityScenario<IdeActivity> scenario,String pkg){waitFor(scenario,()->previewText().contains("import java.util.Date;")&&previewText().contains("import java.util.List;")&&previewText().contains("import "+pkg+".Q;"));}
 private interface Ready{boolean get();}
 private static void waitFor(ActivityScenario<IdeActivity> scenario,Ready ready){long end=SystemClock.elapsedRealtime()+100000;while(SystemClock.elapsedRealtime()<end){AtomicBoolean yes=new AtomicBoolean();scenario.onActivity(a->yes.set(ready.get()));if(yes.get())return;SystemClock.sleep(100);}fail("Batch import UI missing");}
}
