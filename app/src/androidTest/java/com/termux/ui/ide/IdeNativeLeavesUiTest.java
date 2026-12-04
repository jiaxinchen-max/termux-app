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
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.Configuration;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;


@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeNativeLeavesUiTest {
 @Test(timeout=180000) public void originalNativeLeavesMatchSdkStylesAndRemainSelectionOnly()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"native-leaf-engine-"+UUID.randomUUID());assertTrue(project.mkdir());long started=SystemClock.elapsedRealtime();boolean enabled=IdePreference.isEnabled(app);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();IdePreference.setEnabled(app,true);
  try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
   AtomicReference<android.app.Dialog> dialog=new AtomicReference<>();AtomicReference<FrameLayout> oracle=new AtomicReference<>();scenario.onActivity(activity->{android.app.Dialog window=new android.app.Dialog(activity);FrameLayout frame=new FrameLayout(activity);frame.setFocusableInTouchMode(true);frame.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);window.setContentView(frame);window.show();window.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);frame.requestFocus();dialog.set(window);oracle.set(frame);});InstrumentationRegistry.getInstrumentation().waitForIdleSync();
   try{
   copy(test,"native-leaves/res",new File(project,"res"));File layout=new File(project,"res/layout/nl_ltr.xml");long selected=date("01/15/2025");
   for(int density:new int[]{160,320}){
    Configuration profile=IdeLayoutConfigurations.profile(app);profile.densityDpi=density;String direction=density==160?"ltr":"rtl";String xml=read(new File(project,"res/layout/nl_"+direction+".xml"));IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),profile);AtomicReference<Throwable> error=new AtomicReference<>();
    InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
     Context c=new android.view.ContextThemeWrapper(app.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar),r=rtlReference(new android.view.ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar));AtomicReference<String> selection=new AtomicReference<>(),drag=new AtomicReference<>();IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview renderer=new IdeLayoutPreview(c,resources,"",plugin,selection::set,(p,v)->drag.set(p),(p,i)->{});ViewGroup actual=(ViewGroup)renderer.render(model),expected=(ViewGroup)LayoutInflater.from(r).inflate(test.getResources().getIdentifier("nl_"+direction,"layout",test.getPackageName()),null);actual.setForeground(null);oracle.get().removeAllViews();oracle.get().addView(actual,new FrameLayout.LayoutParams(400,1024));FrameLayout.LayoutParams referenceParams=new FrameLayout.LayoutParams(400,1024);referenceParams.leftMargin=420;oracle.get().addView(expected,referenceParams);assertTrue(actual.isAttachedToWindow());assertTrue(expected.isAttachedToWindow());assertTrue(renderer.warnings.toString(),renderer.warnings.isEmpty());assertFalse(renderer.requiresDrawablePlugin);assertFalse(renderer.usesImageArchive);align(actual,selected);align(expected,selected);measureRoot(actual);measureRoot(expected);
     assertEquals(direction.equals("rtl")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR,actual.getLayoutDirection());assertEquals(actual.getLayoutDirection(),expected.getLayoutDirection());
     for(int i=0;i<3;i++){View a=actual.getChildAt(i),e=expected.getChildAt(i);assertTrue(i==0?a instanceof NumberPicker:a instanceof CalendarView);assertEquals(e.getWidth(),a.getWidth());assertEquals(e.getHeight(),a.getHeight());assertArrayEquals(density+"/"+direction+"/"+i,imagePixels(e),imagePixels(a));assertFalse(a.isFocusable());assertFalse(a.isSaveEnabled());assertFalse(a.isSaveFromParentEnabled());assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS,((ViewGroup)a).getDescendantFocusability());}
     NumberPicker number=(NumberPicker)actual.getChildAt(0);CalendarView material=(CalendarView)actual.getChildAt(1),legacy=(CalendarView)actual.getChildAt(2);assertEquals(2,material.getFirstDayOfWeek());assertEquals(date("01/01/2020"),material.getMinDate());assertEquals(date("12/31/2030"),material.getMaxDate());assertEquals(5,legacy.getShownWeekCount());assertTrue(legacy.getShowWeekNumber());assertEquals(0xff112233,legacy.getFocusedMonthDateColor());assertEquals(0xff556677,legacy.getUnfocusedMonthDateColor());assertEquals(0xff334455,legacy.getSelectedWeekBackgroundColor());assertEquals(0xff778899,legacy.getWeekNumberColor());assertEquals(0xffaabbcc,legacy.getWeekSeparatorLineColor());
     AtomicInteger dates=new AtomicInteger();legacy.setOnDateChangeListener((v,y,m,d)->dates.incrementAndGet());for(int i=0;i<3;i++){View leaf=actual.getChildAt(i);tap(leaf);assertEquals(Integer.toString(i),selection.get());assertTrue(leaf.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT)));MotionEvent scroll=MotionEvent.obtain(0,0,MotionEvent.ACTION_SCROLL,20,20,0);assertTrue(leaf.dispatchGenericMotionEvent(scroll));scroll.recycle();leaf.performClick();leaf.performLongClick();}assertEquals(4,number.getValue());assertEquals(selected,legacy.getDate());assertEquals(0,dates.get());EditText editor=findEditor(number);assertNotNull(editor);assertSame(View.class.getClassLoader(),editor.getClass().getClassLoader());assertFalse(editor.isFocusable());assertFalse(editor.hasFocus());
     long now=SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,10,10,0),move=MotionEvent.obtain(now,now+350,MotionEvent.ACTION_MOVE,90,10,0);number.dispatchTouchEvent(down);number.dispatchTouchEvent(move);down.recycle();move.recycle();assertEquals("0",drag.get());assertEquals(xml,model.xml());assertEquals(4,model.items().size());
     WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return 0;}public int gravity(String raw){return Gravity.START;}};
     for(String[] bad:new String[][]{{"firstDayOfWeek","0"},{"firstDayOfWeek","8"},{"shownWeekCount","7"},{"minDate","bad"},{"maxDate","01/01/9999"},{"minDate","12/31/2031"}}){try{plugin.widgets().apply(legacy,bad[0],bad[1],values);fail(Arrays.toString(bad));}catch(IllegalArgumentException correct){}}
     try{plugin.widgets().apply(material,"shownWeekCount","5",values);fail("Material legacy no-op was silently accepted");}catch(UnsupportedOperationException correct){}
     assertFalse(plugin.widgets().apply(number,"minValue","1",values));assertEquals(7,plugin.widgets().styles("CalendarView").length);assertEquals(2,plugin.widgets().styles("NumberPicker").length);try{plugin.widgets().create(c,"CalendarView","@style/ProjectCalendar");fail("Unresolved constructor style accepted");}catch(IllegalArgumentException correct){}
     plugin.widgets().apply(material,"minDate",Long.toString(date("01/01/2021")),values);assertEquals(date("01/01/2021"),material.getMinDate());oracle.get().removeAllViews();
    }catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());
   }
   // The second native resource-only frontend must use the same read-only controls.
   File work=new File(app.getCacheDir(),"native-leaf-system-"+UUID.randomUUID());assertTrue(work.mkdir());try{
    JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout);files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",read(layout));IdeToolchain tools=new IdeToolchain(app);File apk=plugin.layouts().compileSnapshot(work,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{ViewGroup frame=(ViewGroup)plugin.layouts().inflate(app,apk,"",IdeLayoutConfigurations.profile(app));oracle.get().removeAllViews();oracle.get().addView(frame,new FrameLayout.LayoutParams(400,1024));ViewGroup content=(ViewGroup)frame.getChildAt(0);NumberPicker number=(NumberPicker)content.getChildAt(0);number.setMaxValue(9);number.setValue(4);CalendarView calendar=(CalendarView)content.getChildAt(2);calendar.setDate(selected,false,true);measureRoot(frame);tap(number);tap(calendar);assertEquals(4,number.getValue());assertEquals(selected,calendar.getDate());assertEquals(5,calendar.getShownWeekCount());assertEquals(0xff112233,calendar.getFocusedMonthDateColor());oracle.get().removeAllViews();}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
   }finally{deleteOwnTree(work);}
   cache(app,"ide-native-leaves-engine.json",new JSONObject().put("status","passed").put("strict_native_widget_comparisons",6).put("profiles",2).put("native_calendar_oracle_attached_to_real_window",true).put("material_and_legacy_calendar_styles",true).put("all_original_legacy_colors_week_and_date_fields",true).put("original_parse_date_literals_and_epoch",true).put("numberpicker_state_set_via_public_sdk_for_oracle_only",true).put("numberpicker_min_max_xml_handlers_not_claimed",true).put("selection_drag_without_native_value_date_or_ime",true).put("read_only_system_frontend",true).put("invalid_values_and_styles_rejected",8).put("resource_archive_compilations",1).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
   }finally{scenario.onActivity(activity->dialog.get().dismiss());}
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);deleteOwnTree(project);}
 }
 @Test(timeout=240000) public void nativeLeafStylesRecreateWithoutGeneratedXmlAndApplyOnce()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-native-leaves-"+UUID.randomUUID());assertTrue(project.mkdir());copy(test,"native-leaves/res",new File(project,"res"));File layout=new File(project,"res/layout/nl_ltr.xml");String xml=read(layout);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitLeaves(3,2,false);onView(isRoot()).inRoot(isDialog()).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,root->{android.graphics.Rect visible=new android.graphics.Rect();NumberPicker number=findNumber(root);assertNotNull(number);assertTrue(number.getGlobalVisibleRect(visible));assertTrue(visible.width()>0&&visible.height()>0);android.graphics.Matrix screen=new android.graphics.Matrix();number.transformMatrixToGlobal(screen);float[] point={number.getWidth()/2f,number.getHeight()/2f};screen.mapPoints(point);return point;},androidx.test.espresso.action.Press.FINGER));onView(withContentDescription("layout-node:0")).inRoot(isDialog()).check(matches(withText(org.hamcrest.Matchers.containsString("✓"))));scenario.recreate();awaitLeaves(3,2,false);
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("NumberPicker")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitLeaves(4,2,false);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitLeaves(3,2,false);
    onView(withContentDescription("layout-node:1")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("style"));onView(withText(app.getString(R.string.ide_designer_choose_value))).inRoot(isDialog()).perform(click());onData(equalTo("@android:style/Widget.Holo.Light.CalendarView")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitLeaves(3,2,true);scenario.recreate();awaitLeaves(3,2,true);
    onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:firstDayOfWeek"));onView(withText(app.getString(R.string.ide_designer_choose_value))).inRoot(isDialog()).perform(click());onData(equalTo("7")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitLeaves(3,7,true);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("firstDayOfWeek=\"7\"")){after.set(text);return true;}return false;});IdeLayoutDocument model=new IdeLayoutDocument(after.get());assertEquals(4,model.items().size());for(org.w3c.dom.Element child:IdeLayoutDocument.children(model.element("")))assertTrue(IdeLayoutDocument.children(child).isEmpty());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-native-leaves-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("sdk_style_picker_and_recreation",true).put("first_day_picker_and_single_editor_history",true).put("generated_children_not_xml",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static ViewGroup awaitLeaves(int children,int day,boolean legacy){AtomicReference<ViewGroup> ready=new AtomicReference<>();AtomicReference<String> state=new AtomicReference<>();long deadline=SystemClock.elapsedRealtime()+60000;while(ready.get()==null&&SystemClock.elapsedRealtime()<deadline){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View loading=view.getRootView().findViewById(R.id.ide_designer_drawings);TextView status=view.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup root=(ViewGroup)canvas.getChildAt(0);if(root.getChildCount()!=children||!(root.getChildAt(0) instanceof NumberPicker)||!(root.getChildAt(1) instanceof CalendarView))return;CalendarView calendar=(CalendarView)root.getChildAt(1);assertEquals(day,calendar.getFirstDayOfWeek());if(legacy)assertTrue(calendar.getShownWeekCount()>0);assertFalse(findEditor(root.getChildAt(0)).isFocusable());ready.set(root);});if(ready.get()==null)SystemClock.sleep(100);}assertNotNull("Native leaves not ready: "+state.get(),ready.get());return ready.get();}
 private static long date(String text){try{return new java.text.SimpleDateFormat("MM/dd/yyyy",Locale.US).parse(text).getTime();}catch(Exception error){throw new AssertionError(error);}}
 private static void align(ViewGroup root,long date){NumberPicker number=(NumberPicker)root.getChildAt(0);number.setMaxValue(9);number.setValue(4);for(int i=1;i<3;i++)((CalendarView)root.getChildAt(i)).setDate(date,false,true);}
 private static NumberPicker findNumber(View view){if(view instanceof NumberPicker)return(NumberPicker)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){NumberPicker found=findNumber(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static EditText findEditor(View view){if(view instanceof EditText)return(EditText)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){EditText found=findEditor(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static void tap(View view){long time=SystemClock.uptimeMillis();for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){MotionEvent event=MotionEvent.obtain(time,time+1,action,80,80,0);view.dispatchTouchEvent(event);event.recycle();}}
 private static Context rtlReference(Context base){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(base.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;return new android.content.ContextWrapper(base){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}@Override public Object getSystemService(String name){return Context.LAYOUT_INFLATER_SERVICE.equals(name)?LayoutInflater.from(getBaseContext()).cloneInContext(this):super.getSystemService(name);}};}
 private static void measureRoot(View view){view.measure(View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1024,View.MeasureSpec.EXACTLY));view.layout(0,0,400,1024);}
 private static int[] imagePixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] p=new int[view.getWidth()*view.getHeight()];bitmap.getPixels(p,0,view.getWidth(),0,0,view.getWidth(),view.getHeight());bitmap.recycle();return p;}
 private static void copy(Context source,String path,File target)throws Exception{String[] children=source.getAssets().list(path);if(children.length>0){assertTrue(target.isDirectory()||target.mkdirs());for(String child:children)copy(source,path+"/"+child,new File(target,child));}else{assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());try(InputStream in=source.getAssets().open(path)){Files.copy(in,target.toPath());}}}
 private static void deleteOwnedJob(IdeJobStore jobs,String id)throws IOException{File file=jobs.directory(id);assertEquals(jobs.root().getCanonicalFile(),file.getCanonicalFile().getParentFile());deleteOwnTree(file);}
 private static void deleteOwnTree(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))deleteOwnTree(child);Files.deleteIfExists(file.toPath());}
 private static String string(JSONObject files,String name)throws Exception{for(Iterator<String> keys=files.keys();keys.hasNext();){String path=keys.next();if(!path.startsWith("values/")||!path.endsWith(".xml"))continue;org.w3c.dom.Element root=IdeLayoutDocument.parse(files.getString(path)).getDocumentElement();for(org.w3c.dom.Element child:IdeLayoutDocument.children(root))if(child.getAttribute("name").equals(name))return child.getTextContent();}throw new AssertionError(name);}
 private static void cache(Context app,String path,String text)throws IOException{Files.write(new File(app.getCacheDir(),path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
 private static Properties waitJob(IdeJobStore jobs,String previous)throws Exception{long end=SystemClock.uptimeMillis()+600000;while(SystemClock.uptimeMillis()<end){Properties value=jobs.read();if(value.getProperty("id")!=null&&!value.getProperty("id").equals(previous)&&!IdeJobStore.active(value)){assertEquals(value+"\n"+jobs.log(value),"succeeded",value.getProperty("state"));return value;}SystemClock.sleep(300);}fail("Task timed out: "+jobs.read()+"\n"+jobs.log(jobs.read()));return null;}
 private static TextView sample(View view,String text){if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return(TextView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){TextView found=sample(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;}return null;}
 private static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(50,View.MeasureSpec.EXACTLY));view.layout(0,0,240,50);}
 private static int[] pixels(View view){android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(240,50,android.graphics.Bitmap.Config.ARGB_8888);view.draw(new android.graphics.Canvas(bitmap));int[] pixels=new int[12000];bitmap.getPixels(pixels,0,240,0,0,240,50);bitmap.recycle();return pixels;}
 private static void restore(SharedPreferences prefs,Map<String,?> old){SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> entry:old.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());}
 private static final class ExpectedContext extends android.content.ContextWrapper {
  private final android.content.res.Resources resources;private final android.content.res.Resources.Theme theme;
  ExpectedContext(Context app,android.content.res.Resources resources){super(app);this.resources=resources;theme=resources.newTheme();theme.applyStyle(android.R.style.Theme_Material_Light_NoActionBar,true);}
  @Override public android.content.res.Resources getResources(){return resources;}
  @Override public android.content.res.AssetManager getAssets(){return resources.getAssets();}
  @Override public android.content.res.Resources.Theme getTheme(){return theme;}
  @Override public ClassLoader getClassLoader(){return View.class.getClassLoader();}
  @Override public Object getSystemService(String name){return Context.LAYOUT_INFLATER_SERVICE.equals(name)?LayoutInflater.from(getBaseContext()).cloneInContext(this):super.getSystemService(name);}
 }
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
