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

/** One new focused flow: field selection, real native generation and draft-only editor transaction. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeConstructorUiTest {
    /** Exercise only the newly connected diagnostic entry; reuse the real Java model. */
    @Test(timeout=300000) public void blankFinalDiagnosticTargetsNestedDraftClassWithoutSync()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);
        Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        try {
            String name=InstrumentationRegistry.getArguments().getString("ideConstructorProject");assertNotNull("Supply the retained real Java project",name);
            File project=new IdeWorkspace(new File(context.getFilesDir(),"home/projects")).project(name),file=new File(project,"src/main/java/Demo.java");
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
            assertEquals("Java",new IdeModuleContexts(model).forFile(file).type);
            String disk=read(file),outer="ConstructorProbe"+UUID.randomUUID().toString().replace("-","");
            String draft=disk+"\r\nclass "+outer+" {\r\n  static class Missing<T> {\r\n    final T value;\r\n    final int id;\r\n    int optional;\r\n    final int fixed=7;\r\n    static int shared;\r\n  }\r\n}\r\n";
            JSONObject diagnostics=new IdeNativeLanguageClient().request(context,project,file,draft,1,0,new JSONArray(),"diagnostics");
            String message=null;
            for(int i=0;i<diagnostics.getJSONArray("diagnostics").length();i++) {
                JSONObject problem=diagnostics.getJSONArray("diagnostics").getJSONObject(i);
                assertEquals("compiler.err.var.not.initialized.in.default.constructor",problem.getString("code"));
                if(message==null)message=problem.getString("message");
            }
            assertNotNull(diagnostics.toString(),message);final String diagnosticMessage=message;
            JSONObject metrics=new JSONObject().put("project",name).put("file",file.getCanonicalPath()).put("synced_at",model.getLong("syncedAt"))
                .put("sync_ms",0).put("reused_real_model",true).put("diagnostic", "compiler.err.var.not.initialized.in.default.constructor");
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(name)).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"src","main","java","Demo.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).setSelection(draft.indexOf("Demo"));});
                phase("missing constructor diagnostic, nested generic draft");
                for(int attempt=0;attempt<2;attempt++) {
                    menu(scenario,context,R.string.ide_java_diagnostics);await(scenario,a->clickDialog(diagnosticMessage));
                    await(scenario,a->clickDialog(a.getString(R.string.ide_java_generate_constructor)));
                    await(scenario,a->{String labels=fieldLabels();if(!labels.contains("value:"))return false;assertTrue(labels.contains("id:"));assertTrue(labels.contains("optional:"));assertFalse(labels.contains("fixed:"));assertFalse(labels.contains("shared:"));return true;});
                    scenario.onActivity(a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){ListView list=findList(root);if(list!=null&&list.isShown()&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE)for(int i=0;i<list.getCount();i++)assertEquals(!String.valueOf(list.getItemAtPosition(i)).startsWith("optional:"),list.isItemChecked(i));}});
                    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                    await(scenario,a->previewText().contains("public Missing(T value, int id)"));
                    onView(withId(attempt==0?android.R.id.button2:android.R.id.button1)).inRoot(isDialog()).perform(click());
                    if(attempt==0)scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                }
                AtomicReference<String> after=new AtomicReference<>();
                await(scenario,a->ready(a)&&editor(a).getText().toString().contains("public Missing(T value, int id)"));
                scenario.onActivity(a->{after.set(editor(a).getText().toString());assertTrue(after.get().startsWith(disk+"\r\nclass "+outer));assertTrue(after.get().contains("this.value = value;"));assertTrue(after.get().contains("this.id = id;"));assertFalse(after.get().contains("this.optional ="));assertFalse("New constructor block must retain CRLF",after.get().substring(disk.length()).replace("\r\n","").contains("\n"));});
                assertEquals(0,new IdeNativeLanguageClient().request(context,project,file,after.get(),2,0,new JSONArray(),"diagnostics").getJSONArray("diagnostics").length());
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
            }
            assertEquals(disk,read(file));assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity()).getLong("syncedAt"));
            metrics.put("diagnostic_entry",true).put("nested_generic_target",true).put("required_finals_preselected",true).put("preview_cancel_apply",true)
                .put("single_undo_redo",true).put("generated_code_compiles",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-missing-constructor-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
        }
    }
    @Test(timeout=900000) public void requiredDraftFieldsConstructorPreviewAndUndoWithoutSaving()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project;
        try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-constructor-"+UUID.randomUUID(),"test.constructor",wrapper,license);workspace.deleteTree(new File(project,"app"));
            workspace.write(new File(project,"settings.gradle"),"rootProject.name='Constructor'\n");workspace.write(new File(project,"build.gradle"),"plugins { id 'java' }\n");
            workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
        }
        File demo=new File(project,"src/main/java/Demo.java");
        String disk="/* 😀 */\r\nclass Base {protected Base() throws java.io.IOException {}}\r\nclass Demo extends Base {\r\n  private final String name;\r\n  private int count;\r\n  private final int fixed=7;\r\n  private boolean ignored;\r\n  static int shared;\r\n}\r\n";
        String draft=disk.replace("  static int shared;","  private long stamp;\r\n  static int shared;");workspace.write(demo,disk);
        IdeJobStore jobs=new IdeJobStore(context);JSONObject metrics=new JSONObject().put("project",project.getName());
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideConstructorKeep"));
        try {
            phase("sync "+project.getName());String before=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());boolean done=false;
            while(SystemClock.uptimeMillis()-start<600000) {
                Properties job=jobs.read();if(job.getProperty("id")!=null&&!job.getProperty("id").equals(before)&&!IdeJobStore.active(job)){assertEquals(jobs.log(job),"succeeded",job.getProperty("state"));metrics.put("job_id",job.getProperty("id"));done=true;break;}SystemClock.sleep(200);
            }
            assertTrue("Real Gradle sync timed out",done);metrics.put("sync_ms",SystemClock.uptimeMillis()-start);
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals("Java",new IdeModuleContexts(model).forFile(demo).type);metrics.put("synced_at",model.getLong("syncedAt"));
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String name:new String[]{"src","main","java","Demo.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),name));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(draft.indexOf("ignored"),draft.indexOf("ignored")+7);});
                phase("field selection cancellation");menu(scenario,context,R.string.ide_java_generate_constructor);fields(scenario);await(scenario,a->clickDialog("name:"));scenario.onActivity(a->assertTrue("Required final must stay checked",requiredChecked()));onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("selected fields preview cancellation");select(scenario,context);preview(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("apply and undo");select(scenario,context);preview(scenario);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->generated(a));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->{String text=editor(a).getText().toString();after.set(text);assertFalse(text.contains("this.ignored ="));assertFalse(text.contains("this.shared ="));assertFalse(text.contains("this.fixed ="));assertTrue(text.contains("throws java.io.IOException"));assertTrue(text.contains("this.count = count;"));assertTrue(text.contains("this.stamp = stamp;"));assertTrue(text.contains("this.name = name;"));assertFalse(text.replace("\r\n","").contains("\n"));assertEquals(draft.indexOf("ignored"),editor(a).getSelectionStart());assertEquals(draft.indexOf("ignored")+7,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                JSONObject result=new IdeNativeLanguageClient().request(context,project,demo,after.get(),10,0,new JSONArray(),"diagnostics");assertEquals(result.toString(),0,result.getJSONArray("diagnostics").length());
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_java_generate_constructor);fields(scenario);scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                scenario.onActivity(a->{assertEquals("Field selector must close on recreation","",fieldLabels());});
            }
            assertEquals(disk,read(demo));metrics.put("draft_field_selected",true).put("generated_methods",1).put("required_final_initialized_final_static_unselected_respected",true).put("superclass_checked_throws",true).put("field_and_preview_cancel",true).put("single_undo_redo_recreation",true).put("field_selector_recreation_cancel",true).put("crlf_and_selection_preserved",true).put("generated_code_compiles",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-constructor-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);if(!keep)workspace.deleteProject(project);
        }
    }
    private static boolean generated(IdeActivity a){return ready(a)&&editor(a).getText().toString().contains("public Demo(java.lang.String name, int count, long stamp)")&&editor(a).getText().toString().contains("this.stamp = stamp;");}
    private static String fieldLabels(){StringBuilder value=new StringBuilder();for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){ListView list=root.findViewById(android.R.id.list);if(list==null)list=findList(root);if(list!=null&&list.isShown()&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE)for(int i=0;i<list.getCount();i++)value.append(list.getItemAtPosition(i)).append('\n');}return value.toString();}
    private static ListView findList(View view){if(view instanceof ListView)return(ListView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){ListView found=findList(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
    private static void fields(ActivityScenario<IdeActivity> scenario){await(scenario,a->{String labels=fieldLabels();if(!labels.contains("stamp:"))return false;assertTrue(labels.contains("name:"));assertTrue(labels.contains(a.getString(R.string.ide_java_constructor_required)));assertFalse(labels.contains("fixed:"));assertFalse(labels.contains("shared:"));assertTrue(requiredChecked());return true;});}
    private static boolean requiredChecked(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){ListView list=findList(root);if(list!=null&&list.isShown()&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE)for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).startsWith("name:"))return list.isItemChecked(i);}return false;}
    private static void select(ActivityScenario<IdeActivity> scenario,Context context){menu(scenario,context,R.string.ide_java_generate_constructor);fields(scenario);for(String field:new String[]{"count:","stamp:"})await(scenario,a->clickDialog(field));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());}
    private static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Constructor UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static void preview(ActivityScenario<IdeActivity> scenario){await(scenario,a->previewText().contains("public Demo(java.lang.String name, int count, long stamp)")&&previewText().contains("this.stamp = stamp;"));}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nCONSTRUCTOR_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
}
