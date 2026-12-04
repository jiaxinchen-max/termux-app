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
public class IdeUnusedDeclarationsUiTest {
 @Test(timeout=300000) public void originalHintsDriveFourActionsWithPreviewCancelAndAtomicHistory()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();
  JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  String name="UnusedDeclarationsProbe"+UUID.randomUUID().toString().replace("-","");File file=new File(project,"app/src/main/java/"+name+".java");assertFalse(file.exists());String disk="class "+name+" {}\r\n";
  String draft="/* license 😀 */\r\nclass "+name+" {\r\n\tprivate static int unusedField=System.getProperty(\"x\").length();\r\n\tprivate class UnusedNested {}\r\n\tprivate void unusedMethod(String arg) {}\r\n\tprivate void keptMethod(int value) { System.out.println(value); }\r\n\tpublic void run() {\tint unusedLocal=System.getProperty(\"x\").length(); keptMethod(1); }\r\n}\r\n";
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);long started=SystemClock.elapsedRealtime();
  try {
   Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);IdeManifestSourcesUiTest.replace(scenario,draft);
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).restoreSelection(3,10));
    String[] symbols={"unusedLocal","unusedField","unusedMethod","UnusedNested"};int[] actions={R.string.ide_java_variable_to_statement,R.string.ide_java_field_to_block,R.string.ide_java_remove_method,R.string.ide_java_remove_class};
    for(int i=0;i<symbols.length;i++) {
     action(scenario,app,symbols[i],actions[i]);awaitPreview(scenario);
     if(i==0) {
      onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertDraft(scenario,draft);
      action(scenario,app,symbols[i],actions[i]);awaitPreview(scenario);scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertDraft(scenario,draft);
      action(scenario,app,symbols[i],actions[i]);awaitPreview(scenario);
     }
     onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());String symbol=symbols[i];final int kind=i;
     await(scenario,a->!editor(a.findViewById(android.R.id.content)).getText().toString().contains(symbol));
     scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));String text=e.getText().toString();assertTrue(text.startsWith("/* license 😀 */\r\n"));assertFalse(text.replace("\r\n","").contains("\n"));assertTrue(text.contains("keptMethod(int value)"));assertTrue(text.contains("keptMethod(1)"));assertEquals(3,e.getSelectionStart());assertEquals(10,e.getCursor().getRight());if(kind==0)assertTrue(text.contains("run() {\tSystem.getProperty(\"x\").length(); keptMethod(1); }"));if(kind==1)assertTrue(text.contains("static { System.getProperty(\"x\").length(); }"));});
     if(i==0){scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&!editor(a.findViewById(android.R.id.content)).getText().toString().contains(symbol));}
     scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));assertDraft(scenario,draft);
    }
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(before,jobs.read());assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));
   IdeManifestSourcesUiTest.cache(app,"ide-unused-declarations-ui.json",new JSONObject().put("status","passed").put("original_unused_local_field_method_class_hints",true).put("actual_diagnostic_menu_four_actions",true).put("initializer_side_effects_kept",true).put("reachable_private_method_preserved",true).put("preview_cancel_and_recreation",true).put("crlf_unicode_selection_and_single_undo",true).put("disk_unchanged",true).put("gradle_jobs",0).put("synced_at",model.getLong("syncedAt")).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally {Files.deleteIfExists(file.toPath());restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
 }
 private static void action(ActivityScenario<IdeActivity> scenario,Context app,String symbol,int action){menu(scenario,app,R.string.ide_java_diagnostics);await(scenario,a->clickDialog("'"+symbol+"' is not used"));await(scenario,a->clickDialog(a.getString(action)));}
 private static void assertDraft(ActivityScenario<IdeActivity> scenario,String draft){scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(draft,e.getText().toString());assertEquals(3,e.getSelectionStart());assertEquals(10,e.getCursor().getRight());});}
 private static void awaitPreview(ActivityScenario<IdeActivity> scenario){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){View preview=root.findViewById(R.id.ide_import_action_after);if(preview!=null&&preview.isShown())return true;}return false;});}
 private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
 private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
}
