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

/** Local editor actions intentionally work in an unsynced Java project. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeLineCommentsUiTest {
    @Test(timeout=180000) public void unsyncedJavaLineCommentsUndoRecreationAndFileTypeGate()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);
        Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-line-comments-"+UUID.randomUUID());assertTrue(project.mkdir());
        File java=new File(project,"Demo.java"),xml=new File(project,"Other.xml");
        String disk="class Demo {}\r\n",other="<resources/>\r\n";
        workspace.write(java,disk);workspace.write(xml,other);
        String draft=disk+"  int value = 1;\r\n\t// already 😀\r\n\r\nlast\r\n";
        String commented=disk+"//  int value = 1;\r\n//\t// already 😀\r\n//\r\n//last\r\n";
        JSONObject metrics=new JSONObject().put("project",project.getName()).put("sync_ms",0).put("component_requests",0);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),java.getName()));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                int left=draft.indexOf("int value"),right=draft.indexOf("last");
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).restoreSelection(left,right);});
                menu(scenario,context,R.string.ide_java_comment_lines);
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(commented));
                scenario.onActivity(a->{assertEquals(left+2,editor(a).getSelectionStart());assertEquals(right+8,editor(a).getCursor().getRight());});
                scenario.recreate();await(scenario,a->ready(a)&&editor(a).getText().toString().equals(commented));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(commented));
                scenario.onActivity(a->editor(a).restoreSelection(left+2,right+8));
                menu(scenario,context,R.string.ide_java_uncomment_lines);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(commented));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),xml.getName()));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(other));
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));
                for(int title:new int[]{R.string.ide_java_comment_lines,R.string.ide_java_uncomment_lines})
                    onData(menuTitle(context,title)).inRoot(isPlatformPopup()).check(androidx.test.espresso.assertion.ViewAssertions.matches(org.hamcrest.Matchers.not(isEnabled())));
                pressBack();
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),java.getName()));await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
            }
            assertEquals(disk,new String(Files.readAllBytes(java.toPath()),StandardCharsets.UTF_8));
            assertEquals(other,new String(Files.readAllBytes(xml.toPath()),StandardCharsets.UTF_8));
            metrics.put("inclusive_end_line_zero_column",true).put("blank_and_already_commented_lines",true).put("crlf_emoji_and_selection",true)
                .put("single_undo_redo_recreation",true).put("xml_actions_disabled",true).put("draft_retained_across_tabs",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-line-comments-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            workspace.deleteProject(project);
        }
    }
    private static org.hamcrest.Matcher<Object> menuTitle(Context context,int title){return new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}};}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Override methods UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
