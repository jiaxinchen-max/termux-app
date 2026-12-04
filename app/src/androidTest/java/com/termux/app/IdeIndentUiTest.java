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
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;


@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeIndentUiTest {
 @Test(timeout=180000) public void actualEnterUsesQueryIndentThenSettingsAndRecreationKeepOneUndo()throws Exception {
  Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
  SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> old=prefs.getAll();IdeEditorSettings settings=IdeEditorSettings.load(context);settings.treeSitter=true;settings.javaBracketNewlines=true;settings.javaQueryIndentation=true;settings.softTabs=true;settings.tabWidth=4;settings.colorScheme="";settings.automaticJavaCompletion=false;settings.automaticJavaSignature=false;settings.automaticJavaDiagnostics=false;settings.automaticXmlCompletion=false;settings.save(context);
  IdeJobStore jobs=new IdeJobStore(context);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-indent-"+UUID.randomUUID());assertTrue(project.mkdir());
  File source=new File(project,"Demo.java");String marked="class Demo {\n    void f() {\n        if (true) {¦\n        }\n    }\n}\n",disk=marked.replace("¦","");workspace.write(source,disk);long start=SystemClock.elapsedRealtime();
  try {
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
    openProject(scenario,project);open(scenario,source,disk);await(scenario,IdeIndentUiTest::nativeReady);
    long enterStart=SystemClock.elapsedRealtime();enter(scenario,marked,true);String expanded=marked.replace("¦","\n            ");await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(expanded));long firstMs=SystemClock.elapsedRealtime()-enterStart;
    scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));assertEquals(12,ed.getCursor().getLeftColumn());});scenario.recreate();await(scenario,a->nativeReady(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(expanded));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
    menu(scenario,context,R.string.ide_editor_settings);onView(withText(context.getString(R.string.ide_editor_soft_tabs))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,IdeIndentUiTest::nativeReady);
    String tabs=marked.replace("    ","\t"),tabDisk=tabs.replace("¦","");scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).getText().replace(0,editor(a.findViewById(android.R.id.content)).length(),tabDisk));enter(scenario,tabs,false);String tabExpanded=tabs.replace("¦","\n\t\t\t");await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabExpanded));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabDisk));
    AtomicReference<Object> document = new AtomicReference<>();
    scenario.onActivity(a -> document.set(nativeDocument(a)));
    assertNotNull(document.get());
    menu(scenario,context,R.string.ide_editor_settings);
    setOption(context,R.string.ide_editor_java_bracket_newlines);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a -> hasNativeOptions(a,false,true));
    scenario.onActivity(a -> assertSame(document.get(),nativeDocument(a)));
    enter(scenario,tabs,true);
    await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabExpanded));
    scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).undo());
    await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabDisk));

    menu(scenario,context,R.string.ide_editor_settings);
    setOption(context,R.string.ide_editor_java_bracket_newlines);
    setOption(context,R.string.ide_editor_java_query_indentation);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a -> hasNativeOptions(a,true,false));
    scenario.onActivity(a -> assertSame(document.get(),nativeDocument(a)));
    enter(scenario,tabs,true);
    String basic=tabs.replace("¦","\n\t\t");
    await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(basic));
    scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).undo());
    await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabDisk));

    menu(scenario,context,R.string.ide_editor_settings);
    setOption(context,R.string.ide_editor_treesitter);
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->editor(a.findViewById(android.R.id.content)).getSyntaxEngine().equals("lexical")&&nativeDocument(a)==null);
    verifyClipboardActions(scenario,context,tabDisk);
    assertEquals(disk,new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));assertEquals(before,jobs.read());JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("first_ime_enter_ms",firstMs).put("original_query_adds_nested_level",true).put("spaces_tabs_and_hardware_enter",true).put("recreation_and_single_undo",true).put("disable_clears_query_callback",true).put("source_and_job_unchanged",true).put("new_syncs",0);Files.write(new File(context.getCacheDir(),"ide-indent-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
   }
  } finally {
   restoreSettings(context, prefs, old, enabled);
   workspace.deleteProject(project);
   context.getSharedPreferences("termux_ide_recent_projects",0).edit().remove(project.getPath()).commit();
  }
 }
 @Test(timeout=120000) public void smartEnterUsesLanguageRulesWithJavaOptionsOff() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    boolean enabled = IdePreference.isEnabled(context);
    SharedPreferences prefs = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
    Map<String, ?> previous = prefs.getAll();
    IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
    File project = workspace.project("ui-query-indent-" + UUID.randomUUID());
    assertTrue(project.mkdir());
    String[] filenames = {"layout.xml", "data.json", "empty.json", "tags.xml", "Demo.kt", "script.kts"};
    String largePrefix = String.join("", Collections.nCopies(2300, "    // unrelated 😀 comment\n"));
    String[] samples = {
        "<root>\n    <section>¦\n        <item />\n    </section>\n</root>\n",
        "{\n    \"items\": [¦\n        1\n    ]\n}\n",
        "{\n    \"items\": [¦]\n}\n",
        "<root>\n    <section>¦</section>\n</root>\n",
        "class Demo {\n    fun run() {¦}\n}\n",
        "class Demo {\n" + largePrefix + "    fun run() {¦\n        go()\n    }\n}\n"
    };
    String[] insertions = {"\n        ", "\n        ", "\n        \n    ", "\n        \n    ", "\n        \n    ", "\n        "};
    try {
        IdePreference.setEnabled(context, true);
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        settings.treeSitter = true;
        settings.javaBracketNewlines = false;
        settings.javaQueryIndentation = false;
        settings.automaticXmlCompletion = false;
        settings.softTabs = true;
        settings.tabWidth = 4;
        settings.save(context);
        for (int i = 0; i < filenames.length; i++) {
            workspace.write(new File(project, filenames[i]), samples[i].replace("¦", ""));
        }

        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            openProject(scenario, project);
            for (int i = 0; i < filenames.length; i++) {
                File file = new File(project, filenames[i]);
                String marked = samples[i];
                String original = marked.replace("¦", "");
                String indented = marked.replace("¦", insertions[i]);
                open(scenario, file, original);
                await(scenario, activity -> hasNativeOptions(activity, true, true));
                enter(scenario, marked, i % 2 == 0);
                scenario.onActivity(activity -> {
                    IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
                    assertEquals(file.getName(), indented, editor.getText().toString());
                    assertEquals(8, editor.getCursor().getLeftColumn());
                    editor.undo();
                    assertEquals(original, editor.getText().toString());
                });
                assertEquals(original, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                closeSoftKeyboard();
            }
        }
    } finally {
        restoreSettings(context, prefs, previous, enabled);
        workspace.deleteProject(project);
        context.getSharedPreferences("termux_ide_recent_projects", 0).edit().remove(project.getPath()).commit();
    }
 }

 private static void restoreSettings(Context context, SharedPreferences prefs, Map<String, ?> previous, boolean enabled) {
    SharedPreferences.Editor restore = prefs.edit().clear();
    for (Map.Entry<String, ?> entry : previous.entrySet()) {
        String key = entry.getKey();
        Object value = entry.getValue();
        if (value instanceof Boolean) restore.putBoolean(key, (Boolean) value);
        else if (value instanceof String) restore.putString(key, (String) value);
        else if (value instanceof Integer) restore.putInt(key, (Integer) value);
        else if (value instanceof Float) restore.putFloat(key, (Float) value);
        else if (value instanceof Long) restore.putLong(key, (Long) value);
        else if (value instanceof Set) restore.putStringSet(key, new HashSet<>((Set<String>) value));
    }
    assertTrue(restore.commit());
    IdePreference.setEnabled(context, enabled);
 }

 private static void setOption(Context context,int label){
    onView(withText(context.getString(label))).inRoot(isDialog()).perform(scrollTo(),click());
 }
 private static Object nextField(Object target,String name){
    try {
        java.lang.reflect.Field field=target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    } catch(ReflectiveOperationException error) { throw new AssertionError(error); }
 }
 private static Object nativeDocument(IdeActivity activity){return nextField(nextField(activity,"syntax"),"nativeDocument");}
 private static boolean hasNativeOptions(IdeActivity activity,boolean brackets,boolean query){
    IdeCodeEditor editor=editor(activity.findViewById(android.R.id.content));
    return editor!=null&&editor.isEditable()&&editor.getSyntaxEngine().equals("tree-sitter")
        &&(editor.getEditorLanguage().getNewlineHandlers().length>0)==brackets
        &&(nextField(editor.getEditorLanguage(),"indentation")!=null)==query;
 }
 private static void verifyClipboardActions(ActivityScenario<IdeActivity> scenario, Context context, String draft){
    AtomicReference<ClipData> previous=new AtomicReference<>();
    String selected="Demo";
    try {
        scenario.onActivity(a -> {
            IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));
            previous.set(editor.getClipboardManager().getPrimaryClip());
            editor.setSelectionRegion(0,6,0,10);
        });
        menu(scenario,context,android.R.string.copy);
        scenario.onActivity(a -> {
            IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));
            assertEquals(draft,editor.getText().toString());
            assertEquals(selected,editor.getClipboardManager().getPrimaryClip().getItemAt(0).getText().toString());
        });
        menu(scenario,context,android.R.string.cut);
        await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft.replace(selected,"")));
        menu(scenario,context,android.R.string.paste);
        await(scenario,a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
    } finally {
        scenario.onActivity(a -> {
            ClipboardManager clipboard=editor(a.findViewById(android.R.id.content)).getClipboardManager();
            ClipData current=clipboard.getPrimaryClip();
            if(current!=null&&selected.contentEquals(current.getItemAt(0).getText())){
                if(previous.get()!=null)clipboard.setPrimaryClip(previous.get());
                else clipboard.clearPrimaryClip();
            }
        });
    }
 }
 private static boolean nativeReady(IdeActivity a){IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));return ed!=null&&ed.isEditable()&&ed.getSyntaxEngine().equals("tree-sitter")&&ed.getEditorLanguage().getNewlineHandlers().length==1;}
 private static void enter(ActivityScenario<IdeActivity> scenario,String marked,boolean ime){scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));ed.requestFocus();ed.setSelection(marked.indexOf('¦'));if(ime){android.view.inputmethod.InputConnection connection=ed.onCreateInputConnection(new android.view.inputmethod.EditorInfo());assertNotNull(connection);assertTrue(connection.commitText("\n",1));}else{assertTrue(ed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER)));ed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER));}});}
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
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Completion UI did not reach expected state");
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
