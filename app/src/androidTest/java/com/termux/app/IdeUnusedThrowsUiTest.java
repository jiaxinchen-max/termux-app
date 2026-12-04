package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.equalTo;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeUnusedThrowsUiTest {
    @Test(timeout=300000) public void actualUnusedThrowsHintPreviewRemovalAndOtherDrafts()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name=InstrumentationRegistry.getArguments().getString("ideUnusedThrowsProject");assertNotNull(name);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project(name),file=new File(project,"src/main/java/Demo.java");
        JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
        assertEquals("Java",new IdeModuleContexts(model).forFile(file).type);
        String suffix=UUID.randomUUID().toString().replace("-",""),helperName="UnusedThrowsHelper"+suffix;
        File helper=new File(file.getParentFile(),helperName+".java");assertFalse(helper.exists());
        String helperDisk="class "+helperName+" { static void used() {} }\r\n";
        String helperDraft="class "+helperName+" { static void used() throws java.io.FileNotFoundException {throw new java.io.FileNotFoundException();} }\r\n";
        String disk=read(file),draft=disk+"\r\nclass UnusedThrowsProbe"+suffix+" {\r\n  static class Nested {\r\n    void used() throws java.io.IOException { "+helperName+".used(); }\r\n    void unused() throws /* keep 😀 */ java.sql.SQLException /* tail */ { }\r\n  }\r\n}\r\n";
        String after=draft.replace("throws /* keep 😀 */ java.sql.SQLException", " /* keep 😀 */ ");
        JSONArray documents=new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath()).put("text",helperDraft));
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        try {
            workspace.write(helper,helperDisk);
        JSONObject diagnosticResult=new IdeNativeLanguageClient().request(context,project,file,draft,1,0,documents,"diagnostics");
        assertEquals(diagnosticResult.toString(),1,diagnosticResult.getJSONArray("diagnostics").length());
        JSONObject problem=diagnosticResult.getJSONArray("diagnostics").getJSONObject(0);
        assertEquals("ide.java.unused.throws",problem.getString("code"));assertEquals("INFO",problem.getString("severity"));String message=problem.getString("message");
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(name)).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"src","main","java",helper.getName()})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(helperDisk));
                scenario.onActivity(a->editor(a).getText().replace(0,editor(a).length(),helperDraft));
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getName()));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(0,1);});
                for(int attempt=0;attempt<3;attempt++) {
                    menu(scenario,context,R.string.ide_java_diagnostics);await(scenario,a->clickDialog(message));
                    await(scenario,a->clickDialog(a.getString(R.string.ide_java_remove_unused_throws)));
                    await(scenario,a->previewText().contains("/* keep 😀 */  /* tail */"));
                    if(attempt==0)onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                    else if(attempt==1){scenario.recreate();await(scenario,IdeUnusedThrowsUiTest::ready);assertEquals("",previewText());}
                    else onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                    if(attempt<2)scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                }
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after));
                scenario.onActivity(a->{assertEquals(0,editor(a).getSelectionStart());assertEquals(1,editor(a).getCursor().getRight());});
                assertEquals(0,new IdeNativeLanguageClient().request(context,project,file,after,2,0,documents,"diagnostics").getJSONArray("diagnostics").length());
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after));
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),helper.getPath()));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(helperDraft));
            }
            assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));
            assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity()).getLong("syncedAt"));
            JSONObject metrics=new JSONObject().put("project",name).put("helper",helper.getName()).put("synced_at",model.getLong("syncedAt")).put("sync_ms",0)
                .put("other_unsaved_source_preserves_required_exception",true).put("diagnostic_targets_nested_method_not_cursor",true).put("preview_cancel_recreate_apply",true)
                .put("required_throws_comments_crlf_and_selection_retained",true).put("single_undo_redo_recreation",true).put("zero_diagnostics_after_fix",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-unused-throws-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);if(helper.exists())assertTrue(helper.delete());}
    }
    private static void restore(SharedPreferences preferences,Map<String,?> previous){SharedPreferences.Editor edit=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)edit.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)edit.putInt(item.getKey(),(Integer)value);else if(value instanceof String)edit.putString(item.getKey(),(String)value);else if(value instanceof Long)edit.putLong(item.getKey(),(Long)value);else if(value instanceof Float)edit.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)edit.putStringSet(item.getKey(),(Set<String>)value);}assertTrue(edit.commit());}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Unused throws UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
