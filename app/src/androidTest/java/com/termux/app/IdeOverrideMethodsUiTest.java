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
public class IdeOverrideMethodsUiTest {
    private static final String MARKER="/* IDE_OVERRIDE_PROBE */";
    private static final class Fixture {
        final File project,file;final JSONObject model;final boolean created;
        Fixture(File project,File file,JSONObject model,boolean created){this.project=project;this.file=file;this.model=model;this.created=created;}
    }
    @Test(timeout=900000) public void selectedInheritedOverloadsAndAbstractDefaultsPreviewApplyAndUndo()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));Fixture fixture=null;
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideOverrideKeep"));
        try {
            JSONObject metrics=new JSONObject();fixture=fixture(context,workspace,metrics);final Fixture f=fixture;
            final File project=f.project,demo=f.file;final String disk=read(demo);String suffix=UUID.randomUUID().toString().replace("-","");
            final String draft=disk+"\r\n"+MARKER+"\r\nabstract class OverrideBase"+suffix+"<T>{\r\n  public T echo(T value) throws java.io.IOException {return value;}\r\n  public T echo(T value, int times) {return value;}\r\n  protected int count(){return 7;}\r\n  public abstract boolean enabled();\r\n  public final void fixed(){}\r\n  private void hidden(){}\r\n  public static void shared(){}\r\n  public void ready(){}\r\n}\r\n/* IDE_OVERRIDE_CHILD */\r\nclass OverrideChild"+suffix+" extends OverrideBase"+suffix+"<java.lang.String>{\r\n  int kept=7;\r\n  public void ready(){}\r\n}\r\n";
            metrics.put("project",project.getName()).put("file",demo.getCanonicalPath()).put("synced_at",f.model.getLong("syncedAt")).put("created_project",f.created);
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(java.nio.file.Path part:project.toPath().relativize(demo.toPath()))await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part.toString()));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));int selection=draft.lastIndexOf("kept");
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(selection,selection+4);});
                phase("field selection cancellation");menu(scenario,context,R.string.ide_java_override_methods);methods(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("preview cancellation");select(scenario,context);preview(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                phase("apply and undo");select(scenario,context);preview(scenario);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->generated(a));
                AtomicReference<String> after=new AtomicReference<>();scenario.onActivity(a->{String text=editor(a).getText().toString(),child=probe(text);after.set(text);assertTrue(text.startsWith(disk+"\r\n"+MARKER));assertTrue(child.contains("@java.lang.Override"));assertTrue(child.contains("return super.echo(value);"));assertTrue(child.contains("return super.count();"));assertTrue(child.contains("public boolean enabled()"));assertTrue(child.contains("return false;"));assertTrue(child.contains("TODO: implement enabled"));assertFalse(child.contains("super.echo(value, times)"));assertFalse(child.contains("super.fixed("));assertFalse(child.contains("super.ready("));assertFalse(child.replace("\r\n","").contains("\n"));assertEquals(selection,editor(a).getSelectionStart());assertEquals(selection+4,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(after.get()));
                JSONObject result=new IdeNativeLanguageClient().request(context,project,demo,after.get(),10,0,new JSONArray(),"diagnostics");assertEquals(result.toString(),0,result.getJSONArray("diagnostics").length());
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));menu(scenario,context,R.string.ide_java_override_methods);methods(scenario);scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));scenario.onActivity(a->assertEquals("",fieldLabels()));
            }
            assertEquals(disk,read(demo));JSONObject current=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals(f.model.getLong("syncedAt"),current.getLong("syncedAt"));
            metrics.put("draft_superclass_types",true).put("generated_methods",3).put("selected_overloads_only",true).put("final_private_static_own_object_excluded",true).put("abstract_placeholder",true).put("concrete_super_and_throws",true).put("method_and_preview_cancel",true).put("single_undo_redo_recreation",true).put("method_selector_recreation_cancel",true).put("crlf_and_selection_preserved",true).put("generated_code_compiles",true).put("disk_unchanged",true).put("model_reused_without_rewrite",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-override-methods-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            if(fixture!=null&&fixture.created&&!keep)workspace.deleteProject(fixture.project);
        }
    }
    private static Fixture fixture(Context context,IdeWorkspace workspace,JSONObject metrics)throws Exception {
        String name=InstrumentationRegistry.getArguments().getString("ideOverrideProject");assertNotNull("Supply the existing real validation project",name);
        File project=workspace.project(name),file=workspace.checked(new File(project,"src/main/java/Demo.java"));assertTrue(file.isFile());
        JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals("Java",new IdeModuleContexts(model).forFile(file).type);
        JSONObject baseline=new IdeNativeLanguageClient().request(context,project,file,read(file),0,0,new JSONArray(),"diagnostics");assertEquals(baseline.toString(),0,baseline.getJSONArray("diagnostics").length());
        phase("reuse real model "+name);metrics.put("reused_real_model",true).put("sync_ms",0);return new Fixture(project,file,model,false);
    }
    private static String probe(String text){int start=text.lastIndexOf("/* IDE_OVERRIDE_CHILD */");return start<0?"":text.substring(start);}
    private static boolean generated(IdeActivity a){return ready(a)&&probe(editor(a).getText().toString()).contains("java.lang.String echo(java.lang.String value) throws java.io.IOException")&&probe(editor(a).getText().toString()).contains("public boolean enabled()");}
    private static String fieldLabels(){StringBuilder value=new StringBuilder();for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){ListView list=findList(root);if(list!=null&&list.isShown()&&list.getChoiceMode()==ListView.CHOICE_MODE_MULTIPLE)for(int i=0;i<list.getCount();i++)value.append(list.getItemAtPosition(i)).append('\n');}return value.toString();}
    private static ListView findList(View view){if(view instanceof ListView)return(ListView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){ListView found=findList(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
    private static void methods(ActivityScenario<IdeActivity> scenario){await(scenario,a->{String labels=fieldLabels();if(!labels.contains("echo(java.lang.String)"))return false;assertTrue(labels.contains("echo(java.lang.String, int)"));assertTrue(labels.contains("count(): int"));assertTrue(labels.contains("enabled(): boolean"));assertTrue(labels.contains(a.getString(R.string.ide_java_override_placeholder)));for(String absent:new String[]{"fixed(","hidden(","shared(","ready(","hashCode("})assertFalse(labels.contains(absent));return true;});}
    private static void select(ActivityScenario<IdeActivity> scenario,Context context){menu(scenario,context,R.string.ide_java_override_methods);methods(scenario);for(String method:new String[]{"echo(java.lang.String):","count():","enabled():"})await(scenario,a->clickDialog(method));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());}
    private static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Override methods UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static void preview(ActivityScenario<IdeActivity> scenario){await(scenario,a->previewText().contains("return super.echo(value);")&&previewText().contains("public boolean enabled()"));}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nOVERRIDE_METHODS_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
}
