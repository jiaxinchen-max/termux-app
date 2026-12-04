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
public class IdeFontResourcesUiTest {
 @Test(timeout=240000) public void realModelMergeFontPickerNativePreviewHistoryAndEditorUndo()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();
  boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> old=prefs.getAll();
  IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());
  String id="font_probe_"+UUID.randomUUID().toString().replace("-","");File res=new File(project,"app/src/main/res"),folder=new File(res,"font"),layoutFolder=new File(res,"layout");boolean hadFont=folder.exists(),hadLayout=layoutFolder.exists();assertTrue(folder.isDirectory()||folder.mkdirs());assertTrue(layoutFolder.isDirectory()||layoutFolder.mkdirs());
  File font=new File(folder,id+".ttf"),family=new File(folder,id+"_family.xml"),layout=new File(layoutFolder,id+".xml");assertFalse(font.exists());assertFalse(family.exists());assertFalse(layout.exists());
  String familyXml="<font-family xmlns:android='http://schemas.android.com/apk/res/android'><font android:font='@font/"+id+"' android:fontWeight='400' android:fontStyle='normal'/></font-family>";
  String disk="<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='240dp' android:layout_height='80dp' android:text='WiMi 012345' android:textSize='24sp' android:fontFamily='serif'/>";
  long start=SystemClock.elapsedRealtime();JSONObject metrics=new JSONObject();
  try {
   try(InputStream in=test.getAssets().open("layout-fonts/Abel-Regular.ttf")){Files.copy(in,font.toPath());}Files.write(family.toPath(),familyXml.getBytes(StandardCharsets.UTF_8));Files.write(layout.toPath(),disk.getBytes(StandardCharsets.UTF_8));
   IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(disk,disk));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);
   JSONObject files=com.termux.ui.ide.IdeFontResourceSnapshotBridge.snapshot(project,layout);
   org.json.JSONArray groups=new org.json.JSONArray().put(new JSONObject().put("name","main_font_probe").put("roots",new org.json.JSONArray().put(files)));
   JSONObject merged=new IdeNativeLanguageClient().mergeResources(app,receipt,groups).getJSONObject("files");
   assertArrayEquals(Files.readAllBytes(font.toPath()),Base64.getDecoder().decode(merged.getJSONObject("font/"+font.getName()).getString("base64")));assertEquals(familyXml,merged.getString("font/"+family.getName()));
   android.graphics.Typeface expected=new android.graphics.Typeface.Builder(font).build();assertNotNull(expected);AtomicReference<String> after=new AtomicReference<>();
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);for(String path:new String[]{"app","src","main","res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),path,false));open(scenario,layout,disk);
    menu(scenario,app,R.string.ide_layout_designer);onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());
    onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:fontFamily"));
    onView(withText(app.getString(R.string.ide_designer_choose_value))).inRoot(isDialog()).perform(click());onData(equalTo("@font/"+id+"_family")).inRoot(isDialog()).perform(click());
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());scenario.recreate();SystemClock.sleep(300);
    onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());
    AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.elapsedRealtime()+90000;
    while(SystemClock.elapsedRealtime()<deadline&&!ready.get()){
     onView(withTagValue(equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView text=sample(view);if(text==null)return;android.graphics.Paint paint=new android.graphics.Paint(text.getPaint());paint.setTypeface(expected);assertEquals(paint.measureText("WiMi 012345"),text.getPaint().measureText("WiMi 012345"),0.001f);ready.set(true);});
     if(!ready.get())SystemClock.sleep(100);
    }assertTrue("System font preview did not render",ready.get());onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("@font/"+id+"_family")){after.set(text);return true;}return false;});assertEquals(disk,read(layout));
    menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
    menu(scenario,app,R.string.ide_save);await(scenario,a->{try{return after.get().equals(read(layout));}catch(IOException error){return false;}});assertEquals(familyXml,read(family));assertEquals(before,jobs.read());
   }
   metrics.put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("real_existing_gradle_model",true).put("source_set_count",1).put("native_jvm_merge_keeps_font_bytes",true).put("font_picker_family_resource",true).put("native_font_preview",true).put("history_recreate_apply_single_undo_redo_save",true).put("new_syncs",0).put("synced_at",model.getLong("syncedAt"));
   Files.write(new File(app.getCacheDir(),"ide-fonts-ui-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
  } finally {
   for(File file:new File[]{layout,family,font})Files.deleteIfExists(file.toPath());if(!hadFont)folder.delete();if(!hadLayout)layoutFolder.delete();
   SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> entry:old.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());IdePreference.setEnabled(app,enabled);
  }
 }
 private static TextView sample(View v){if(v instanceof TextView&&"WiMi 012345".contentEquals(((TextView)v).getText()))return(TextView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){TextView t=sample(((ViewGroup)v).getChildAt(i));if(t!=null)return t;}return null;}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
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
