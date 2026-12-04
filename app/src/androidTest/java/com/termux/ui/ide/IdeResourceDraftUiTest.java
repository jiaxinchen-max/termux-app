package com.termux.ui.ide;

import android.content.*;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static org.hamcrest.Matchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourceDraftUiTest {
 @Test(timeout=300000) public void unsavedValuesIncludeAndDrawingReachEditableAndNativePreviewsWithoutSaving()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  try{for(boolean merged:new boolean[]{false,true}){
   File project=workspace.project("ui-resource-draft-"+UUID.randomUUID()),res=new File(project,"res"),other=merged?new File(project,"library/res"):res,layout=new File(res,"layout/main.xml"),values=new File(other,"values/data.xml"),include=new File(other,"layout/header.xml"),drawing=new File(res,"drawable/background.xml"),clean=new File(other,"values/clean.xml");String ns=" xmlns:a='http://schemas.android.com/apk/res/android'",xml="<LinearLayout"+ns+" a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical' a:background='@drawable/background'><include layout='@layout/header'/></LinearLayout>",diskValues="<resources><string name='title'>Disk title</string><string name='hint'>Disk hint</string><color name='tone'>#ffcc0000</color></resources>",draftValues="<resources><string name='title'>Draft title</string><string name='hint'>\\@string/title</string><color name='tone'>#ff336699</color></resources>",diskInclude="<TextView"+ns+" a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='Disk include'/>",draftInclude="<TextView"+ns+" a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='@string/title' a:hint='@string/hint' a:textColor='@color/tone'/>",diskDrawing="<shape xmlns:android='http://schemas.android.com/apk/res/android'><solid android:color='#ffcc0000'/></shape>",draftDrawing="<shape xmlns:android='http://schemas.android.com/apk/res/android'><solid android:color='@color/frameTone'/></shape>";
   workspace.write(clean,"<resources><color name='frameTone'>#ff227744</color></resources>");workspace.write(layout,xml);workspace.write(values,diskValues);workspace.write(include,diskInclude);workspace.write(drawing,diskDrawing);
   if(merged){workspace.write(new File(project,"settings.gradle"),"include ':app'\n");JSONArray roots=new JSONArray().put(res.getCanonicalPath()).put(other.getCanonicalPath());JSONObject module=new JSONObject().put("type","Android").put("variant","debug").put("metadata",new JSONObject().put("projectPath",":app").put("projectDir",project.getCanonicalPath())).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("name","main").put("resDirectories",roots)));new IdeProjectModelStore(app.getFilesDir()).write(project,new JSONObject().put("project",project.getCanonicalPath()).put("configurationFingerprint",IdeModelFingerprint.capture(project)).put("toolchainIdentity",new IdeToolchain(app).identity()).put("syncedAt",1234).put("modules",new JSONArray().put(module)));}
   try{
    try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
     openProject(scenario,project);openPath(scenario,clean,readQuiet(clean));openPath(scenario,values,diskValues);replace(scenario,draftValues);openPath(scenario,include,diskInclude);replace(scenario,draftInclude);openPath(scenario,drawing,diskDrawing);replace(scenario,draftDrawing);openPath(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitEditable();assertDisk(values,diskValues,include,diskInclude,drawing,diskDrawing);scenario.recreate();awaitEditable();workspace.write(clean,"<resources><color name='frameTone'>#ff117755</color></resources>");awaitPreview(false,0xff117755);onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());awaitPreview(true,0xff117755);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertDisk(values,diskValues,include,diskInclude,drawing,diskDrawing);
     openPath(scenario,values,draftValues);menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(diskValues));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(draftValues));menu(scenario,app,R.string.ide_save);await(scenario,a->readQuiet(values).equals(draftValues));assertEquals(draftInclude,readQuiet(include));assertEquals(draftDrawing,readQuiet(drawing));assertEquals(xml,readQuiet(layout));
    }
   }finally{deleteModel(app,project);workspace.deleteProject(project);}
  }
  assertEquals(before,jobs.read());Files.write(new File(app.getCacheDir(),"ide-resource-draft-ui.json").toPath(),new JSONObject().put("status","passed").put("single_root_without_model",true).put("two_same_priority_roots_original_agp_merge",true).put("values_include_drawable_unsaved_editor_tabs",true).put("editable_and_native_text_hint_color_background_match",true).put("clean_open_resource_keeps_disk_observer_refresh",true).put("recreate_keeps_drafts_and_no_implicit_save",true).put("resource_undo_redo_then_existing_explicit_save_all_drafts",true).put("new_syncs",0).put("new_gradle_builds",0).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
 }
 private static void openPath(ActivityScenario<IdeActivity> scenario,File file,String expected){AtomicReference<Throwable> error=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Method m=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);m.setAccessible(true);m.invoke(a,file,null,null);}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(expected));}
 private static void replace(ActivityScenario<IdeActivity> scenario,String text){scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),text);});}
 private static void awaitEditable(){awaitPreview(false,0xff227744);}

 private static void awaitPreview(boolean nativeView,int expectedBackground){long end=android.os.SystemClock.uptimeMillis()+60000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};androidx.test.espresso.ViewInteraction target=nativeView?onView(withTagValue(equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog()):onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog());target.check((view,error)->{if(error!=null)throw error;View root=view;while(root instanceof FrameLayout&&((FrameLayout)root).getChildCount()==1)root=((FrameLayout)root).getChildAt(0);if(root instanceof LinearLayout&&((LinearLayout)root).getChildCount()==1&&((LinearLayout)root).getChildAt(0) instanceof TextView){TextView text=(TextView)((LinearLayout)root).getChildAt(0);int background=background(root);last.set(text.getText()+" / "+text.getHint()+" / "+Integer.toHexString(text.getCurrentTextColor())+" / "+Integer.toHexString(background));ready[0]="Draft title".contentEquals(text.getText())&&"@string/title".contentEquals(text.getHint())&&text.getCurrentTextColor()==0xff336699&&background==expectedBackground;}else if(root instanceof TextView)last.set(((TextView)root).getText().toString());});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError((nativeView?"Native":"Editable")+" draft resource preview missing: "+last.get());}
 private static int background(View root){Drawable d=root.getBackground();if(d==null||d.getConstantState()==null)return 0;d=d.getConstantState().newDrawable();Bitmap b=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888);d.setBounds(0,0,8,8);d.draw(new Canvas(b));int pixel=b.getPixel(4,4);b.recycle();return pixel;}
 private static String readQuiet(File f){try{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}catch(IOException e){return "";}}
 private static void assertDisk(File values,String v,File include,String i,File drawing,String d){assertEquals(v,readQuiet(values));assertEquals(i,readQuiet(include));assertEquals(d,readQuiet(drawing));}
 private static void deleteModel(Context app,File project)throws Exception{StringBuilder key=new StringBuilder();for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",b&255));for(String suffix:new String[]{".json",".json.bak",".json.new"})Files.deleteIfExists(new File(app.getFilesDir(),"ide-project-models/"+key+suffix).toPath());}
}
