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
import com.termux.ide.plugin.api.LayoutArchivePlugin;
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
public class IdeNativeLayoutParamsUiTest {
 @Test(timeout=300000) public void designerRetainsParentParametersAndEditedGridSpanAcrossRecreationAndReload()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-native-params-"+UUID.randomUUID()),source=new File(project,"app/src/main"),layout=new File(source,"res/layout/main.xml"),data=new File(source,"res/values/data.xml");IdeNativeLayoutParamsDeviceTest.fixture(source);IdeNativeThemeDeviceTest.write(new File(source,"AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.native.install'><application android:theme='@style/AppTheme'/></manifest>");
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);openPath(scenario,layout,IdeNativeLayoutParamsDeviceTest.layout());menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitParameters(120,2);assertNative(scenario);scenario.recreate();awaitParameters(120,2);workspace.write(data,IdeNativeLayoutParamsDeviceTest.values().replace("120dp","140dp"));awaitParameters(140,2);editGridSpan(scenario);awaitParameters(140,1);scenario.recreate();awaitParameters(140,1);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());}
   assertEquals(before,jobs.read());assertEquals(IdeNativeLayoutParamsDeviceTest.layout(),new String(Files.readAllBytes(layout.toPath()),java.nio.charset.StandardCharsets.UTF_8));IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-native-params-ui.json"),new JSONObject().put("status","passed").put("native_parent_owned_layout_parameters",true).put("grid_span_weights_and_contextual_attribute_hint",true).put("resource_observer_changes_parent_dimension",true).put("unsaved_grid_span_recompiles_actual_binary_attributes",true).put("recreation_preserves_span_draft",true).put("new_gradle_jobs",0).put("author_xml_unchanged",true).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void openPath(ActivityScenario<IdeActivity> scenario,File file,String text){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Method m=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);m.setAccessible(true);m.invoke(a,file,null,null);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&text.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));}
 private static void assertNative(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("layoutDesigner");f.setAccessible(true);Object designer=f.get(a);f=IdeLayoutDesigner.class.getDeclaredField("pending");f.setAccessible(true);IdeLayoutDesigner.Pending pending=(IdeLayoutDesigner.Pending)f.get(designer);assertNotNull(pending.images);assertTrue(pending.images.images instanceof LayoutArchivePlugin.LayoutParameters);assertTrue(pending.imagePreviewPrepared);assertEquals("@style/AppTheme",pending.previewTheme);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 private static void editGridSpan(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("layoutDesigner");f.setAccessible(true);Object designer=f.get(a);f=IdeLayoutDesigner.class.getDeclaredField("model");f.setAccessible(true);IdeLayoutDocument model=(IdeLayoutDocument)f.get(designer);assertTrue(model.suggestedAttributes("2/0").contains("android:layout_columnSpan"));model.setAttribute("2/0","android:layout_columnSpan","1");java.lang.reflect.Method refresh=IdeLayoutDesigner.class.getDeclaredMethod("refresh");refresh.setAccessible(true);refresh.invoke(designer);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 private static void awaitParameters(int width,int span){long end=android.os.SystemClock.uptimeMillis()+120000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View root=view;while(root instanceof FrameLayout&&((FrameLayout)root).getChildCount()==1)root=((FrameLayout)root).getChildAt(0);if(root instanceof LinearLayout&&((LinearLayout)root).getChildCount()==6&&((LinearLayout)root).getChildAt(0) instanceof LinearLayout&&((LinearLayout)root).getChildAt(2) instanceof GridLayout)try{LinearLayout tree=(LinearLayout)root;TextView child=(TextView)((LinearLayout)tree.getChildAt(0)).getChildAt(0);assertEquals(Math.round(width*child.getResources().getDisplayMetrics().density),child.getLayoutParams().width);assertEquals(IdeNativeThemeDeviceTest.LOCAL,child.getCurrentTextColor());GridLayout grid=(GridLayout)tree.getChildAt(2);GridLayout.LayoutParams params=(GridLayout.LayoutParams)grid.getChildAt(0).getLayoutParams();assertEquals(GridLayout.spec(0,2,GridLayout.FILL,1f),params.rowSpec);assertEquals(GridLayout.spec(1,span,GridLayout.FILL,1.5f),params.columnSpec);assertEquals(LayoutArchivePlugin.PACKAGE,child.getContext().getPackageName());ready[0]=true;}catch(AssertionError pending){last.set(pending.getMessage());}else{TextView status=view.getRootView().findViewById(R.id.ide_designer_status);if(status!=null)last.set(status.getText().toString());}});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Native parent params missing: "+last.get());}
}
