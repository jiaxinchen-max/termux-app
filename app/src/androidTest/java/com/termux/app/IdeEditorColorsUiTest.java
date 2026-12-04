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
import com.termux.ui.platform.UiThemePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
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
@SdkSuppress(minSdkVersion=29)
public class IdeEditorColorsUiTest {
    @Test(timeout=240000) public void selectReloadFallbackAndDarkVariantKeepDraftSelectionAndUndo()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences appearance=context.getSharedPreferences("local_games_settings",0);String previousTheme=appearance.getString("ui_theme",null);
        SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=new HashMap<>(preferences.getAll());preferences.edit().putString("colorScheme","").commit();
        File schemes=IdeEditorColors.directory(context).getCanonicalFile();boolean hadRoot=schemes.exists();assertTrue(schemes.isDirectory()||schemes.mkdirs());
        String key="ui-colors-"+UUID.randomUUID();File light=new File(schemes,key),dark=new File(schemes,key+"-dark");makeScheme(light,false,"#e8f0fa","#172b4d");makeScheme(dark,true,"#172b4d","#e8f0fa");
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-colors-"+UUID.randomUUID());assertTrue(project.mkdir());File a=new File(project,"First.txt"),b=new File(project,"Second.txt");String disk="saved 😀\r\n",draft="draft 😀\r\n";workspace.write(a,disk);workspace.write(b,"second\n");
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),activity.getString(R.string.ide_open_project),false));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),a.getName(),false));await(scenario,activity->ready(activity));
                scenario.onActivity(activity->{UiThemePreference.LIGHT.save(activity);UiThemePreference.applyTo(activity);});await(scenario,activity->ready(activity)&&!IdeEditorColors.systemDark(activity));
                scenario.onActivity(activity->{IdeCodeEditor editor=editor(activity.findViewById(android.R.id.content));editor.getText().replace(0,editor.length(),draft);editor.restoreSelection(1,4);});
                choose(scenario,context,key);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertEquals("",IdeEditorSettings.load(context).colorScheme);
                choose(scenario,context,key);scenario.recreate();await(scenario,activity->ready(activity));assertEquals("",IdeEditorSettings.load(context).colorScheme);
                choose(scenario,context,key);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,activity->colored(activity,key,0xffe8f0fa));
                scenario.onActivity(activity->{assertEquals(0xff172b4d,editor(activity.findViewById(android.R.id.content)).getColorScheme().getColor(EditorColorScheme.TEXT_NORMAL));assertEquals(1,editor(activity.findViewById(android.R.id.content)).getSelectionStart());assertEquals(4,editor(activity.findViewById(android.R.id.content)).getCursor().getRight());});
                screenshot(context,"light");write(new File(light,"editor.json"),palette("#dce6f2","#172b4d"));menu(scenario,context,R.string.ide_editor_colors_reload);await(scenario,activity->colored(activity,key,0xffdce6f2));
                write(new File(light,"editor.json"),"{");menu(scenario,context,R.string.ide_editor_colors_reload);await(scenario,activity->ready(activity)&&!editor(activity.findViewById(android.R.id.content)).isColorSchemeLoading()&&editor(activity.findViewById(android.R.id.content)).appliedColorScheme().isEmpty());assertEquals(key,IdeEditorSettings.load(context).colorScheme);
                scenario.onActivity(activity->assertEquals(IdeEditorColors.defaults(activity).getColor(EditorColorScheme.WHOLE_BACKGROUND),editor(activity.findViewById(android.R.id.content)).getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND)));
                write(new File(light,"editor.json"),palette("#dce6f2","#172b4d"));menu(scenario,context,R.string.ide_editor_colors_reload);await(scenario,activity->colored(activity,key,0xffdce6f2));
                scenario.onActivity(activity->{UiThemePreference.DARK.save(activity);UiThemePreference.applyTo(activity);});await(scenario,activity->colored(activity,key+"-dark",0xff172b4d));screenshot(context,"dark");
                await(scenario,activity->{View tree=activity.findViewById(R.id.ide_file_tree);if(tree!=null&&!tree.isShown())clickLabel(activity.findViewById(android.R.id.content),activity.getString(R.string.ide_files),false);return clickLabel(activity.findViewById(android.R.id.content),b.getName(),false);});await(scenario,activity->colored(activity,key+"-dark",0xff172b4d)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals("second\n"));
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),a.getPath(),false));await(scenario,activity->colored(activity,key+"-dark",0xff172b4d)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(draft));
                scenario.onActivity(activity->{assertEquals(draft,editor(activity.findViewById(android.R.id.content)).getText().toString());assertEquals(1,editor(activity.findViewById(android.R.id.content)).getSelectionStart());assertEquals(4,editor(activity.findViewById(android.R.id.content)).getCursor().getRight());});
                menu(scenario,context,R.string.ide_undo);await(scenario,activity->ready(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,activity->ready(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(draft));
                restoreAppearance(appearance,previousTheme);scenario.onActivity(UiThemePreference::applyTo);await(scenario,activity->ready(activity));
            }
            assertEquals(disk,new String(Files.readAllBytes(a.toPath()),StandardCharsets.UTF_8));assertEquals("second\n",new String(Files.readAllBytes(b.toPath()),StandardCharsets.UTF_8));
            JSONObject metrics=new JSONObject().put("project",project.getName()).put("scheme",key).put("staged_cancel_and_recreate",true).put("palette_applied",true).put("same_path_reload",true).put("invalid_fallback_and_repair",true).put("local_night_variant",true).put("tabs_draft_selection_undo",true).put("disk_unchanged",true).put("sync_ms",0).put("component_requests",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-editor-colors-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            restoreAppearance(appearance,previousTheme);SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);context.getSharedPreferences("termux_ide_recent_projects",0).edit().remove(project.getPath()).commit();
            for(File dir:new File[]{light,dark}){assertEquals(dir,dir.getCanonicalFile());for(String name:new String[]{"scheme.prop","scheme.json","editor.json"})assertTrue(new File(dir,name).delete());assertTrue(dir.delete());}if(!hadRoot)schemes.delete();
        }
    }
    private static void restoreAppearance(SharedPreferences preferences,String old){SharedPreferences.Editor edit=preferences.edit();if(old==null)edit.remove("ui_theme");else edit.putString("ui_theme",old);assertTrue(edit.commit());}
    private static void makeScheme(File dir,boolean dark,String bg,String fg)throws Exception{assertTrue(dir.mkdir());write(new File(dir,"scheme.prop"),"scheme.name=Probe scheme\nscheme.version=1\nscheme.isDark="+dark+"\nscheme.file=scheme.json\n");write(new File(dir,"scheme.json"),"{\"editor\":\"@editor.json\"}");write(new File(dir,"editor.json"),palette(bg,fg));}
    private static String palette(String bg,String fg){return "{\"bg\":\""+bg+"\",\"line.num.bg\":\""+bg+"\",\"text.normal\":\""+fg+"\",\"line.num\":\"#6c819c\",\"text.cursor\":\"#dc322f\"}";}
    private static void write(File file,String text)throws IOException{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static boolean ready(IdeActivity activity){IdeCodeEditor editor=editor(activity.findViewById(android.R.id.content));return editor!=null&&editor.isEditable();}
    private static boolean colored(IdeActivity activity,String key,int color){return ready(activity)&&editor(activity.findViewById(android.R.id.content)).appliedColorScheme().equals(key)&&editor(activity.findViewById(android.R.id.content)).getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND)==color;}
    private static void choose(ActivityScenario<IdeActivity> scenario,Context context,String key){menu(scenario,context,R.string.ide_editor_settings);onView(withId(R.id.ide_editor_color_scheme)).inRoot(isDialog()).perform(click());onData(equalTo("Probe scheme ("+key+")")).inRoot(isPlatformPopup()).perform(click());}
    private static void screenshot(Context context,String name)throws IOException{SystemClock.sleep(200);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-editor-colors-"+name+".png"))){assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output));}finally{bitmap.recycle();}}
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
        fail("Editor colors UI did not reach expected state");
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
