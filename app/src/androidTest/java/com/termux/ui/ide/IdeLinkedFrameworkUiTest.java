package com.termux.ui.ide;

import android.content.*;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.R;
import com.termux.ui.platform.IdePreference;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeLinkedFrameworkUiTest {
 @Test(timeout=300000) public void frameworkResourcesReachEditablePreviewRecreationAndObserverReload()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-linked-"+UUID.randomUUID()),layout=new File(project,"app/src/main/res/layout/main.xml"),data=new File(project,"app/src/main/res/values/data.xml");String xml="<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='@string/title' a:gravity='center|bottom'/><Spinner a:layout_width='wrap_content' a:layout_height='wrap_content' a:entries='@array/menu'/></LinearLayout>";workspace.write(layout,xml);workspace.write(data,IdeLinkedFrameworkDeviceTest.values());
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));Context profile=app.createConfigurationContext(IdeLayoutConfigurations.profile(app));String ok=profile.getString(android.R.string.ok),cancel=profile.getString(android.R.string.cancel);
  try {
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);openPath(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitPreview(ok,ok,cancel);assertLinked(scenario);scenario.recreate();awaitPreview(ok,ok,cancel);workspace.write(data,IdeLinkedFrameworkDeviceTest.values().replace("name='title'>@android:string/ok","name='title'>@android:string/cancel"));awaitPreview(cancel,ok,cancel);assertLinked(scenario);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());}
   assertEquals(before,jobs.read());assertEquals(xml,new String(Files.readAllBytes(layout.toPath()),java.nio.charset.StandardCharsets.UTF_8));Files.write(new File(app.getCacheDir(),"ide-linked-framework-ui.json").toPath(),new JSONObject().put("status","passed").put("actual_framework_table_in_designer_pending_snapshot",true).put("framework_scalar_and_nested_array_in_native_widgets",true).put("recreation_and_observer_reload",true).put("author_references_preserved",true).put("new_gradle_jobs",0).toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void openPath(ActivityScenario<IdeActivity> scenario,File file,String text){AtomicReference<Throwable> error=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Method m=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);m.setAccessible(true);m.invoke(a,file,null,null);}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&text.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));}
 private static void assertLinked(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("layoutDesigner");f.setAccessible(true);Object designer=f.get(a);f=IdeLayoutDesigner.class.getDeclaredField("pending");f.setAccessible(true);IdeLayoutDesigner.Pending pending=(IdeLayoutDesigner.Pending)f.get(designer);assertTrue(pending.resources.styles.originalValues instanceof ResourcePlugin.LinkedSnapshot);assertEquals(0x010100af,((ResourcePlugin.LinkedSnapshot)pending.resources.styles.originalValues).resourceId("@android:attr/gravity"));}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 private static void awaitPreview(String title,String ok,String cancel){long end=android.os.SystemClock.uptimeMillis()+120000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View root=view;while(root instanceof FrameLayout&&((FrameLayout)root).getChildCount()==1)root=((FrameLayout)root).getChildAt(0);if(root instanceof LinearLayout&&((LinearLayout)root).getChildCount()==2&&((LinearLayout)root).getChildAt(0) instanceof TextView&&((LinearLayout)root).getChildAt(1) instanceof Spinner)try{TextView text=(TextView)((LinearLayout)root).getChildAt(0);Spinner spinner=(Spinner)((LinearLayout)root).getChildAt(1);assertEquals(title,text.getText().toString());assertEquals(Gravity.CENTER|Gravity.BOTTOM,text.getGravity());assertNotNull(spinner.getAdapter());assertEquals(2,spinner.getAdapter().getCount());assertEquals(ok,spinner.getAdapter().getItem(0));assertEquals(cancel,spinner.getAdapter().getItem(1));ready[0]=true;}catch(AssertionError pending){last.set(pending.getMessage());}else{TextView status=view.getRootView().findViewById(R.id.ide_designer_status);if(status!=null)last.set(status.getText().toString());}});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Framework preview missing: "+last.get());}
}
