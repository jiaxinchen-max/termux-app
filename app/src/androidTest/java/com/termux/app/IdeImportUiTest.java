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
import org.json.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class IdeImportUiTest {
    @Test(timeout=1200000) public void sourceDraftTypesAddImportsAtomicallyAndImportStatementsComplete() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeJobStore jobs=new IdeJobStore(context);Properties priorJob=jobs.read();assertFalse(IdeJobStore.active(priorJob));
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=prefs.getAll();
        IdeEditorSettings settings=IdeEditorSettings.load(context);settings.automaticJavaCompletion=true;settings.automaticJavaDiagnostics=false;settings.automaticXmlCompletion=false;settings.save(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        String reuse=InstrumentationRegistry.getArguments().getString("ideImportFixture");
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideImportKeep"));
        File project;
        if(reuse!=null){assertTrue(reuse.startsWith("ui-import-"));project=workspace.project(reuse);}
        else try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-import-"+UUID.randomUUID(),"test.ide.imports",wrapper,license);
        }
        File file=new File(project,"app/code/Demo.java"),helper=new File(project,"app/code/Imported.java");
        String disk="package app; class Demo{}\n";
        String helperDisk="package disk; public class Imported {public static int CONSTANT; public static void factory(){} public void instance(){}}\n";
        String helperDraft=helperDisk.replace("package disk;","package models;").replace("public void instance(){}","public void instance(){} public static class Nested{}");
        Set<String> jobsCreated=new HashSet<>();JSONObject metrics=new JSONObject();
        try {
            workspace.write(file,disk);workspace.write(helper,helperDisk);
            if(reuse==null) {
                File script=new File(project,"app/build.gradle");workspace.write(script,read(script)+"\nandroid.sourceSets.main.java.srcDir 'code'\n");
                File properties=new File(project,"gradle.properties");workspace.write(properties,read(properties)+"\norg.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\n");
                phase("sync "+project.getName());
                String before=jobs.read().getProperty("id");long started=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());
                while(SystemClock.uptimeMillis()-started<600000) {
                    Properties job=jobs.read();
                    if(job.getProperty("id")!=null&&!job.getProperty("id").equals(before)&&!IdeJobStore.active(job)) {
                        jobsCreated.add(job.getProperty("id"));assertEquals(jobs.log(job),"succeeded",job.getProperty("state"));break;
                    }
                    SystemClock.sleep(200);
                }
                assertFalse("Real sync did not finish",jobsCreated.isEmpty());metrics.put("real_sync_ms",SystemClock.uptimeMillis()-started);
            }
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
            assertTrue(new IdeModuleContexts(model).forFile(file).sources.contains(file.getParentFile().getCanonicalFile()));
            metrics.put("project",project.getName()).put("syncedAt",model.getLong("syncedAt")).put("real_model_reused",reuse!=null);
            phase("real model ready "+project.getName());
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                openProject(scenario,project);
                for(String name:new String[]{"app","code"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),name,false));
                open(scenario,helper,helperDisk);edit(scenario,helperDraft,helperDraft.length());open(scenario,file,disk);
                String base="// 😀\npackage app;\n/** docs */\nclass Demo { Tail value; }\n";
                edit(scenario,base,base.indexOf("Tail"));
                scenario.onActivity(a->{IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));editor.requestFocus();io.github.rosemoe.sora.text.CharPosition at=editor.getCursor().left();editor.getText().insert(at.line,at.column,"Imp");});
                phase("automatic unimported type");awaitPopup(scenario);
                onData(new TypeSafeMatcher<Object>() {
                    @Override public boolean matchesSafely(Object item){return item instanceof io.github.rosemoe.sora.lang.completion.CompletionItem
                        &&"Imported".contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)item).label)
                        &&"models.Imported".contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)item).desc);}
                    @Override public void describeTo(Description d){d.appendText("Imported from unsaved models package");}
                }).inRoot(isPlatformPopup()).perform(click());
                await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();return text.contains("import models.Imported;")&&text.contains("Imported value;");});
                AtomicReference<String> completed=new AtomicReference<>();
                scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));String text=ed.getText().toString();completed.set(text);
                    assertTrue(text.startsWith("// 😀\npackage app;"));assertTrue(text.contains("/** docs */\nclass Demo"));
                    assertEquals(text.indexOf("Imported value")+8,ed.getSelectionStart());});
                assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,base.replace("Tail","ImpTail"));
                menu(scenario,context,R.string.ide_redo);awaitText(scenario,completed.get());scenario.recreate();awaitText(scenario,completed.get());
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,base.replace("Tail","ImpTail"));
                phase("automatic import and single undo passed");
                metrics.put("automatic_import_from_other_draft",true).put("single_undo_redo_and_recreation",true).put("cursor_after_selected_type",true);
                manual(scenario,context,"package app;\nimport java.ut¦Tail;\nclass Demo{}\n","util\njava.util","package app;\nimport java.util;\nclass Demo{}\n");
                manual(scenario,context,"package app;\nimport static models.Imported.CON¦Tail;\nclass Demo{}\n","CONSTANT\nstatic models.Imported.CONSTANT","package app;\nimport static models.Imported.CONSTANT;\nclass Demo{}\n");
                manual(scenario,context,"package app;\nimport models.Imported.Nes¦Tail;\nclass Demo{}\n","Nested\nmodels.Imported.Nested","package app;\nimport models.Imported.Nested;\nclass Demo{}\n");
                metrics.put("import_package_static_and_nested_type",true);
                manual(scenario,context,"package app;\nimport models.Imported;\nclass Demo { Imp¦Tail value; }\n","Imported\nmodels.Imported","package app;\nimport models.Imported;\nclass Demo { Imported value; }\n");
                metrics.put("existing_import_not_duplicated",true);assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));
                phase("diagnostic import actions");
                String unresolved = "// 😀\npackage app;\n/** docs */\nclass Demo { Imported value; }\n";
                int left = unresolved.indexOf("Demo"), right = left + 4;
                edit(scenario,unresolved,left);
                scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).restoreSelection(left,right));
                diagnose(scenario,context);
                choose(scenario,context.getString(R.string.ide_java_go_to_problem));
                await(scenario,a->editor(a.findViewById(android.R.id.content)).getSelectionStart()==unresolved.indexOf("Imported"));
                assertText(scenario,unresolved);
                scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).restoreSelection(left,right));
                diagnose(scenario,context);choose(scenario,context.getString(R.string.ide_java_add_import));
                awaitChoice(scenario,"models.Imported");
                onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
                assertText(scenario,unresolved);
                diagnose(scenario,context);choose(scenario,context.getString(R.string.ide_java_add_import));
                choose(scenario,"models.Imported");
                await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().contains("import models.Imported;"));
                AtomicReference<String> repaired = new AtomicReference<>();
                scenario.onActivity(a->{
                    IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));String text=ed.getText().toString();repaired.set(text);
                    String header=text.substring(unresolved.indexOf(';')+1,text.indexOf("/** docs */"));
                    assertTrue(header.contains("import models.Imported;"));
                    assertEquals(unresolved,text.replace(header,"\n"));
                    int shift=text.length()-unresolved.length();
                    assertEquals(left+shift,ed.getSelectionStart());assertEquals(right+shift,ed.getCursor().getRight());
                });
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,unresolved);
                menu(scenario,context,R.string.ide_redo);awaitText(scenario,repaired.get());
                scenario.recreate();awaitText(scenario,repaired.get());
                menu(scenario,context,R.string.ide_undo);awaitText(scenario,unresolved);
                diagnose(scenario,context);choose(scenario,context.getString(R.string.ide_java_add_import));
                awaitChoice(scenario,"models.Imported");scenario.recreate();awaitText(scenario,unresolved);
                metrics.put("diagnostic_import_fix_cancel_and_navigation",true)
                    .put("diagnostic_import_only_preserves_selection",true)
                    .put("diagnostic_import_undo_redo_and_recreation",true);
                assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));
            }
            metrics.put("drafts_not_saved",true);
            try(OutputStream out=new FileOutputStream(new File(context.getCacheDir(),"ide-import-metrics.json"))){out.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            restore(prefs,previous);IdePreference.setEnabled(context,enabled);
            Properties job=jobs.read();if(project.getName().equals(job.getProperty("project"))&&IdeJobStore.active(job)) {
                IdeBuildService.start(context,"cancel",null);long end=SystemClock.uptimeMillis()+20000;
                while(IdeJobStore.active(jobs.read())&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100);
            }
            job=jobs.read();if(project.getName().equals(job.getProperty("project"))&&!IdeJobStore.active(job)){jobsCreated.add(job.getProperty("id"));jobs.write(priorJob);}
            for(String id:jobsCreated)delete(jobs.directory(id));
            if(!keep&&!IdeJobStore.active(jobs.read())) {
                StringBuilder key=new StringBuilder();for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",b&255));
                for(String suffix:new String[]{".json",".json.bak",".json.new"})new File(context.getFilesDir(),"ide-project-models/"+key+suffix).delete();workspace.deleteProject(project);
            }
        }
    }
    private static void phase(String text) {
        android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nIMPORT_PHASE "+text+"\n");
        InstrumentationRegistry.getInstrumentation().sendStatus(2,status);
    }
    private static void edit(ActivityScenario<IdeActivity> scenario,String text,int cursor) {
        await(scenario,IdeImportUiTest::ready);scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));ed.getText().replace(0,ed.length(),text);ed.setSelection(cursor);});
    }
    private static void awaitText(ActivityScenario<IdeActivity> scenario,String text){await(scenario,a->ready(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));}
    private static void awaitPopup(ActivityScenario<IdeActivity> scenario) {
        long end=SystemClock.uptimeMillis()+120000;
        while(SystemClock.uptimeMillis()<end) {
            AtomicBoolean result=new AtomicBoolean();scenario.onActivity(a->result.set(editor(a.findViewById(android.R.id.content)).getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).isShowing()));
            if(result.get())return;SystemClock.sleep(100);
        }
        AtomicReference<String> error=new AtomicReference<>("");
        scenario.onActivity(a->{
            TextView status=a.findViewById(R.id.ide_java_completion_status);error.set(status==null?"":status.getText().toString());
            try {java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("automaticCompletionError");field.setAccessible(true);
                Object problem=field.get(a);if(problem instanceof Throwable)error.set(error.get()+"\n"+android.util.Log.getStackTraceString((Throwable)problem));
            }catch(ReflectiveOperationException ignored){}
        });
        fail("Native auto-import candidate did not appear: "+error.get());
    }
    private static void manual(ActivityScenario<IdeActivity> scenario,Context context,String marked,String row,String expected) {
        phase("manual "+row.replace('\n',' '));
        edit(scenario,marked.replace("¦",""),marked.indexOf('¦'));menu(scenario,context,R.string.ide_java_complete);
        long end=SystemClock.uptimeMillis()+180000;boolean selected=false;
        while(SystemClock.uptimeMillis()<end&&!selected) {
            AtomicBoolean clicked=new AtomicBoolean();scenario.onActivity(a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(select(root,row)){clicked.set(true);break;}});selected=clicked.get();
            if(!selected)SystemClock.sleep(100);
        }
        assertTrue("Missing native import candidate "+row,selected);awaitText(scenario,expected);
    }
    private static boolean select(View view,String text) {
        return select(view,value->text.equals(value));
    }
    private static boolean select(View view,java.util.function.Predicate<String> matches) {
        if(view instanceof ListView) {
            ListView list=(ListView)view;for(int i=0;i<list.getAdapter().getCount();i++)if(matches.test(String.valueOf(list.getAdapter().getItem(i)))) {
                View child=list.getChildAt(i-list.getFirstVisiblePosition());return child!=null&&child.isShown()&&list.performItemClick(child,i,list.getAdapter().getItemId(i));
            }
        }
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(select(((ViewGroup)view).getChildAt(i),matches))return true;
        return false;
    }
    private static void choose(ActivityScenario<IdeActivity> scenario,String label) {
        choose(scenario,value->label.equals(value),label);
    }
    private static void diagnose(ActivityScenario<IdeActivity> scenario,Context context) {
        menu(scenario,context,R.string.ide_java_diagnostics);
        choose(scenario,value->value.contains("Imported")&&value.contains("cannot find symbol"),"unresolved Imported diagnostic");
    }
    private static void choose(ActivityScenario<IdeActivity> scenario,java.util.function.Predicate<String> predicate,String label) {
        long end=SystemClock.uptimeMillis()+180000;
        while(SystemClock.uptimeMillis()<end) {
            AtomicBoolean selected=new AtomicBoolean();scenario.onActivity(a->{for(View view:android.view.inspector.WindowInspector.getGlobalWindowViews())if(select(view,predicate)){selected.set(true);break;}});
            if(selected.get())return;SystemClock.sleep(100);
        }
        fail("Missing action "+label);
    }
    private static void awaitChoice(ActivityScenario<IdeActivity> scenario,String label) {
        long end=SystemClock.uptimeMillis()+180000;
        while(SystemClock.uptimeMillis()<end) {
            AtomicBoolean visible=new AtomicBoolean();scenario.onActivity(a->{for(View view:android.view.inspector.WindowInspector.getGlobalWindowViews())if(hasChoice(view,label)){visible.set(true);break;}});
            if(visible.get())return;SystemClock.sleep(100);
        }
        fail("Missing import choice "+label);
    }
    private static boolean hasChoice(View view,String label) {
        if(view instanceof ListView) {
            ListView list=(ListView)view;for(int i=0;i<list.getAdapter().getCount();i++)if(label.equals(String.valueOf(list.getAdapter().getItem(i))))return true;
        }
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasChoice(((ViewGroup)view).getChildAt(i),label))return true;
        return false;
    }
    private static void assertText(ActivityScenario<IdeActivity> scenario,String expected) {
        scenario.onActivity(a->assertEquals(expected,editor(a.findViewById(android.R.id.content)).getText().toString()));
    }
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int label) {
        closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions),false));
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(label).contentEquals(((MenuItem)value).getTitle());}
            @Override public void describeTo(Description d){d.appendText("menu "+context.getString(label));}
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){
            public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}
            public String getDescription(){return "center menu row before normal click";}
            public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent parent=view.getParent();while(parent instanceof View&&!(parent instanceof ListView))parent=parent.getParent();assertTrue(parent instanceof ListView);ListView list=(ListView)parent;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}
        },click());
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static void delete(File file) { if (file.isDirectory()) for (File child : Optional.ofNullable(file.listFiles()).orElse(new File[0])) delete(child); file.delete(); }
    private static void restore(SharedPreferences preferences, Map<String, ?> values) {
        SharedPreferences.Editor edit = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            Object v = entry.getValue(); String k = entry.getKey();
            if (v instanceof Boolean) edit.putBoolean(k, (Boolean)v);
            else if (v instanceof Integer) edit.putInt(k, (Integer)v);
            else if (v instanceof Long) edit.putLong(k, (Long)v);
            else if (v instanceof Float) edit.putFloat(k, (Float)v);
            else if (v instanceof String) edit.putString(k, (String)v);
            else if (v instanceof Set) edit.putStringSet(k, new HashSet<>((Set<String>)v));
        }
        assertTrue(edit.commit());
    }
    private static boolean ready(IdeActivity a) {
        IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); return e != null && e.isEditable();
    }
    private static void openProject(ActivityScenario<IdeActivity> scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    private static void open(ActivityScenario<IdeActivity> scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Close files UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            if (held) { if (view.isLongClickable()) return view.performLongClick(); }
            else {
                View target = view;
                while (!target.isClickable() && target.getParent() instanceof View) target = (View)target.getParent();
                return target.performClick();
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (clickLabel(((ViewGroup)view).getChildAt(i), label, held)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
