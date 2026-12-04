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
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeMemberReferenceUiTest {
 @Test(timeout=300000) public void originalMemberReferenceCandidatesReachManualAndDoubleColonAutomaticWindows()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  String name="MemberReferenceProbe"+UUID.randomUUID().toString().replace("-","");File file=new File(project,"app/src/main/java/"+name+".java");assertFalse(file.exists());String disk="class "+name+" {}\r\n",draft="/*😀*/ class "+name+" {java.util.function.ToIntFunction<String> f=String::lenTail;}\r\n",constructor="/*😀*/ class "+name+" {java.util.function.Supplier<String> f=String::neTail;}\r\n",singleColon="/*😀*/ class "+name+" {java.util.function.ToIntFunction<String> f=String:Tail;}\r\n";
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);long started=SystemClock.elapsedRealtime();
  try {
   Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=true;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);IdeManifestSourcesUiTest.openPath(scenario,file,disk);edit(scenario,draft,draft.indexOf("lenTail")+3);menu(scenario,app,R.string.ide_java_complete);manual(scenario,"length");onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a.findViewById(android.R.id.content)).getText().toString()));
    menu(scenario,app,R.string.ide_java_complete);manual(scenario,"length");chooseManual("length");String completed=draft.replace("lenTail","length");await(scenario,a->completed.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&completed.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->draft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    edit(scenario,constructor,constructor.indexOf("neTail")+2);menu(scenario,app,R.string.ide_java_complete);manual(scenario,"new");chooseManual("new");await(scenario,a->constructor.replace("neTail","new").contentEquals(editor(a.findViewById(android.R.id.content)).getText()));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->constructor.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
    edit(scenario,singleColon,singleColon.indexOf(":Tail")+1);scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.requestFocus();io.github.rosemoe.sora.text.CharPosition at=e.getCursor().left();e.getText().insert(at.line,at.column,":");});
    long deadline=SystemClock.elapsedRealtime()+100000;AtomicBoolean showing=new AtomicBoolean();while(SystemClock.elapsedRealtime()<deadline){scenario.onActivity(a->showing.set(editor(a.findViewById(android.R.id.content)).isCompletionShowing()));if(showing.get())break;SystemClock.sleep(100);}assertTrue("Second colon did not trigger native completion",showing.get());
    onView(isAssignableFrom(ListView.class)).inRoot(isPlatformPopup()).check((view,error)->{if(error!=null)throw error;ListView list=(ListView)view;boolean length=false,keyword=false;for(int i=0;i<list.getCount();i++){IdeCompletionItem item=(IdeCompletionItem)list.getItemAtPosition(i);assertTrue(item.type,item.type.equals("METHOD")||item.type.equals("KEYWORD"));length|="length".contentEquals(item.label);keyword|="new".contentEquals(item.label);}assertTrue(length);assertTrue(keyword);});
    onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof io.github.rosemoe.sora.lang.completion.CompletionItem&&"length".contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)value).label);}public void describeTo(Description d){d.appendText("original unbound length method");}}).inRoot(isPlatformPopup()).perform(click());
    String autoDraft=singleColon.replace(":Tail","::Tail"),autoCompleted=singleColon.replace(":Tail","::length");await(scenario,a->autoCompleted.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(autoCompleted.indexOf("::length")+8,e.getSelectionStart());e.undo();});await(scenario,a->autoDraft.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(disk,IdeManifestSourcesUiTest.read(file));assertEquals(before,jobs.read());assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));IdeManifestSourcesUiTest.cache(app,"ide-member-reference-ui.json",new JSONObject().put("status","passed").put("original_manual_unbound_method_and_new_keyword",true).put("manual_cancel_recreation_and_single_undo",true).put("actual_second_colon_automatic_trigger",true).put("only_methods_and_keyword_no_fields",true).put("mid_token_suffix_replacement_and_utf16_caret",true).put("single_undo_keeps_typed_second_colon",true).put("disk_unchanged",true).put("gradle_jobs",0).put("synced_at",model.getLong("syncedAt")).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally {Files.deleteIfExists(file.toPath());restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
 }
 private static void edit(ActivityScenario<IdeActivity> scenario,String text,int offset){scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),text);e.setSelection(offset);});}
 private static void manual(ActivityScenario<IdeActivity> scenario,String name){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(hasItem(root,name))return true;return false;});}
 private static boolean hasItem(View view,String name){if(view instanceof ListView){ListView list=(ListView)view;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).startsWith(name+"\n"))return true;}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasItem(((ViewGroup)view).getChildAt(i),name))return true;return false;}
 private static void chooseManual(String name){onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof String&&((String)value).startsWith(name+"\n");}public void describeTo(Description d){d.appendText("manual "+name);}}).inRoot(isDialog()).perform(click());}
}
