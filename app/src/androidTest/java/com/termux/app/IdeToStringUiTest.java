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

/** One new flow, reusing a valid real model where possible; edits are drafts only. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeToStringUiTest {
    private static final String MARKER="/* IDE_TO_STRING_PROBE */";
    private static final class Fixture {
        final File project,file;final JSONObject model;final boolean created;
        Fixture(File project,File file,JSONObject model,boolean created){this.project=project;this.file=file;this.model=model;this.created=created;}
    }
    @Test(timeout=900000) public void selectedDraftFieldsToStringPreviewApplyAndUndoWithoutSaving()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));Fixture fixture=null;
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideToStringKeep"));
        try {
            JSONObject metrics=new JSONObject();fixture=fixture(context,workspace,metrics);final Fixture f=fixture;
            final File project=f.project,demo=f.file;final String disk=read(demo);String name="ToStringProbe"+UUID.randomUUID().toString().replace("-","");
            final String draft=disk+"\r\n"+MARKER+"\r\nclass "+name+" {\r\n  private final java.lang.String name=\"sample\";\r\n  private int count=4;\r\n  private final int fixed=7;\r\n  private boolean ignored;\r\n  private long stamp;\r\n  static int shared;\r\n}\r\n";
            metrics.put("project",project.getName()).put("file",demo.getCanonicalPath()).put("synced_at",f.model.getLong("syncedAt")).put("created_project",f.created);
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(java.nio.file.Path part:project.toPath().relativize(demo.toPath()))await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part.toString()));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));int selection=draft.lastIndexOf("ignored");
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(selection,selection+7);});
                phase("field selection cancellation");menu(scenario,context,R.string.ide_java_generate_to_string);fields(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("preview cancellation");select(scenario,context);preview(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("apply and undo");select(scenario,context);preview(scenario);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->generated(a));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->{String text=editor(a).getText().toString(),probe=probe(text);after.set(text);assertTrue(text.startsWith(disk+"\r\n"+MARKER));assertTrue(probe.contains("@java.lang.Override"));assertTrue(probe.contains("this.name"));assertTrue(probe.contains("this.count"));assertTrue(probe.contains("this.stamp"));assertFalse(probe.contains("this.fixed"));assertFalse(probe.contains("this.ignored"));assertFalse(probe.contains("this.shared"));assertFalse(probe.replace("\r\n","").contains("\n"));assertEquals(selection,editor(a).getSelectionStart());assertEquals(selection+7,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                JSONObject result=new IdeNativeLanguageClient().request(context,project,demo,after.get(),10,0,new JSONArray(),"diagnostics");assertEquals(result.toString(),0,result.getJSONArray("diagnostics").length());
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_java_generate_to_string);fields(scenario);scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));scenario.onActivity(a->assertEquals("",fieldLabels()));
            }
            assertEquals(disk,read(demo));JSONObject current=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals(f.model.getLong("syncedAt"),current.getLong("syncedAt"));
            metrics.put("draft_field_selected",true).put("generated_methods",1).put("final_static_unselected_respected",true).put("field_and_preview_cancel",true).put("single_undo_redo_recreation",true).put("field_selector_recreation_cancel",true).put("crlf_and_selection_preserved",true).put("generated_code_compiles",true).put("disk_unchanged",true).put("model_reused_without_rewrite",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-to-string-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            if(fixture!=null&&fixture.created&&!keep)workspace.deleteProject(fixture.project);
        }
    }
    private static Fixture fixture(Context context,IdeWorkspace workspace,JSONObject metrics)throws Exception {
        IdeProjectModelStore store=new IdeProjectModelStore(context.getFilesDir());String identity=new IdeToolchain(context).identity();
        for(File project:workspace.projects()) {
            JSONObject model;try{model=store.readForLanguage(project,identity);}catch(Exception stale){continue;}
            for(IdeModuleContexts.Module module:new IdeModuleContexts(model).modules)if(module.type.equals("Java"))for(File root:module.sources) {
                if(!root.isDirectory()||!root.getCanonicalPath().startsWith(project.getCanonicalPath()+File.separator))continue;
                File file=null;try(java.util.stream.Stream<java.nio.file.Path> files=Files.walk(root.toPath(),4)) {file=files.limit(200).filter(p->p.toString().endsWith(".java")&&Files.isRegularFile(p)&&!Files.isSymbolicLink(p)).map(java.nio.file.Path::toFile).filter(p->p.length()<65536).findFirst().orElse(null);}
                if(file==null||!file.getCanonicalPath().startsWith(project.getCanonicalPath()+File.separator))continue;
                try{JSONObject baseline=new IdeNativeLanguageClient().request(context,project,file,read(file),0,0,new JSONArray(),"diagnostics");if(baseline.getJSONArray("diagnostics").length()!=0)continue;}catch(Exception unavailable){continue;}
                phase("reuse real model "+project.getName());metrics.put("reused_real_model",true).put("sync_ms",0);return new Fixture(project,file,model,false);
            }
        }
        File project;
        try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-to-string-"+UUID.randomUUID(),"test.to.string",wrapper,license);workspace.deleteTree(new File(project,"app"));workspace.write(new File(project,"settings.gradle"),"rootProject.name='ToString'\n");workspace.write(new File(project,"build.gradle"),"plugins { id 'java' }\n");workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
        }
        File file=new File(project,"src/main/java/Demo.java");workspace.write(file,"class Demo {}\n");
        phase("sync "+project.getName());IdeJobStore jobs=new IdeJobStore(context);String before=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());boolean done=false;
        while(SystemClock.uptimeMillis()-start<600000){Properties job=jobs.read();if(job.getProperty("id")!=null&&!job.getProperty("id").equals(before)&&!IdeJobStore.active(job)){assertEquals(jobs.log(job),"succeeded",job.getProperty("state"));metrics.put("job_id",job.getProperty("id"));done=true;break;}SystemClock.sleep(200);}
        assertTrue("Real Gradle sync timed out",done);metrics.put("sync_ms",SystemClock.uptimeMillis()-start).put("reused_real_model",false);return new Fixture(project,file,store.readForLanguage(project,identity),true);
    }
    private static String probe(String text){int start=text.lastIndexOf(MARKER);return start<0?"":text.substring(start);}
    private static boolean generated(IdeActivity a){return ready(a)&&probe(editor(a).getText().toString()).contains("public java.lang.String toString()")&&probe(editor(a).getText().toString()).contains("this.stamp");}
    private static String fieldLabels(){StringBuilder value=new StringBuilder();for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){ListView list=findList(root);if(list!=null&&list.isShown()&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE)for(int i=0;i<list.getCount();i++)value.append(list.getItemAtPosition(i)).append('\n');}return value.toString();}
    private static ListView findList(View view){if(view instanceof ListView)return(ListView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){ListView found=findList(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
    private static void fields(ActivityScenario<IdeActivity> scenario){await(scenario,a->{String labels=fieldLabels();if(!labels.contains("stamp:"))return false;assertTrue(labels.contains("name:"));assertTrue(labels.contains("fixed:"));assertFalse(labels.contains("shared:"));return true;});}
    private static void select(ActivityScenario<IdeActivity> scenario,Context context){menu(scenario,context,R.string.ide_java_generate_to_string);fields(scenario);for(String field:new String[]{"name:","count:","stamp:"})await(scenario,a->clickDialog(field));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());}
    private static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("toString UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static void preview(ActivityScenario<IdeActivity> scenario){await(scenario,a->previewText().contains("public java.lang.String toString()")&&previewText().contains("this.stamp"));}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nTO_STRING_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
}
