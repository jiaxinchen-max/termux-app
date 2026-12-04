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
public class IdeExactImportUiTest {
    @Test(timeout=180000) public void unresolvedCallAddsStaticImportAndUndoesOnlyTheImport() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(context.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        String name = "StaticImportProbe" + UUID.randomUUID().toString().replace("-", "");
        File file = new File(project, "app/src/main/java/" + name + ".java");
        String disk = "package probe; class " + name + " {}\n";
        String draft = "package probe;\r\n/** keep */\r\nclass " + name
            + " { String run() { return requireNonNull(\"ok\"); } }\r\n";
        String repaired = draft.replace("package probe;", "package probe;\r\nimport static java.util.Objects.requireNonNull;\r\n\r\n");
        int cursor = draft.indexOf("requireNonNull") + 4;
        IdeJobStore jobs = new IdeJobStore(context);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        assertTrue(file.createNewFile());
        boolean enabled = IdePreference.isEnabled(context);
        SharedPreferences prefs = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = context.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> previous = new HashMap<>(prefs.getAll()), previousRecent = new HashMap<>(recent.getAll());
        try {
            Files.write(file.toPath(), disk.getBytes(StandardCharsets.UTF_8));
            IdePreference.setEnabled(context, true);
            prefs.edit().putBoolean("automaticJavaDiagnostics", false).putBoolean("automaticJavaCompletion", false)
                .putBoolean("automaticJavaSignature", false).putBoolean("treeSitter", false).commit();
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for (String part : new String[]{"app", "src", "main", "java", file.getName()})
                    await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), part));
                await(scenario, a -> ready(a) && editor(a).getText().toString().equals(disk));
                scenario.onActivity(a -> {
                    IdeCodeEditor target = editor(a);
                    target.getText().replace(0, target.length(), draft);
                    target.setSelection(cursor);
                });
                menu(scenario, context, R.string.ide_java_diagnostics);
                await(scenario, a -> clickDialog("requireNonNull"));
                await(scenario, a -> clickDialog(a.getString(R.string.ide_java_add_static_import)));
                await(scenario, a -> clickDialog("static java.util.Objects.requireNonNull"));
                await(scenario, a -> editor(a).getText().toString().equals(repaired));
                scenario.onActivity(a -> assertEquals(cursor + repaired.length() - draft.length(), editor(a).getSelectionStart()));
                menu(scenario, context, R.string.ide_undo);
                await(scenario, a -> editor(a).getText().toString().equals(draft));
            }
            assertEquals(disk, read(file));
            assertEquals(before, jobs.read());
        } finally {
            restore(prefs, previous);
            restore(recent, previousRecent);
            IdePreference.setEnabled(context, enabled);
            Files.deleteIfExists(file.toPath());
        }
    }

    @Test(timeout=300000) public void oneLetterDiagnosticUsesOtherDraftAndKeepsSelectionUndoAndDisk() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project=new File(context.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();
        JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
        IdeJobStore jobs=new IdeJobStore(context);Properties jobBefore=jobs.read();assertFalse(IdeJobStore.active(jobBefore));
        String suffix=UUID.randomUUID().toString().replace("-",""),name="ExactImportProbe"+suffix,pkg="exact"+suffix;
        File root=new File(project,"app/src/main/java"),folder=new File(root,"uiExact"+suffix),file=new File(root,name+".java"),helper=new File(folder,"C.java");
        assertFalse(folder.exists());assertFalse(file.exists());assertTrue(folder.mkdir());
        String disk="package app; class "+name+" {}\n",helperDisk="package disk"+suffix+"; public class C{}\n";
        String helperDraft="package "+pkg+"; public class C{}\n";
        String draft="/* 😀 */\r\npackage app;\r\n/** keep */\r\nclass "+name+" { C value; }\r\n";
        Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));Files.write(helper.toPath(),helperDisk.getBytes(StandardCharsets.UTF_8));
        assertNotNull(new IdeModuleContexts(model).forFile(file));
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).putBoolean("treeSitter",false).commit();
        long started=SystemClock.elapsedRealtime();
        try {
            JSONObject problem=null;JSONArray documents=new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath()).put("text",helperDraft));
            JSONArray errors=new IdeNativeLanguageClient().request(context,project,file,draft,1,0,documents,"diagnostics").getJSONArray("diagnostics");
            for(int i=0;i<errors.length();i++){IdeImportFix fix=IdeImportFix.forDiagnostic(errors.getJSONObject(i),file,draft);if(fix!=null&&fix.name.equals("C"))problem=errors.getJSONObject(i);}
            assertNotNull(errors.toString(),problem);String message=problem.getString("message");int selection=draft.indexOf(name);
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"app","src","main","java",folder.getName(),"C.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(helperDisk));
                scenario.onActivity(a->editor(a).getText().replace(0,editor(a).length(),helperDraft));
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getName()));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(selection,selection+name.length());});
                for(int attempt=0;attempt<3;attempt++) {
                    menu(scenario,context,R.string.ide_java_diagnostics);await(scenario,a->clickDialog(message));
                    await(scenario,a->clickDialog(a.getString(R.string.ide_java_add_import)));
                    await(scenario,a->dialogContains(pkg+".C"));
                    if(attempt==0)onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                    else if(attempt==1){scenario.recreate();await(scenario,IdeExactImportUiTest::ready);assertFalse(dialogContains(pkg+".C"));}
                    else await(scenario,a->clickDialog(pkg+".C"));
                    if(attempt<2)scenario.onActivity(a->assertEquals(draft,editor(a).getText().toString()));
                }
                AtomicReference<String> repaired=new AtomicReference<>();
                await(scenario,a->ready(a)&&editor(a).getText().toString().contains("import "+pkg+".C;"));
                scenario.onActivity(a->{String after=editor(a).getText().toString();repaired.set(after);int from=after.indexOf("import "),to=after.indexOf("/** keep */");
                    assertEquals(draft,after.substring(0,from)+after.substring(to));assertFalse(after.replace("\r\n","").contains("\n"));
                    int shift=after.length()-draft.length();assertEquals(selection+shift,editor(a).getSelectionStart());assertEquals(selection+name.length()+shift,editor(a).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(repaired.get()));
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(repaired.get()));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(draft));
                JSONObject checked=new IdeNativeLanguageClient().request(context,project,file,repaired.get(),2,0,documents,"diagnostics");
                Files.write(new File(context.getCacheDir(),"ide-exact-import-final-diagnostics.json").toPath(),checked.toString(2).getBytes(StandardCharsets.UTF_8));
                JSONArray remaining=checked.getJSONArray("diagnostics");
                for(int i=0;i<remaining.length();i++)assertNotEquals(checked.toString(),"ERROR",remaining.getJSONObject(i).getString("severity"));
            }
            assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));assertEquals(jobBefore,jobs.read());
            assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity()).getLong("syncedAt"));
            JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("project",project.getName()).put("synced_at",model.getLong("syncedAt")).put("new_syncs",0)
                .put("one_letter_exact_import_from_other_unsaved_package",true).put("cancel_recreate_apply",true).put("selection_crlf_header_single_undo_redo",true).put("zero_errors_after_import",true).put("disk_unchanged",true);
            Files.write(new File(context.getCacheDir(),"ide-exact-import-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally {restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);Files.deleteIfExists(file.toPath());Files.deleteIfExists(helper.toPath());assertTrue(folder.delete());}
    }
    private static boolean dialogContains(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(hasItem(root,text))return true;return false;}
    private static boolean hasItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text))return true;}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(hasItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void restore(SharedPreferences preferences,Map<String,?> previous){SharedPreferences.Editor edit=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)edit.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)edit.putInt(item.getKey(),(Integer)value);else if(value instanceof String)edit.putString(item.getKey(),(String)value);else if(value instanceof Long)edit.putLong(item.getKey(),(Long)value);else if(value instanceof Float)edit.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)edit.putStringSet(item.getKey(),(Set<String>)value);}assertTrue(edit.commit());}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Exact import UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
