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

/** New AST selection flow, reusing the retained fingerprint-valid real model. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeSelectionUiTest {
    @Test(timeout=300000) public void draftAstExpansionStaleCursorLifecycleAndLocalSelectionActions()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,Context.MODE_PRIVATE);Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        try {
            String name=InstrumentationRegistry.getArguments().getString("ideSelectionProject");assertNotNull(name);
            File project=new IdeWorkspace(new File(context.getFilesDir(),"home/projects")).project(name),file=new File(project,"src/main/java/Demo.java");
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());assertEquals("Java",new IdeModuleContexts(model).forFile(file).type);
            String disk=new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
            String type="SelectionProbe"+UUID.randomUUID().toString().replace("-","");
            String body="{\r\n    return 1 + 2;\r\n  }",method="int calc() "+body,draft=disk+"\r\n/* 😀 */\r\nclass "+type+" {\r\n  "+method+"\r\n}\r\n";
            int point=draft.indexOf("1 + 2"),methodStart=draft.indexOf(method),bodyStart=draft.indexOf(body);
            JSONObject metrics=new JSONObject().put("project",name).put("file",file.getCanonicalPath()).put("synced_at",model.getLong("syncedAt")).put("reused_real_model",true).put("sync_ms",0);
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(name)).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"src","main","java","Demo.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part));
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),draft);editor(a).setSelection(point);});
                menu(scenario,context,R.string.ide_java_expand_selection);await(scenario,a->selected(a,point,point+1));
                menu(scenario,context,R.string.ide_java_expand_selection);await(scenario,a->selected(a,point,point+5));
                scenario.onActivity(a->editor(a).restoreSelection(bodyStart,bodyStart+body.length()));
                menu(scenario,context,R.string.ide_java_expand_selection);await(scenario,a->selected(a,methodStart,methodStart+method.length()));
                scenario.onActivity(a->{assertEquals(draft,editor(a).getText().toString());editor(a).setSelection(point);invokeExpansion(a);editor(a).setSelection(methodStart);});
                await(scenario,a->ready(a)&&!busy(a));scenario.onActivity(a->assertTrue("Moved cursor must reject stale response",selected(a,methodStart,methodStart)));
                scenario.onActivity(a->{editor(a).setSelection(point);invokeExpansion(a);});scenario.recreate();
                await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));scenario.onActivity(a->assertFalse(editor(a).isInLongSelect()));
                menu(scenario,context,android.R.string.selectAll);await(scenario,a->selected(a,0,draft.length()));
                menu(scenario,context,R.string.ide_begin_long_select);await(scenario,a->editor(a).isInLongSelect()&&selected(a,0,0));
                onView(isAssignableFrom(IdeCodeEditor.class)).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,view->{
                    IdeCodeEditor editor=(IdeCodeEditor)view;io.github.rosemoe.sora.text.CharPosition pos=editor.getText().getIndexer().getCharPosition(point);
                    int[] location=new int[2];editor.getLocationOnScreen(location);return new float[]{location[0]+editor.getCharOffsetX(pos.line,pos.column)+1,location[1]+editor.getCharOffsetY(pos.line,pos.column)-editor.getRowHeight()/2f};
                },androidx.test.espresso.action.Press.FINGER));
                await(scenario,a->!editor(a).isInLongSelect()&&editor(a).getSelectionStart()==0&&editor(a).getCursor().getRight()>0);
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals(draft));
            }
            assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity()).getLong("syncedAt"));
            metrics.put("literal_expression_and_method",true).put("unsaved_crlf_utf16",true).put("stale_cursor_rejected",true).put("recreation_cancels_request",true)
                .put("select_all",true).put("long_select_real_tap",true).put("no_undo_entries_from_selection",true).put("disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-selection-expansion-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
        }
    }
    private static boolean selected(IdeActivity activity,int start,int end){return ready(activity)&&editor(activity).getSelectionStart()==start&&editor(activity).getCursor().getRight()==end;}
    private static boolean busy(IdeActivity activity){try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("busy");field.setAccessible(true);return field.getBoolean(activity);}catch(Exception error){throw new AssertionError(error);}}
    private static void invokeExpansion(IdeActivity activity){try{java.lang.reflect.Method method=IdeActivity.class.getDeclaredMethod("runLanguage",String.class);method.setAccessible(true);method.invoke(activity,"expand-selection");}catch(Exception error){throw new AssertionError(error);}}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Selection UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
