package com.termux.ui.ide;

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
import com.termux.ui.activity.IdeWorkspaceActivity;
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
public class IdeCompletionApiUiTest {
 @Test(timeout=240000) public void actualPlatformSymbolsUseIndependentTypeApiColorsAndOneUndo() throws Exception {
  Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
  SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);Map<String,?> previous=preferences.getAll();
  boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
  IdeJobStore jobs=new IdeJobStore(context);Properties jobBefore=jobs.read();assertFalse(IdeJobStore.active(jobBefore));
  File project=new File(context.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();
  JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
  String name="CompletionApiProbe"+UUID.randomUUID().toString().replace("-","");
  File file=new File(project,"app/src/main/java/"+name+".java");assertFalse(file.exists());
  assertNotNull(new IdeModuleContexts(model).forFile(file));
  String disk="class "+name+" {\n void run(android.view.View view) {\n  view.setTail;\n }\n}\n";
  File schemes=IdeEditorColors.directory(context);boolean hadSchemes=schemes.exists();assertTrue(schemes.isDirectory()||schemes.mkdirs());
  String key="ui-completion-api-"+UUID.randomUUID();File scheme=new File(schemes,key);assertTrue(scheme.mkdir());
  JSONObject metrics=new JSONObject();long started=SystemClock.elapsedRealtime();
  try {
   write(new File(scheme,"scheme.prop"),"scheme.name=Completion API probe\nscheme.version=1\nscheme.isDark=false\nscheme.file=scheme.json\n");
   write(new File(scheme,"scheme.json"),"{\"editor\":\"@editor.json\"}");
   write(new File(scheme,"editor.json"),"{\"completion.window.text.label\":\"#123456\",\"completion.window.text.detail\":\"#654321\",\"completion.window.text.type\":\"#d06020\",\"completion.window.text.api\":\"#208040\"}");
   IdeEditorSettings settings=IdeEditorSettings.load(context);settings.colorScheme=key;settings.treeSitter=false;
   settings.automaticJavaDiagnostics=false;settings.automaticJavaCompletion=true;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(context);
   write(file,disk);
   try(ActivityScenario<IdeActivity> scenario=openWorkspace(context,project)) {
    for(String folder:new String[]{"app","src","main","java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));
    open(scenario,file,disk);
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));assertEquals(key,e.appliedColorScheme());e.requestFocus();e.setSelection(disk.indexOf("Tail"));
      io.github.rosemoe.sora.text.CharPosition at=e.getCursor().left();e.getText().insert(at.line,at.column,"F");});
    long deadline=SystemClock.elapsedRealtime()+120000;AtomicBoolean showing=new AtomicBoolean();
    while(SystemClock.elapsedRealtime()<deadline){scenario.onActivity(a->showing.set(editor(a.findViewById(android.R.id.content)).isCompletionShowing()));if(showing.get())break;SystemClock.sleep(100);}
    if(!showing.get()){scenario.onActivity(a->System.out.println("Completion API status="+((TextView)a.findViewById(R.id.ide_java_completion_status)).getText()));fail("Actual platform completion popup missing");}
    metrics.put("popup_ms",SystemClock.elapsedRealtime()-started);
    onView(isAssignableFrom(ListView.class)).inRoot(isPlatformPopup()).check((view,error)->{
      if(error!=null)throw error;ListView list=(ListView)view;ListAdapter adapter=list.getAdapter();
      int foreground=-1,intFocusable=-1,boolFocusable=-1;
      for(int i=0;i<adapter.getCount();i++){
       IdeCompletionItem item=(IdeCompletionItem)adapter.getItem(i);String label=item.label.toString(),detail=item.desc.toString();
       if(label.equals("setForeground"))foreground=i;
       if(label.equals("setFocusable")&&detail.contains("(int)"))intFocusable=i;
       if(label.equals("setFocusable")&&detail.contains("(boolean)"))boolFocusable=i;
      }
      assertTrue("setForeground missing",foreground>=0);assertTrue("setFocusable(int) missing",intFocusable>=0);assertTrue("setFocusable(boolean) missing",boolFocusable>=0);
      IdeCompletionItem fg=(IdeCompletionItem)adapter.getItem(foreground),integer=(IdeCompletionItem)adapter.getItem(intFocusable),bool=(IdeCompletionItem)adapter.getItem(boolFocusable);
      assertEquals("METHOD",fg.type);assertNotNull(fg.api);assertEquals(23,fg.api.since);assertNotNull(integer.api);assertEquals(26,integer.api.since);assertNull(bool.api);
      View row=adapter.getView(foreground,null,list);TextView api=row.findViewById(R.id.ide_completion_api),type=row.findViewById(R.id.ide_completion_type);
      assertEquals(context.getString(R.string.ide_completion_api_since,23),api.getText().toString());assertEquals(0xff208040,api.getCurrentTextColor());assertEquals(0xffd06020,type.getCurrentTextColor());
      assertEquals(0xff123456,((TextView)row.findViewById(io.github.rosemoe.sora.R.id.result_item_label)).getCurrentTextColor());
      assertEquals(0xff654321,((TextView)row.findViewById(io.github.rosemoe.sora.R.id.result_item_desc)).getCurrentTextColor());
      row=adapter.getView(intFocusable,row,list);assertTrue(((TextView)row.findViewById(R.id.ide_completion_api)).getText().toString().contains("26"));
      row=adapter.getView(boolFocusable,row,list);assertEquals(View.GONE,row.findViewById(R.id.ide_completion_api).getVisibility());assertEquals("",((TextView)row.findViewById(R.id.ide_completion_api)).getText().toString());
    });
    android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);
    try(OutputStream out=new FileOutputStream(new File(context.getCacheDir(),"ide-completion-api-popup.png"))){assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));}finally{bitmap.recycle();}
    onData(new TypeSafeMatcher<Object>(){
      @Override public boolean matchesSafely(Object value){return value instanceof io.github.rosemoe.sora.lang.completion.CompletionItem&&"setForeground".contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)value).label);}
      @Override public void describeTo(Description d){d.appendText("actual setForeground platform symbol");}
    }).inRoot(isPlatformPopup()).perform(click());
    String completed=disk.replace("setTail","setForeground(arg1)"),draft=disk.replace("setTail","setFTail");
    await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(completed));
    scenario.onActivity(a->{
     IdeCodeEditor e=editor(a.findViewById(android.R.id.content));int parameter=completed.indexOf("arg1");
     assertEquals(parameter,e.getSelectionStart());assertEquals(parameter+4,e.getCursor().getRight());
    });
    assertEquals(disk,read(file));menu(scenario,context,R.string.ide_undo);
    await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
    assertEquals(disk,read(file));
   }
   assertEquals(jobBefore,jobs.read());
   metrics.put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("real_android34_api_database",true).put("selected_android_jar_symbols",true)
     .put("foreground_api23_focusable_int_api26_boolean_no_extra_metadata",true).put("four_independent_text_colors",true).put("recycled_row_clears_api",true)
     .put("actual_popup_selection_and_single_undo",true).put("disk_unchanged",true).put("new_syncs",0).put("project",project.getName()).put("synced_at",model.getLong("syncedAt"));
   write(new File(context.getCacheDir(),"ide-completion-api-metrics.json"),metrics.toString(2));
  } finally {
   SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> entry:previous.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());IdePreference.setEnabled(context,enabled);
   if(file.exists())assertTrue(file.delete());for(String n:new String[]{"scheme.prop","scheme.json","editor.json"})new File(scheme,n).delete();assertTrue(scheme.delete());if(!hadSchemes)schemes.delete();
  }
 }
 @Test(timeout=90000) public void nativePopupInsertsNamedArgumentsAndTabMovesBetweenThem() throws Exception {
  Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
  boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
  File project=new File(context.getFilesDir(),"home/projects/IDE-Qt6-Verify").getCanonicalFile();
  File file=new File(project,"CompletionCallProbe"+UUID.randomUUID().toString().replace("-","")+".cpp");
  String disk="struct Probe { void resize(int width, int height); };\nvoid edit(Probe probe) { probe.reTail; }\n";
  try {
   assertTrue(project.isDirectory());write(file,disk);
   try(ActivityScenario<IdeActivity> scenario=openWorkspace(context,project)) {
    open(scenario,file,disk);
    scenario.onActivity(a->{
     IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.requestFocus();e.setSelection(disk.indexOf("Tail"));
     e.commitText("si",false);
    });
    await(scenario,a->editor(a.findViewById(android.R.id.content)).isCompletionShowing());
    onData(new TypeSafeMatcher<Object>(){
     @Override public boolean matchesSafely(Object value){
      return value instanceof IdeCompletionItem && "resize".contentEquals(((IdeCompletionItem)value).label);
     }
     @Override public void describeTo(Description d){d.appendText("native resize completion");}
    }).inRoot(isPlatformPopup()).perform(click());
    String completed=disk.replace("reTail","resize(width, height)");
    await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(completed));
    scenario.onActivity(a->{
     IdeCodeEditor e=editor(a.findViewById(android.R.id.content));int first=completed.lastIndexOf("width");
     assertEquals(first,e.getSelectionStart());assertEquals(first+5,e.getCursor().getRight());
     e.commitText("320",false);
     int tab=android.view.KeyEvent.KEYCODE_TAB;
     e.onKeyDown(tab,new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,tab));
     int second=completed.lastIndexOf("height")-2;
     assertEquals(second,e.getSelectionStart());assertEquals(second+6,e.getCursor().getRight());
     e.commitText("240",false);
     assertEquals(disk.replace("reTail","resize(320, 240)"),e.getText().toString());
    });
    assertEquals(disk,read(file));
   }
  } finally {
   IdePreference.setEnabled(context,enabled);
   if(file.exists())assertTrue(file.delete());
  }
 }
 private static void write(File file,String text)throws IOException{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static ActivityScenario<IdeActivity> openWorkspace(Context context, File project) {
        return ActivityScenario.launch(new Intent(context, IdeWorkspaceActivity.class)
            .putExtra("ide.workspace.project", project.getName()));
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
        fail("Completion API UI did not reach expected state");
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
