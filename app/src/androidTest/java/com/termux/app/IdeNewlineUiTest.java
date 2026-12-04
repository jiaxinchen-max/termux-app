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
public class IdeNewlineUiTest {
 @Test(timeout=180000) public void imeEnterUsesPluginAcrossRecreationAndSettingsWithoutSaving()throws Exception {
  Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
  SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=new HashMap<>(prefs.getAll());
  IdeEditorSettings settings=IdeEditorSettings.load(context);settings.treeSitter=true;settings.javaBracketNewlines=true;settings.softTabs=true;settings.tabWidth=4;settings.colorScheme="";
  settings.automaticJavaCompletion=false;settings.automaticJavaSignature=false;settings.automaticJavaDiagnostics=false;settings.automaticXmlCompletion=false;settings.save(context);
  IdeJobStore jobs=new IdeJobStore(context);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-newline-"+UUID.randomUUID());assertTrue(project.mkdir());
  File file=new File(project,"Demo.java"),json=new File(project,"data.json");String disk="class Demo {\r\n    void f() {}\r\n}\r\n";
  workspace.write(file,disk);workspace.write(json,"{}\n");long start=SystemClock.elapsedRealtime();
  try {
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
    await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project),false));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getName(),false));await(scenario,a->nativeRules(a,1));
    String expanded=disk.replace("{}","{\r\n        \r\n    }");
    enter(scenario,disk,true);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(expanded));
    scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));assertEquals(expanded.indexOf("        ")+8,ed.getSelectionStart());});
    scenario.recreate();await(scenario,a->nativeRules(a,1)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(expanded));
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
    menu(scenario,context,R.string.ide_editor_settings);onView(withText(context.getString(R.string.ide_editor_soft_tabs))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    assertFalse(IdeEditorSettings.load(context).softTabs);await(scenario,a->nativeRules(a,1));
    String tabs="class Demo {\r\n\tvoid f() {}\r\n}\r\n";
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).getText().replace(0,editor(a.findViewById(android.R.id.content)).length(),tabs));
    enter(scenario,tabs,false);String tabExpanded=tabs.replace("{}","{\r\n\t\t\r\n\t}");await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabExpanded));
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(tabs));
    await(scenario,a->clickLabel(a.findViewById(android.R.id.content),json.getName(),false));await(scenario,a->nativeRules(a,1));
    await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getPath(),false));await(scenario,a->nativeRules(a,1));
    assertEquals(disk,read(file));
    menu(scenario,context,R.string.ide_editor_settings);onView(withText(context.getString(R.string.ide_editor_treesitter))).inRoot(isDialog()).perform(scrollTo(),click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));return ed.getSyntaxEngine().equals("lexical")&&ed.getEditorLanguage().getNewlineHandlers().length==0;});
    enter(scenario,tabs,true);String plain=tabs.replace("{}","{\n\t}");await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(plain));
    assertEquals(disk,read(file));assertEquals(before,jobs.read());
   }
   JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("ime_and_hardware_enter",true).put("crlf_and_spaces_tabs",true)
      .put("recreate_preserves_draft_and_one_undo",true).put("json_has_own_handler",true).put("disable_clears_rules_and_sora_fallback",true).put("native_semantic_language_preserved",true).put("disk_unchanged",true).put("new_syncs",0);
   Files.write(new File(context.getCacheDir(),"ide-newline-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
  } finally {
   SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> entry:previous.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());IdePreference.setEnabled(context,enabled);
   workspace.deleteProject(project);context.getSharedPreferences("termux_ide_recent_projects",0).edit().remove(project.getPath()).commit();
  }
 }
 private static void enter(ActivityScenario<IdeActivity> scenario,String source,boolean ime){
  scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));ed.requestFocus();ed.setSelection(source.indexOf("{}")+1);
   if(ime){android.view.inputmethod.InputConnection connection=ed.onCreateInputConnection(new android.view.inputmethod.EditorInfo());assertNotNull(connection);assertTrue(connection.commitText("\n",1));}
   else {assertTrue(ed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER)));ed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER));}
  });
 }
 private static boolean nativeRules(IdeActivity a,int count){IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));return ed!=null&&ed.isEditable()&&ed.getSyntaxEngine().equals("tree-sitter")&&ed.getEditorLanguage().getNewlineHandlers().length==count;}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center selected menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent parent=view.getParent();while(parent instanceof View&&!(parent instanceof ListView))parent=parent.getParent();ListView list=(ListView)parent;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Syntax UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText()) || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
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
