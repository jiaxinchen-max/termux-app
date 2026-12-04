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
public class IdeNativeThemeUiTest {
 @Test(timeout=180000) public void automaticActivityThemeFollowsSelectedLayoutAliases() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  File project = workspace.project("ui-layout-owner-alias-" + UUID.randomUUID());
  File source = new File(project, "app/src/main");
  File layout = new File(source, "res/layout/main.xml");
  String attrs = " xmlns:android='http://schemas.android.com/apk/res/android'"
      + " android:layout_width='match_parent' android:layout_height='wrap_content'";
  String text = "<TextView" + attrs + " android:text='ALIAS_DESIGNER' android:textColor='?android:attr/colorAccent'/>";
  IdeNativeThemeDeviceTest.write(layout, text);
  IdeNativeThemeDeviceTest.write(new File(source,"res/layout/holder.xml"),
      "<LinearLayout" + attrs + "><include layout='@layout/content_alias'/></LinearLayout>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/layout/other.xml"), "<View" + attrs + "/>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/values/theme.xml"), "<resources>"
      + "<style name='AppTheme' parent='@android:style/Theme.Material.Light.NoActionBar'>"
      + "<item name='android:colorAccent'>#ff184c83</item></style>"
      + "<style name='ActivityPreview' parent='AppTheme'><item name='android:colorAccent'>#ffb62c66</item></style>"
      + "<item type='layout' name='screen_alias'>@layout/holder</item>"
      + "<item type='layout' name='content_alias'>@layout/main</item></resources>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/values-night/aliases.xml"),
      "<resources><item type='layout' name='content_alias'>@layout/other</item></resources>");
  IdeNativeThemeDeviceTest.write(new File(source,"AndroidManifest.xml"),
      "<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.alias.activity'>"
      + "<application android:theme='@style/AppTheme'><activity android:name='.Main'/></application></manifest>");
  IdeNativeThemeDeviceTest.write(new File(source,"java/test/alias/activity/Main.java"),
      "package test.alias.activity; class Main { void onCreate() {"
      + "setTheme(R.style.ActivityPreview); setContentView(R.layout.screen_alias); } }");
  SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
  SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects",0);
  Map<String,?> old = prefs.getAll(), oldRecent = recent.getAll();
  boolean enabled = IdePreference.isEnabled(app);
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse(IdeJobStore.active(before));
  try {
   IdePreference.setEnabled(app,true);
   IdeEditorSettings settings = IdeEditorSettings.load(app);
   settings.treeSitter = false;
   settings.automaticXmlCompletion = false;
   settings.save(app);
   try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);
    openPath(scenario,layout,text);
    menu(scenario,app,R.string.ide_layout_designer);
    onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());
    awaitNativeText(scenario,"ALIAS_DESIGNER",0xffb62c66);
    previewConfiguration(scenario,app,IdeLayoutConfigurations.Appearance.DARK,IdeLayoutConfigurations.Direction.LTR);
    awaitNativeText(scenario,"ALIAS_DESIGNER",0xff184c83);
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
   }
   assertEquals(before,jobs.read());
   assertEquals(text,new String(Files.readAllBytes(layout.toPath()),java.nio.charset.StandardCharsets.UTF_8));
  } finally {
   restore(prefs,old);
   restore(recent,oldRecent);
   IdePreference.setEnabled(app,enabled);
   workspace.deleteProject(project);
  }
 }

 @Test(timeout=180000) public void automaticActivityThemeFollowsDynamicIncludesPerActivity() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  File project = workspace.project("ui-layout-owner-dynamic-" + UUID.randomUUID());
  File source = new File(project, "app/src/main");
  File layout = new File(source, "res/layout/main.xml");
  String attrs = " xmlns:android='http://schemas.android.com/apk/res/android'"
      + " android:layout_width='match_parent' android:layout_height='wrap_content'";
  String text = "<TextView" + attrs + " android:text='DYNAMIC_DESIGNER' android:textColor='?android:attr/colorAccent'/>";
  IdeNativeThemeDeviceTest.write(layout, text);
  IdeNativeThemeDeviceTest.write(new File(source,"res/layout/holder.xml"),
      "<LinearLayout" + attrs + " style='?attr/holderStyle'><include layout='?attr/content'/></LinearLayout>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/layout/other.xml"), "<View" + attrs + "/>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/values/theme.xml"), "<resources>"
      + "<attr name='holderStyle' format='reference'/><attr name='content' format='reference'/>"
      + "<style name='AppTheme' parent='@android:style/Theme.Material.Light.NoActionBar'>"
      + "<item name='android:colorAccent'>#ff184c83</item><item name='content'>@layout/other</item></style>"
      + "<style name='RuntimeTheme' parent='AppTheme'><item name='android:colorAccent'>#ffb62c66</item>"
      + "<item name='holderStyle'>@style/RuntimeHolder</item></style>"
      + "<style name='OtherTheme' parent='AppTheme'><item name='android:colorAccent'>#ff16694a</item>"
      + "<item name='holderStyle'>@style/OtherHolder</item></style>"
      + "<style name='RuntimeHolder' parent=''><item name='android:theme'>@style/RuntimeScope</item></style>"
      + "<style name='OtherHolder' parent=''><item name='android:theme'>@style/OtherScope</item></style>"
      + includeScope("RuntimeScope","main") + includeScope("OtherScope","other") + "</resources>");
  IdeNativeThemeDeviceTest.write(new File(source,"res/values-night/theme.xml"),
      "<resources>" + includeScope("RuntimeScope","other") + includeScope("OtherScope","main") + "</resources>");
  IdeNativeThemeDeviceTest.write(new File(source,"AndroidManifest.xml"),
      "<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.dynamic.activity'>"
      + "<application android:theme='@style/AppTheme'><activity android:name='.Main'/>"
      + "<activity android:name='.Other' android:theme='@style/OtherTheme'/></application></manifest>");
  IdeNativeThemeDeviceTest.write(new File(source,"java/test/dynamic/activity/Main.java"),
      "package test.dynamic.activity; import test.dynamic.activity.databinding.HolderBinding;"
      + " class Main { void onCreate() { setTheme(R.style.RuntimeTheme);"
      + " HolderBinding binding = HolderBinding.inflate(getLayoutInflater()); setContentView(binding.getRoot()); } }");
  IdeNativeThemeDeviceTest.write(new File(source,"java/test/dynamic/activity/Other.java"),
      "package test.dynamic.activity; class Other { void onCreate() { setContentView(R.layout.holder); } }");
  SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
  SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects",0);
  Map<String,?> old = prefs.getAll(), oldRecent = recent.getAll();
  boolean enabled = IdePreference.isEnabled(app);
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse(IdeJobStore.active(before));
  try {
   IdePreference.setEnabled(app,true);
   IdeEditorSettings settings = IdeEditorSettings.load(app);
   settings.treeSitter = false;
   settings.automaticXmlCompletion = false;
   settings.save(app);
   try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);
    openPath(scenario,layout,text);
    menu(scenario,app,R.string.ide_layout_designer);
    onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());
    awaitNativeText(scenario,"DYNAMIC_DESIGNER",0xffb62c66);
    previewConfiguration(scenario,app,IdeLayoutConfigurations.Appearance.DARK,IdeLayoutConfigurations.Direction.RTL);
    awaitNativeText(scenario,"DYNAMIC_DESIGNER",0xff16694a);
    scenario.recreate();
    awaitNativeText(scenario,"DYNAMIC_DESIGNER",0xff16694a);
    workspace.write(new File(source,"res/values-night/theme.xml"),
        "<resources>" + includeScope("RuntimeScope","main") + includeScope("OtherScope","main") + "</resources>");
    // A shared target has no unique inferred Activity.
    awaitNativeText(scenario,"DYNAMIC_DESIGNER",0xff184c83);
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
   }
   assertEquals(before,jobs.read());
   assertEquals(text,new String(Files.readAllBytes(layout.toPath()),java.nio.charset.StandardCharsets.UTF_8));
  } finally {
   restore(prefs,old);
   restore(recent,oldRecent);
   IdePreference.setEnabled(app,enabled);
   workspace.deleteProject(project);
  }
 }

 private static String includeScope(String name, String layout) {
  return "<style name='" + name + "' parent=''><item name='content'>@layout/" + layout + "</item></style>";
 }

 private static void awaitNativeText(ActivityScenario<IdeActivity> scenario, String text, int color) {
  await(scenario, activity -> {
   for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
    View canvas = root.findViewById(R.id.ide_designer_canvas);
    if (canvas == null) continue;
    ArrayList<View> matches = new ArrayList<>();
    canvas.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
    for (View match : matches) {
     if (match instanceof TextView && ((TextView)match).getCurrentTextColor() == color
         && LayoutArchivePlugin.PACKAGE.equals(match.getContext().getPackageName())) return true;
    }
   }
   return false;
  });
 }

 @Test(timeout=300000) public void designerPreparesNativeThemeAndRetainsLocalScopesAcrossRecreationAndReload()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-native-theme-"+UUID.randomUUID()),source=new File(project,"app/src/main"),layout=new File(source,"res/layout/main.xml"),data=new File(source,"res/values/data.xml");IdeNativeThemeDeviceTest.fixture(source);
  IdeNativeThemeDeviceTest.write(new File(source,"res/values-night/data.xml"),
      IdeNativeThemeDeviceTest.values().replace("#ff225588","#ff8e529f"));
  IdeNativeThemeDeviceTest.write(new File(source,"AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.native.install'><application android:theme='@style/AppTheme'/></manifest>");
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){openProject(scenario,project);openPath(scenario,layout,IdeNativeThemeDeviceTest.layout());menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitPreview(IdeNativeThemeDeviceTest.ROOT);assertNative(scenario);scenario.recreate();awaitPreview(IdeNativeThemeDeviceTest.ROOT);workspace.write(data,IdeNativeThemeDeviceTest.values().replace("#ff225588","#ff118855"));awaitPreview(0xff118855);assertNative(scenario);
    previewConfiguration(scenario,app,IdeLayoutConfigurations.Appearance.DARK,IdeLayoutConfigurations.Direction.RTL);
    awaitPreview(0xff8e529f);assertDarkRtl();
    scenario.recreate();awaitPreview(0xff8e529f);assertDarkRtl();
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());}
   assertEquals(before,jobs.read());assertEquals(IdeNativeThemeDeviceTest.layout(),new String(Files.readAllBytes(layout.toPath()),java.nio.charset.StandardCharsets.UTF_8));IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-native-theme-ui.json"),new JSONObject().put("status","passed").put("manifest_theme_automatically_prepares_private_resource_archive",true).put("real_editable_root_local_and_sibling_native_theme_scopes",true).put("stateful_colors_and_complex_local_drawables",true).put("recreation_and_resource_observer_reload",true).put("night_and_rtl_configuration_survive_recreation",true).put("new_gradle_jobs",0).put("author_xml_unchanged",true).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void previewConfiguration(ActivityScenario<IdeActivity> scenario,Context app,
                                        IdeLayoutConfigurations.Appearance appearance,IdeLayoutConfigurations.Direction direction){
  await(scenario,a->{
   for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())
    if(root.findViewById(R.id.ide_designer_canvas)!=null&&clickLabel(root,app.getString(R.string.ide_designer_configuration),false))return true;
   return false;
  });
  scenario.onActivity(a->{
   setPreviewOption(app.getString(R.string.ide_designer_appearance),appearance.ordinal());
   setPreviewOption(app.getString(R.string.ide_designer_direction),direction.ordinal());
  });
  onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
 }
 private static void setPreviewOption(String label,int index){
  ArrayList<View> candidates=new ArrayList<>();
  for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())
   root.findViewsWithText(candidates,label,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
  for(View view:candidates)if(view instanceof Spinner&&view.isShown()){
   ((Spinner)view).setSelection(index);
   return;
  }
  fail(label);
 }
 private static void assertDarkRtl(){
  onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{
   if(error!=null)throw error;
   android.content.res.Configuration configuration=((ViewGroup)view).getChildAt(0).getResources().getConfiguration();
   assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES,
       configuration.uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK);
   assertEquals(View.LAYOUT_DIRECTION_RTL,configuration.getLayoutDirection());
  });
 }
 private static void openPath(ActivityScenario<IdeActivity> scenario,File file,String text){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Method m=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);m.setAccessible(true);m.invoke(a,file,null,null);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&text.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));}
 private static void assertNative(ActivityScenario<IdeActivity> scenario){AtomicReference<Throwable> failure=new AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("layoutDesigner");f.setAccessible(true);Object designer=f.get(a);f=IdeLayoutDesigner.class.getDeclaredField("pending");f.setAccessible(true);IdeLayoutDesigner.Pending pending=(IdeLayoutDesigner.Pending)f.get(designer);assertNotNull(pending.images);assertTrue(pending.images.images instanceof LayoutArchivePlugin.ThemedImages);assertTrue(pending.imagePreviewPrepared);assertEquals("@style/AppTheme",pending.previewTheme);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 private static void awaitPreview(int color){long end=android.os.SystemClock.uptimeMillis()+120000;AtomicReference<String> last=new AtomicReference<>("");while(android.os.SystemClock.uptimeMillis()<end){boolean[] ready={false};onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View root=view;while(root instanceof FrameLayout&&((FrameLayout)root).getChildCount()==1)root=((FrameLayout)root).getChildAt(0);if(root instanceof LinearLayout&&((LinearLayout)root).getChildCount()==5&&((LinearLayout)root).getChildAt(0) instanceof TextView&&((LinearLayout)root).getChildAt(1) instanceof LinearLayout&&((LinearLayout)((LinearLayout)root).getChildAt(1)).getChildCount()==2&&((LinearLayout)root).getChildAt(3) instanceof ImageView&&((LinearLayout)root).getChildAt(4) instanceof Button)try{LinearLayout tree=(LinearLayout)root;TextView a=(TextView)tree.getChildAt(0),b=(TextView)((LinearLayout)tree.getChildAt(1)).getChildAt(0),c=(TextView)tree.getChildAt(2);assertEquals(color,a.getCurrentTextColor());assertEquals(IdeNativeThemeDeviceTest.LOCAL,b.getCurrentTextColor());assertEquals(color,c.getCurrentTextColor());assertTrue(a.getTextColors().isStateful());assertTrue(IdeNativeThemeDeviceTest.contains(IdeNativeThemeDeviceTest.pixels(((ImageView)((LinearLayout)tree.getChildAt(1)).getChildAt(1)).getDrawable()),IdeNativeThemeDeviceTest.LOCAL));assertNotNull(((ImageView)tree.getChildAt(3)).getDrawable());assertEquals(LayoutArchivePlugin.PACKAGE,a.getContext().getPackageName());ready[0]=true;}catch(AssertionError pending){last.set(pending.getMessage());}else{TextView status=view.getRootView().findViewById(R.id.ide_designer_status);if(status!=null)last.set(status.getText().toString());}});if(ready[0])return;android.os.SystemClock.sleep(100);}throw new AssertionError("Native theme preview missing: "+last.get());}
}
