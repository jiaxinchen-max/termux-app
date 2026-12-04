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
import org.json.JSONObject;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=29)
public class IdeImportActionsUiTest {
    @Test(timeout=600000) public void independentImportActionsPreviewCancelApplyAndUndoWithoutSaving() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(IdeJobStore.active(new IdeJobStore(context).read()));
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=preferences.getAll();
        IdeEditorSettings settings=IdeEditorSettings.load(context);settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;
        settings.automaticXmlCompletion=false;settings.automaticJavaSignature=false;settings.save(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        String reuse=InstrumentationRegistry.getArguments().getString("ideImportActionsFixture");
        if(reuse!=null)assertTrue(reuse.startsWith("ui-import-actions-"));
        File project=workspace.project(reuse==null?"ui-import-actions-"+UUID.randomUUID():reuse);
        if(reuse==null)assertTrue(project.mkdir());else assertTrue(project.isDirectory());
        File file=new File(project,"Demo.java");String disk="class Demo {}\n";workspace.write(file,disk);
        File language=new File(context.getFilesDir(),"ide-language-tasks");Set<String> baseline=ids(language),observed=Collections.synchronizedSet(new HashSet<>());
        AtomicBoolean watching=new AtomicBoolean(true);AtomicInteger peak=new AtomicInteger();
        Thread observer=new Thread(()->{while(watching.get()){Set<String> now=ids(language);now.removeAll(baseline);observed.addAll(now);peak.accumulateAndGet(now.size(),Math::max);SystemClock.sleep(20);}},"import-actions-observer");observer.start();
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideImportActionsKeep"));
        JSONObject metrics=new JSONObject().put("project",project.getName()).put("project_synchronized",false);
        String tail="/** keep */\r\nclass Demo { List<String> xs=new ArrayList<>(); int n=max(1,2); }\r\n";
        String before="/* license 😀 */\r\npackage demo;\r\nimport java.util.Set;\r\nimport java.util.List;\r\nimport static java.lang.Math.max;\r\nimport java.util.ArrayList;\r\n"+tail;
        phase("project "+project.getName());
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),"Demo.java"));await(scenario,IdeImportActionsUiTest::ready);
                edit(scenario,before);
                phase("sort preview cancel");
                menu(scenario,context,R.string.ide_java_sort_imports);preview(scenario,"import java.util.ArrayList;");
                assertText(scenario,before);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertText(scenario,before);
                menu(scenario,context,R.string.ide_java_sort_imports);preview(scenario,"import java.util.ArrayList;");apply();
                await(scenario,a->editor(a).getText().toString().contains("import static java.lang.Math.max;\r\n\r\nimport java.util.ArrayList;\r\nimport java.util.List;\r\nimport java.util.Set;"));
                AtomicReference<String> sorted=new AtomicReference<>();scenario.onActivity(a->{sorted.set(editor(a).getText().toString());assertBodySelection(a,tail);});
                assertTrue(sorted.get().startsWith("/* license 😀 */\r\npackage demo;"));assertFalse(sorted.get().replace("\r\n","").contains("\n"));
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,before);
                menu(scenario,context,R.string.ide_redo);awaitText(scenario,sorted.get());scenario.recreate();awaitText(scenario,sorted.get());
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,before);
                edit(scenario,before);
                phase("unused preview apply");
                menu(scenario,context,R.string.ide_java_remove_unused_imports);preview(scenario,"import java.util.List;");
                scenario.onActivity(a->assertFalse(previewText().contains("import java.util.Set;")));assertText(scenario,before);apply();
                await(scenario,a->!editor(a).getText().toString().contains("import java.util.Set;"));
                AtomicReference<String> removed=new AtomicReference<>();scenario.onActivity(a->{removed.set(editor(a).getText().toString());assertBodySelection(a,tail);});
                for(String name:new String[]{"import java.util.List;","import java.util.ArrayList;","import static java.lang.Math.max;"})assertTrue(removed.get().contains(name));
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,before);
                menu(scenario,context,R.string.ide_redo);awaitText(scenario,removed.get());scenario.recreate();awaitText(scenario,removed.get());
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,before);
                phase("preview and request recreation");
                menu(scenario,context,R.string.ide_java_sort_imports);preview(scenario,"import java.util.ArrayList;");
                scenario.recreate();awaitText(scenario,before);scenario.onActivity(a->assertEquals("",previewText()));
                menu(scenario,context,R.string.ide_java_sort_imports);int pid=group(language,baseline);scenario.recreate();
                long end=SystemClock.uptimeMillis()+20000;while(alive(pid)&&SystemClock.uptimeMillis()<end)SystemClock.sleep(50);
                assertFalse("Import action process survived recreation",alive(pid));awaitText(scenario,before);
                assertEquals(disk,read(file));
                metrics.put("sort_preview_cancel_and_apply",true).put("unused_preview_apply",true).put("crlf_license_body_and_selection_preserved",true)
                    .put("single_undo_redo_and_recreation",true).put("preview_recreation_does_not_apply",true).put("request_group_cancelled_on_recreation",true).put("disk_unchanged",true);
            }
            long end=SystemClock.uptimeMillis()+20000;while(!ids(language).equals(baseline)&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100);
            assertEquals(baseline,ids(language));assertTrue("Parallel import actions",peak.get()<=1);
            metrics.put("maximum_new_language_task_directories",peak.get()).put("native_requests_observed",observed.size());
            try(OutputStream out=new FileOutputStream(new File(context.getCacheDir(),"ide-import-actions-metrics.json"))){out.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally { watching.set(false);observer.join(2000);restore(preferences,previous);IdePreference.setEnabled(context,enabled);if(!keep)workspace.deleteProject(project); }
    }
    private static void edit(ActivityScenario<IdeActivity> scenario,String text) {
        await(scenario,IdeImportActionsUiTest::ready);scenario.onActivity(a->{IdeCodeEditor e=editor(a);e.getText().replace(0,e.length(),text);int at=text.indexOf("xs");e.restoreSelection(at,at+2);});
    }
    private static void assertBodySelection(IdeActivity a,String tail) {
        IdeCodeEditor e=editor(a);String text=e.getText().toString();assertTrue(text.endsWith(tail));
        assertEquals(text.indexOf("xs"),e.getSelectionStart());assertEquals(text.indexOf("xs")+2,e.getCursor().getRight());
    }
    private static void apply(){onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());}
    private static String previewText() {
        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}
        return "";
    }
    private static void preview(ActivityScenario<IdeActivity> scenario,String text) {
        long end=SystemClock.uptimeMillis()+120000;
        while(SystemClock.uptimeMillis()<end){AtomicBoolean found=new AtomicBoolean();scenario.onActivity(a->found.set(previewText().contains(text)));if(found.get())return;SystemClock.sleep(100);}
        fail("Import preview did not appear: "+text);
    }
    private static void assertText(ActivityScenario<IdeActivity> scenario,String text){scenario.onActivity(a->assertEquals(text,editor(a).getText().toString()));}
    private static void awaitText(ActivityScenario<IdeActivity> scenario,String text){await(scenario,a->ready(a)&&editor(a).getText().toString().equals(text));}
    private interface Condition{boolean matches(IdeActivity activity);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition) {
        long end=SystemClock.uptimeMillis()+20000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Import action UI did not settle");
    }
    private static IdeCodeEditor editor(View view){if(view instanceof IdeCodeEditor)return(IdeCodeEditor)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)view).getChildAt(i));if(e!=null)return e;}return null;}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static boolean clickLabel(View view,String text) {
        if(view.isShown()&&view instanceof TextView&&(text.contentEquals(((TextView)view).getText())
                ||view.getContentDescription()!=null&&text.contentEquals(view.getContentDescription()))){View target=view;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(clickLabel(((ViewGroup)view).getChildAt(i),text))return true;return false;
    }
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title) {
        closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));
        onData(new TypeSafeMatcher<Object>(){
            public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}
            public void describeTo(Description description){description.appendText(context.getString(title));}
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){
            public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}
            public String getDescription(){return "center menu item";}
            public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent parent=view.getParent();while(parent instanceof View&&!(parent instanceof ListView))parent=parent.getParent();assertTrue(parent instanceof ListView);ListView list=(ListView)parent;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}
        },click());
    }
    private static Set<String> ids(File root){Set<String> ids=new HashSet<>();for(File file:Optional.ofNullable(root.listFiles()).orElse(new File[0]))if(file.isDirectory())ids.add(file.getName());return ids;}
    private static int group(File root,Set<String> baseline)throws Exception{
        long end=SystemClock.uptimeMillis()+90000;while(SystemClock.uptimeMillis()<end){for(String id:ids(root))if(!baseline.contains(id)){File pid=new File(root,id+"/pid");if(pid.isFile())try{int value=Integer.parseInt(read(pid).trim());if(alive(value))return value;}catch(NumberFormatException ignored){}}SystemClock.sleep(20);}throw new AssertionError("No native import action group");
    }
    private static boolean alive(int pid){try{android.system.Os.kill(-pid,0);return true;}catch(android.system.ErrnoException error){return error.errno!=android.system.OsConstants.ESRCH;}}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nIMPORT_ACTION_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
    private static void restore(SharedPreferences prefs,Map<String,?> values){
        SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> entry:values.entrySet()){Object value=entry.getValue();String key=entry.getKey();
            if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);else if(value instanceof Integer)edit.putInt(key,(Integer)value);else if(value instanceof Long)edit.putLong(key,(Long)value);else if(value instanceof Float)edit.putFloat(key,(Float)value);else if(value instanceof String)edit.putString(key,(String)value);else if(value instanceof Set)edit.putStringSet(key,new HashSet<>((Set<String>)value));}
        assertTrue(edit.commit());
    }
}
