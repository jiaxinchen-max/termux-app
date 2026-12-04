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

/** One focused device flow for the new generator, using a real Gradle model and unsaved interface. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeImplementMethodsUiTest {
    @Test(timeout=900000) public void inheritedMethodsPreviewApplyUndoAndDiagnosticActionUseUnsavedTypes()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));String reuse=InstrumentationRegistry.getArguments().getString("ideImplementProject");File project;
        if(reuse!=null)project=workspace.project(reuse);
        else try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-implement-methods-"+UUID.randomUUID(),"test.implement.methods",wrapper,license);workspace.deleteTree(new File(project,"app"));
            workspace.write(new File(project,"settings.gradle"),"rootProject.name='ImplementMethods'\n");
            workspace.write(new File(project,"build.gradle"),"plugins { id 'java' }\n");
            workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
        }
        File demo=new File(project,"src/main/java/Demo.java"),work=new File(project,"src/main/java/Work.java");
        String disk="/* 😀 */\nclass Demo implements Work<String> {int kept=7;}\n",workDisk="interface Work<T>{T get();default void done(){}}\n",workDraft="interface Work<T>{T get();int count();default void done(){}}\n";
        workspace.write(demo,disk);workspace.write(work,workDisk);IdeJobStore jobs=new IdeJobStore(context);JSONObject metrics=new JSONObject().put("project",project.getName());
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideImplementKeep"));
        try {
            if(reuse==null) {
                phase("sync "+project.getName());String before=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());boolean done=false;
                while(SystemClock.uptimeMillis()-start<600000) {
                    Properties job=jobs.read();if(job.getProperty("id")!=null&&!job.getProperty("id").equals(before)&&!IdeJobStore.active(job)) {assertEquals(jobs.log(job),"succeeded",job.getProperty("state"));metrics.put("job_id",job.getProperty("id"));done=true;break;}SystemClock.sleep(200);
                }
                assertTrue("Real Gradle sync timed out",done);metrics.put("sync_ms",SystemClock.uptimeMillis()-start);
            }
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals("Java",new IdeModuleContexts(model).forFile(demo).type);metrics.put("synced_at",model.getLong("syncedAt"));
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String name:new String[]{"src","main","java","Work.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),name));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(workDisk));scenario.onActivity(a->editor(a).getText().replace(0,editor(a).length(),workDraft));
                await(scenario,a->{if(clickLabel(a.findViewById(android.R.id.content),"Demo.java"))return true;View tree=a.findViewById(R.id.ide_file_tree);if(tree!=null&&!tree.isShown())clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_files));return false;});
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));scenario.onActivity(a->editor(a).restoreSelection(disk.indexOf("kept"),disk.indexOf("kept")+4));
                phase("preview cancel and apply");menu(scenario,context,R.string.ide_java_implement_methods);preview(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(disk,editor(a).getText().toString()));
                menu(scenario,context,R.string.ide_java_implement_methods);preview(scenario);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->generated(a));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->{after.set(editor(a).getText().toString());assertEquals(disk.indexOf("kept"),editor(a).getSelectionStart());assertEquals(disk.indexOf("kept")+4,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                phase("diagnostic action");menu(scenario,context,R.string.ide_java_diagnostics);await(scenario,a->clickDialog("does not override abstract"));
                await(scenario,a->clickDialog(a.getString(R.string.ide_java_implement_methods)));preview(scenario);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->generated(a));
                scenario.onActivity(a->after.set(editor(a).getText().toString()));
                JSONObject result=new IdeNativeLanguageClient().request(context,project,demo,after.get(),10,0,new JSONArray().put(new JSONObject().put("file",work.getCanonicalPath()).put("text",workDraft)),"diagnostics");
                assertEquals(result.toString(),0,result.getJSONArray("diagnostics").length());
            }
            assertEquals(disk,read(demo));assertEquals(workDisk,read(work));metrics.put("uses_unsaved_interface",true).put("generated_methods",2).put("preview_cancel_apply",true).put("single_undo_redo_recreation",true).put("diagnostic_action",true).put("generated_code_compiles",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-implement-methods-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            if(!keep)workspace.deleteProject(project);
        }
    }
    private static boolean generated(IdeActivity a){return ready(a)&&editor(a).getText().toString().contains("java.lang.String get()")&&editor(a).getText().toString().contains("int count()");}
    private static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Method generation UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static void preview(ActivityScenario<IdeActivity> scenario){await(scenario,a->previewText().contains("java.lang.String get()")&&previewText().contains("int count()"));}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nIMPLEMENT_METHODS_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
}
