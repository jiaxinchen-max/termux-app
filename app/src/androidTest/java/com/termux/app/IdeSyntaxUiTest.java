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
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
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
public class IdeSyntaxUiTest {
    @Test(timeout=180000) public void customLanguagePaletteReloadFallbackSelectionAndUndo()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=new HashMap<>(prefs.getAll());
        String key="capture-"+UUID.randomUUID();File scheme=new File(IdeEditorColors.directory(context),key);assertTrue(scheme.mkdirs());
        String spec="{\"types\":[\"java\"],\"styles\":{\"variable.field\":{\"fg\":\"@field\",\"bg\":\"#ffeeaa\",\"bold\":true}}}";
        Files.write(new File(scheme,"scheme.prop").toPath(),"scheme.name=Capture test\nscheme.version=1\nscheme.file=scheme.json\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(scheme,"scheme.json").toPath(),"{\"definitions\":{\"field\":\"#a01234\"},\"editor\":{\"bg\":\"#ffffff\"},\"languages\":[\"@java.json\"]}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(scheme,"java.json").toPath(),spec.getBytes(StandardCharsets.UTF_8));
        prefs.edit().putBoolean("treeSitter",true).putString("colorScheme",key).putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-capture-palette-"+UUID.randomUUID());assertTrue(project.mkdir());
        File file=new File(project,"Paint.java");String disk="class Paint {\n int shade=1;\n void draw() {\n  this.shade++;\n }\n}\n";workspace.write(file,disk);String draft=disk.replace("shade=1","shade=9");long start=SystemClock.elapsedRealtime();
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project),false));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getName(),false));
                await(scenario,a->captureColor(a,key,0xffa01234,true));
                scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));ed.getText().replace(0,ed.length(),draft);ed.setSelectionRegion(1,2,1,7);});
                await(scenario,a->captureColor(a,key,0xffa01234,true));
                String changed=spec.replace("@field","#12a034").replace("true","false");Files.write(new File(scheme,"java.json").toPath(),changed.getBytes(StandardCharsets.UTF_8));
                scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).reloadColorScheme());await(scenario,a->captureColor(a,key,0xff12a034,false));
                scenario.recreate();await(scenario,a->captureColor(a,key,0xff12a034,false));
                scenario.onActivity(a->{IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));assertEquals(draft,ed.getText().toString());assertEquals(1,ed.getCursor().getLeftLine());assertEquals(7,ed.getCursor().getRightColumn());});
                Files.write(new File(scheme,"java.json").toPath(),spec.replace("@field","@missing").getBytes(StandardCharsets.UTF_8));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).reloadColorScheme());
                await(scenario,a->ready(a)&&!editor(a.findViewById(android.R.id.content)).isColorSchemeLoading()&&editor(a.findViewById(android.R.id.content)).appliedColorScheme().isEmpty());
                assertEquals(key,IdeEditorSettings.load(context).colorScheme);
                Files.write(new File(scheme,"java.json").toPath(),changed.getBytes(StandardCharsets.UTF_8));scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).reloadColorScheme());await(scenario,a->captureColor(a,key,0xff12a034,false));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->captureColor(a,key,0xff12a034,false)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
                screenshot(context);
            }
            assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            JSONObject result=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("real_capture_color_and_flags",true).put("same_path_reload",true).put("bad_palette_fallback_and_recovery",true)
                .put("draft_selection_recreation_single_undo",true).put("disk_unchanged",true).put("sync_ms",0);
            Files.write(new File(context.getCacheDir(),"ide-syntax-palette-ui-metrics.json").toPath(),result.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{
            SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            workspace.deleteProject(project);context.getSharedPreferences("termux_ide_recent_projects",0).edit().remove(project.getPath()).commit();
            for(File f:Objects.requireNonNull(scheme.listFiles()))assertTrue(f.delete());assertTrue(scheme.delete());
        }
    }
    private static boolean captureColor(IdeActivity a,String key,int color,boolean bold){
        if(!nativeReady(a))return false;IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));if(!key.equals(ed.appliedColorScheme())||ed.getStyles()==null)return false;
        String text=ed.getText().toString();int index=text.indexOf("shade=");if(index<0)return false;
        io.github.rosemoe.sora.text.CharPosition pos=ed.getText().getIndexer().getCharPosition(index);long style=0;
        for(io.github.rosemoe.sora.lang.styling.Span s:ed.getStyles().spans.read().getSpansOnLine(pos.line)){if(s.getColumn()>pos.column)break;style=s.getStyle();}
        int role=io.github.rosemoe.sora.lang.styling.TextStyle.getForegroundColorId(style);
        return role>=1024&&ed.getColorScheme().getColor(role)==color&&io.github.rosemoe.sora.lang.styling.TextStyle.isBold(style)==bold;
    }
    @Test(timeout=180000) public void realSyntaxSettingDraftUndoTabsAndRecreation() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context); IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        Map<String,?> previous=new HashMap<>(prefs.getAll());
        prefs.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false)
            .putBoolean("automaticJavaSignature",false).putBoolean("treeSitter",false).putBoolean("stickyScroll",true).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-native-syntax-"+UUID.randomUUID());assertTrue(project.mkdir());
        File a=new File(project,"Demo.java"),b=new File(project,"data.json");
        String disk="// 😀 fake {\r\nclass Demo {\r\n  int shade = 7;\r\n  void paint() {\r\n    shade++;\r\n  }\r\n}\r\n";
        String draft=disk.replace("int shade = 7;","int shade = 9; // draft");
        workspace.write(a,disk);workspace.write(b,"{\n  \"x\": true\n}\n");
        long start=SystemClock.elapsedRealtime();
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),activity.getString(R.string.ide_open_project),false));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),a.getName(),false));
                await(scenario,IdeSyntaxUiTest::ready);
                settingsToggle(scenario,context,R.string.ide_editor_treesitter);
                onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
                assertFalse(IdeEditorSettings.load(context).treeSitter);
                settingsToggle(scenario,context,R.string.ide_editor_treesitter);
                onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
                await(scenario,IdeSyntaxUiTest::nativeReady);
                scenario.onActivity(activity->{IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));
                    assertEquals("com.termux.ui.ide.IdeCompletionLanguage",ed.getEditorLanguage().getClass().getName());
                    assertTrue(ed.getProps().stickyScroll);
                    assertEquals(io.github.rosemoe.sora.widget.schemes.EditorColorScheme.IDENTIFIER_NAME,
                        com.termux.ui.ide.IdeSyntaxPluginDeviceTest.role(ed.getStyles(),disk,disk.indexOf("Demo {")));
                    ed.getText().replace(0,ed.length(),draft);ed.setSelectionRegion(2,2,2,8);
                    assertTrue(ed.getStyles().blocks.isEmpty());
                });
                await(scenario,activity->nativeReady(activity)&&regions(activity)>0);
                settingsToggle(scenario,context,R.string.ide_editor_treesitter);
                onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
                await(scenario,activity->ready(activity)&&editor(activity.findViewById(android.R.id.content)).getSyntaxEngine().equals("lexical"));
                scenario.onActivity(activity->{IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));assertEquals(draft,ed.getText().toString());assertEquals(2,ed.getCursor().getLeftLine());assertEquals(8,ed.getCursor().getRightColumn());});
                settingsToggle(scenario,context,R.string.ide_editor_treesitter);
                onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
                await(scenario,IdeSyntaxUiTest::nativeReady);
                scenario.recreate();await(scenario,IdeSyntaxUiTest::nativeReady);
                scenario.onActivity(activity->{IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));assertEquals(draft,ed.getText().toString());assertEquals(2,ed.getCursor().getLeftLine());assertEquals(8,ed.getCursor().getRightColumn());});
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),b.getName(),false));
                await(scenario,activity->nativeReady(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().contains("true"));
                await(scenario,activity->clickLabel(activity.findViewById(android.R.id.content),a.getPath(),false));
                await(scenario,activity->nativeReady(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_undo);await(scenario,activity->nativeReady(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,activity->nativeReady(activity)&&editor(activity.findViewById(android.R.id.content)).getText().toString().equals(draft));
                screenshot(context);
            }
            assertEquals(disk,new String(Files.readAllBytes(a.toPath()),StandardCharsets.UTF_8));
            JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("project",project.getName())
                .put("real_settings_cancel_and_apply",true).put("native_capture_in_editor",true).put("completion_language_preserved",true)
                .put("draft_selection_undo_tabs_recreation",true).put("stale_blocks_cleared",true).put("disk_unchanged",true).put("sync_ms",0);
            Files.write(new File(context.getCacheDir(),"ide-syntax-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally {
            SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);}restore.commit();IdePreference.setEnabled(context,enabled);
            workspace.deleteProject(project);context.getSharedPreferences("termux_ide_recent_projects",0).edit().remove(project.getPath()).commit();
        }
    }
    private static boolean nativeReady(IdeActivity a){IdeCodeEditor ed=editor(a.findViewById(android.R.id.content));return ready(a)&&ed.getSyntaxEngine().equals("tree-sitter");}
    private static boolean ready(IdeActivity activity){IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));return ed!=null&&ed.isEditable();}
    private static int regions(IdeActivity activity){IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));return ed==null||ed.getStyles()==null||ed.getStyles().blocksByStart==null?-1:ed.getStyles().blocksByStart.size();}
    private static int stuck(IdeActivity activity){
        if(!ready(activity))return -1;
        try {java.lang.reflect.Method method=io.github.rosemoe.sora.widget.EditorRenderer.class.getDeclaredMethod("getStuckCodeBlocks");method.setAccessible(true);List<?> blocks=(List<?>)method.invoke(editor(activity.findViewById(android.R.id.content)).getRenderer());return blocks==null?0:blocks.size();}
        catch(Exception error){throw new AssertionError(error);}
    }
    private static void scroll(ActivityScenario<IdeActivity> scenario){scenario.onActivity(activity->{IdeCodeEditor ed=editor(activity.findViewById(android.R.id.content));ed.restoreScroll(20*ed.getRowHeight());});}
    private static void settingsToggle(ActivityScenario<IdeActivity> scenario,Context context,int label){menu(scenario,context,R.string.ide_editor_settings);onView(withText(context.getString(label))).inRoot(isDialog()).perform(scrollTo(),click());}
    private static void screenshot(Context context)throws IOException{SystemClock.sleep(200);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-syntax-preview.png"))){assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output));}finally{bitmap.recycle();}}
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
