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
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeMissingMethodUiTest {
 @Test(timeout=360000) public void originalGeneratorEditsCurrentAndOtherDraftThroughPreviewReceiptsAndUndo()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();
  JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  String id=UUID.randomUUID().toString().replace("-",""),name="MissingMethodProbe"+id,peerName="MissingMethodPeer"+id;File root=new File(project,"app/src/main/java"),file=new File(root,name+".java"),peer=new File(root,peerName+".java");assertFalse(file.exists());assertFalse(peer.exists());
  String disk="class "+name+" {}\r\n",peerDisk="class "+peerName+" {\r\n}\r\n",peerDraft="class "+peerName+" {\r\n\tint draftOnly;\r\n}\r\n";
  String draft="/* license 😀 */\r\nclass "+name+" {\r\n\tvoid local() { int value=missingHere(1); }\r\n\tvoid other() { "+peerName+" peer=new "+peerName+"(); int value=peer.missingThere(1); }\r\n}\r\n";
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);long started=SystemClock.elapsedRealtime();
  try {
   Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));Files.write(peer.toPath(),peerDisk.getBytes(StandardCharsets.UTF_8));IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.tabWidth=4;settings.softTabs=false;settings.save(app);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,peer,peerDisk);IdeManifestSourcesUiTest.replace(scenario,peerDraft);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.restoreSelection(peerDraft.indexOf("draftOnly"),peerDraft.indexOf("draftOnly")+9);});
    IdeManifestSourcesUiTest.openPath(scenario,file,disk);IdeManifestSourcesUiTest.replace(scenario,draft);scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).restoreSelection(3,10));
    action(scenario,app,"missingHere");preview(scenario,"private int missingHere(final int param0)");onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertCaller(scenario,draft);
    action(scenario,app,"missingHere");preview(scenario,"private int missingHere(final int param0)");scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertCaller(scenario,draft);
    action(scenario,app,"missingHere");preview(scenario,"private int missingHere(final int param0)");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("private int missingHere"));scenario.onActivity(a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();assertFalse(text.replace("\r\n","").contains("\n"));assertTrue(text.contains("\r\n\tprivate int missingHere"));assertTrue(text.contains("return 0;"));editor(a.findViewById(android.R.id.content)).undo();});await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertCaller(scenario,draft);
    action(scenario,app,"missingThere");preview(scenario,"public static int missingThere(final int param0)");assertCaller(scenario,draft);
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(e.length(),e.length(),"// newer draft\r\n");});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    IdeManifestSourcesUiTest.openPath(scenario,peer,peerDraft);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(peerDraft.indexOf("draftOnly"),e.getSelectionStart());assertEquals(peerDraft.indexOf("draftOnly")+9,e.getCursor().getRight());});IdeManifestSourcesUiTest.openPath(scenario,file,draft);
    action(scenario,app,"missingThere");preview(scenario,"public static int missingThere(final int param0)");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("busy");f.setAccessible(true);return !f.getBoolean(a);}catch(Exception e){throw new AssertionError(e);}});assertCaller(scenario,draft);
    openFile(scenario,peer);await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("public static int missingThere"));
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));String text=e.getText().toString();assertTrue(text.contains("int draftOnly;"));assertFalse(text.replace("\r\n","").contains("\n"));assertTrue(text.contains("\r\n\tpublic static int missingThere"));assertEquals(peerDraft.indexOf("draftOnly"),e.getSelectionStart());assertEquals(peerDraft.indexOf("draftOnly")+9,e.getCursor().getRight());});
    scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().contains("public static int missingThere"));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->peerDraft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(peerDisk,IdeManifestSourcesUiTest.read(peer));assertEquals(before,jobs.read());assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));
   IdeManifestSourcesUiTest.cache(app,"ide-missing-method-ui.json",new JSONObject().put("status","passed").put("original_current_and_other_source_generation",true).put("actual_diagnostic_menu",true).put("other_unsaved_source_fields_preserved",true).put("preview_cancel_and_recreation_do_not_apply",true).put("changed_caller_receipt_rejects_other_file_edit",true).put("crlf_tabs_unicode_selection_and_single_undo",true).put("recreation_keeps_other_file_history",true).put("disk_unchanged",true).put("gradle_jobs",0).put("synced_at",model.getLong("syncedAt")).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally {Files.deleteIfExists(file.toPath());Files.deleteIfExists(peer.toPath());restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
 }
 private static void action(ActivityScenario<IdeActivity> scenario,Context app,String name){menu(scenario,app,R.string.ide_java_diagnostics);await(scenario,a->clickDialog("method "+name));await(scenario,a->clickDialog(a.getString(R.string.ide_java_create_missing_method)));}
 private static void preview(ActivityScenario<IdeActivity> scenario,String expected){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown()&&view.getText().toString().contains(expected))return true;}return false;});}
 private static void assertCaller(ActivityScenario<IdeActivity> scenario,String draft){scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(draft,e.getText().toString());assertEquals(3,e.getSelectionStart());assertEquals(10,e.getCursor().getRight());});}
 private static void openFile(ActivityScenario<IdeActivity> scenario,File file){AtomicReference<Throwable> error=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Method m=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);m.setAccessible(true);m.invoke(a,file,null,null);}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
 private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
 private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
}
