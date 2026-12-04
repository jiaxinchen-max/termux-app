package com.termux.ui.ide;

import android.content.*;
import android.view.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import com.termux.ide.plugin.api.IncrementalSyntaxPlugin;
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
public class IdeIncrementalSyntaxUiTest {
 @Test(timeout=180000) public void editorReusesTreeAndClosesSessionsOnDisableTabRecreationAndDetach()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-incremental-"+UUID.randomUUID()),file=new File(project,"Demo.java"),json=new File(project,"data.json");String disk="// 😀\r\nclass Demo {\r\n int value=1;\r\n void f(){ value++; }\r\n}\r\n";workspace.write(file,disk);String jsonDisk="{\n    \"lead\": 1,\n    \"value\": 2,\n    \"tail\": true\n}\n";workspace.write(json,jsonDisk);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=true;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));AtomicReference<IncrementalSyntaxPlugin.Session> last=new AtomicReference<>();long started=android.os.SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);await(scenario,a->ready(a)&&session(a)!=null);AtomicReference<IncrementalSyntaxPlugin.Session> first=new AtomicReference<>();scenario.onActivity(a->first.set(session(a)));String draft=disk.replace("value=1","value=2");scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));ed.getText().replace(0,ed.length(),draft);ed.setSelectionRegion(2,1,2,8);});await(scenario,a->ready(a)&&session(a)==first.get()&&first.get().statistics().get("incrementalParses")>=1);assertEquals(Long.valueOf(1),first.get().statistics().get("fullParses"));
    IdeManifestSourcesUiTest.openPath(scenario,json,jsonDisk);
    await(scenario,a->ready(a)&&session(a)!=null&&first.get().statistics().get("closed")==1);
    AtomicReference<IncrementalSyntaxPlugin.Session> other=new AtomicReference<>();
    String scalar="\"value\": 2", array="\"value\": [\n        2,\n        3\n    ]";
    String jsonDraft=jsonDisk.replace(scalar,array);
    scenario.onActivity(a->{
        other.set(session(a));
        IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));
        int offset=jsonDisk.indexOf(scalar);
        editor.getText().replace(offset,offset+scalar.length(),array);
    });
    await(scenario,a->ready(a)&&session(a)==other.get()&&other.get().statistics().get("reusedRows")>0);
    scenario.onActivity(a->{
        IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));
        assertEquals(jsonDraft,editor.getText().toString());
        editor.undo();
        assertEquals(jsonDisk,editor.getText().toString());
    });
    IdeManifestSourcesUiTest.openPath(scenario,file,draft);await(scenario,a->ready(a)&&session(a)!=null&&other.get().statistics().get("closed")==1);scenario.onActivity(a->{assertEquals(2,editor(a.findViewById(android.R.id.content)).getCursor().getLeftLine());last.set(session(a));});scenario.recreate();await(scenario,a->ready(a)&&session(a)!=null&&last.get().statistics().get("closed")==1);scenario.onActivity(a->last.set(session(a)));
    menu(scenario,app,R.string.ide_editor_settings);onView(withText(app.getString(R.string.ide_editor_treesitter))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->editor(a.findViewById(android.R.id.content)).getSyntaxEngine().equals("lexical")&&last.get().statistics().get("closed")==1);
    menu(scenario,app,R.string.ide_editor_settings);onView(withText(app.getString(R.string.ide_editor_treesitter))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->ready(a)&&session(a)!=null);scenario.onActivity(a->last.set(session(a)));menu(scenario,app,R.string.ide_undo);await(scenario,a->ready(a)&&disk.contentEquals(editor(a.findViewById(android.R.id.content)).getText())&&session(a)!=null);scenario.onActivity(a->{assertEquals("com.termux.ui.ide.IdeCompletionLanguage",editor(a.findViewById(android.R.id.content)).getEditorLanguage().getClass().getName());last.set(session(a));});
   }
   long until=android.os.SystemClock.uptimeMillis()+5000;while(last.get().statistics().get("closed")==0&&android.os.SystemClock.uptimeMillis()<until)android.os.SystemClock.sleep(25);assertEquals(Long.valueOf(1),last.get().statistics().get("closed"));assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(jsonDisk,IdeManifestSourcesUiTest.read(json));assertEquals(before,jobs.read());IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-incremental-ui.json"),new JSONObject().put("status","passed").put("same_editor_original_tree_reused",true).put("multiline_json_reuses_highlight_rows",true).put("session_released_on_tab_recreate_disable_and_detach",true).put("draft_selection_and_single_undo_preserved",true).put("completion_language_preserved",true).put("gradle_jobs",0).put("elapsed_ms",android.os.SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 static boolean ready(IdeActivity a){IdeCodeEditor e=editor(a.findViewById(android.R.id.content));return e!=null&&e.isEditable()&&e.getSyntaxEngine().equals("tree-sitter");}
 static IncrementalSyntaxPlugin.Session session(IdeActivity a){try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("syntax");f.setAccessible(true);IdeSyntax syntax=(IdeSyntax)f.get(a);if(syntax==null)return null;f=IdeSyntax.class.getDeclaredField("nativeDocument");f.setAccessible(true);return(IncrementalSyntaxPlugin.Session)f.get(syntax);}catch(Exception e){throw new AssertionError(e);}}
}
