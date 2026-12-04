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
@SdkSuppress(minSdkVersion=31)
public class IdeGestureClockUiTest {
 @Test(timeout=180000) public void originalClockGestureHandlersMatchSdkAndTouchesDoNotCapture()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"gesture-clock-"+UUID.randomUUID());assertTrue(project.mkdir());long started=SystemClock.elapsedRealtime();
  try{copy(test,"gesture-clock/res",new File(project,"res"));File layout=new File(project,"res/layout/gc_ltr.xml");
   for(int density:new int[]{160,320}){Configuration config=IdeLayoutConfigurations.profile(app);config.densityDpi=density;String dir=density==160?"ltr":"rtl",xml=read(new File(project,"res/layout/gc_"+dir+".xml"));IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),config);AtomicReference<Throwable> failure=new AtomicReference<>();
    InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
     Context c=new android.view.ContextThemeWrapper(app.createConfigurationContext(config),android.R.style.Theme_Material_Light_NoActionBar),ref=rtlReference(new android.view.ContextThemeWrapper(test.createConfigurationContext(config),android.R.style.Theme_Material_Light_NoActionBar));AtomicReference<String> selection=new AtomicReference<>(),drag=new AtomicReference<>();IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(c,resources,"",plugin,selection::set,(p,v)->drag.set(p),(p,i)->{});ViewGroup actual=(ViewGroup)preview.render(model),expected=(ViewGroup)LayoutInflater.from(ref).inflate(test.getResources().getIdentifier("gc_"+dir,"layout",test.getPackageName()),null);actual.setForeground(null);measureRoot(actual);measureRoot(expected);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(4,model.items().size());
     AnalogClock clock=(AnalogClock)actual.getChildAt(0);android.gesture.GestureOverlayView gesture=(android.gesture.GestureOverlayView)actual.getChildAt(1),nativeGesture=(android.gesture.GestureOverlayView)expected.getChildAt(1);for(int i=0;i<2;i++)assertArrayEquals(density+"/"+dir+"/"+i,imagePixels(expected.getChildAt(i)),imagePixels(actual.getChildAt(i)));assertEquals("UTC",clock.getTimeZone());assertEquals(0xff445566,clock.getDialTintList().getDefaultColor());assertEquals(0,clock.getHourHandTintList().getDefaultColor());assertEquals(0,clock.getMinuteHandTintList().getDefaultColor());assertEquals(0,clock.getSecondHandTintList().getDefaultColor());assertEquals(BlendMode.SRC_IN,clock.getDialTintBlendMode());assertEquals(9f,gesture.getGestureStrokeWidth(),0f);assertEquals(nativeGesture.getOrientation(),gesture.getOrientation());assertEquals(220,gesture.getFadeOffset());assertFalse(gesture.isFadeEnabled());assertTrue(gesture.isEventsInterceptionEnabled());assertEquals(33f,gesture.getGestureStrokeAngleThreshold(),0f);assertEquals(22f,gesture.getGestureStrokeLengthThreshold(),0f);assertEquals(0.5f,gesture.getGestureStrokeSquarenessTreshold(),0f);assertEquals(0xff123456,gesture.getGestureColor());assertEquals(0xff654321,gesture.getUncertainGestureColor());assertEquals(android.gesture.GestureOverlayView.GESTURE_STROKE_TYPE_MULTIPLE,gesture.getGestureStrokeType());
     AtomicInteger events=new AtomicInteger();gesture.addOnGestureListener(new android.gesture.GestureOverlayView.OnGestureListener(){public void onGestureStarted(android.gesture.GestureOverlayView v,MotionEvent e){events.incrementAndGet();}public void onGesture(android.gesture.GestureOverlayView v,MotionEvent e){events.incrementAndGet();}public void onGestureEnded(android.gesture.GestureOverlayView v,MotionEvent e){events.incrementAndGet();}public void onGestureCancelled(android.gesture.GestureOverlayView v,MotionEvent e){events.incrementAndGet();}});gesture.addOnGesturePerformedListener((v,g)->events.incrementAndGet());
     View child=gesture.getChildAt(0);assertTrue(child.getWidth()>0&&child.getHeight()>0);input(gesture,child.getLeft()+child.getWidth()/2f,child.getTop()+child.getHeight()/2f,false);assertEquals("density="+density,"1/0",selection.get());input(gesture,gesture.getWidth()-10,gesture.getHeight()-10,false);assertEquals("1",selection.get());input(gesture,gesture.getWidth()-10,gesture.getHeight()-10,true);assertEquals("1",drag.get());assertTrue(gesture.isEnabled());assertNull(gesture.getGesture());assertTrue(gesture.getCurrentStroke().isEmpty());assertEquals(0,events.get());assertEquals(xml,model.xml());
     WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String value){return 0;}public int gravity(String value){return Gravity.START;}};assertFalse(plugin.widgets().apply(gesture,"fadeDuration","300",values));assertFalse(Arrays.asList(plugin.widgets().attributes("GestureOverlayView")).contains("fadeDuration"));for(String[] bad:new String[][]{{"fadeOffset","-1"},{"gestureStrokeWidth","257"},{"gestureStrokeAngleThreshold","91"},{"gestureStrokeSquarenessThreshold","2"},{"gestureStrokeType","other"}})try{plugin.widgets().apply(gesture,bad[0],bad[1],values);fail(Arrays.toString(bad));}catch(IllegalArgumentException correct){}
     Map<String,BlendMode> modes=new LinkedHashMap<>();modes.put("add",BlendMode.PLUS);modes.put("multiply",BlendMode.MODULATE);modes.put("screen",BlendMode.SCREEN);modes.put("src_atop",BlendMode.SRC_ATOP);modes.put("src_in",BlendMode.SRC_IN);modes.put("src_over",BlendMode.SRC_OVER);for(Map.Entry<String,BlendMode> mode:modes.entrySet()){plugin.widgets().apply(clock,"dialTintMode",mode.getKey(),values);assertEquals(mode.getValue(),clock.getDialTintBlendMode());}
     String unsupported=xml.replace("android:fadeOffset=\"220\"","android:fadeOffset=\"220\" android:fadeDuration=\"300\"");IdeLayoutPreview warning=new IdeLayoutPreview(c,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});warning.render(new IdeLayoutDocument(unsupported));assertTrue(warning.warnings.toString(),warning.warnings.toString().contains("fadeDuration"));
    }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
   }
   File work=new File(app.getCacheDir(),"gesture-clock-system-"+UUID.randomUUID());assertTrue(work.mkdir());try{JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout);files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",read(layout));IdeToolchain tools=new IdeToolchain(app);File archive=plugin.layouts().compileSnapshot(work,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{ViewGroup frame=(ViewGroup)plugin.layouts().inflate(app,archive,"",IdeLayoutConfigurations.profile(app));ViewGroup root=(ViewGroup)frame.getChildAt(0);android.gesture.GestureOverlayView gesture=(android.gesture.GestureOverlayView)root.getChildAt(1);measureRoot(root);input(gesture,10,10,true);assertNull(gesture.getGesture());assertTrue(gesture.getCurrentStroke().isEmpty());assertEquals(220,gesture.getFadeOffset());assertTrue(root.getChildAt(0) instanceof AnalogClock);}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());}finally{deleteOwnTree(work);}
   cache(app,"ide-gesture-clock-engine.json",new JSONObject().put("status","passed").put("strict_sdk_pixel_comparisons",4).put("profiles",2).put("transparent_hands_keep_clock_oracle_time_independent",true).put("original_clock_tints_blend_modes_timezone",true).put("gesture_public_fields_and_scalar_width",true).put("gesture_parent_child_selection_drag_no_capture_or_events",true).put("native_system_gesture_also_no_capture",true).put("private_fade_duration_excluded_xml_warned",true).put("invalid_gesture_values_rejected",5).put("resource_archive_compilations",1).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{deleteOwnTree(project);}
 }
 private static void input(View view,float x,float y,boolean drag){long time=SystemClock.uptimeMillis();for(int action:drag?new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){MotionEvent e=MotionEvent.obtain(time,time+(action==MotionEvent.ACTION_DOWN?0:400),action,x,y,0);view.dispatchTouchEvent(e);e.recycle();}}
 @Test(timeout=240000) public void gestureContainerRecreatesAndAppliesPublicFieldOnce()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-gesture-clock-"+UUID.randomUUID());assertTrue(project.mkdir());copy(test,"gesture-clock/res",new File(project,"res"));File layout=new File(project,"res/layout/gc_ltr.xml");String xml=read(layout);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitGraphics(2);
    onView(isRoot()).inRoot(isDialog()).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,view->{View texture=findTexture(view);assertNotNull(texture);Matrix matrix=new Matrix();texture.transformMatrixToGlobal(matrix);float[] point={texture.getWidth()-10f,texture.getHeight()-10f};matrix.mapPoints(point);return point;},androidx.test.espresso.action.Press.FINGER));onView(withContentDescription("layout-node:1")).inRoot(isDialog()).check(matches(withText(containsString("✓"))));scenario.recreate();awaitGraphics(2);
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("AnalogClock")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitGraphics(3);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitGraphics(2);
    onView(withContentDescription("layout-node:1")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:fadeOffset"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("321"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitGraphics(2);scenario.recreate();awaitGraphics(2);onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{assertEquals(321,((android.gesture.GestureOverlayView)findTexture(v)).getFadeOffset());});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("fadeOffset=\"321\"")){after.set(text);return true;}return false;});IdeLayoutDocument model=new IdeLayoutDocument(after.get());assertEquals(4,model.items().size());assertEquals(1,IdeLayoutDocument.children(model.element("1")).size());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-gesture-clock-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("gesture_fade_offset_and_recreation",true).put("single_editor_history",true).put("gesture_xml_child_preserved",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static View findTexture(View view){if(view instanceof android.gesture.GestureOverlayView)return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=findTexture(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static void awaitGraphics(int children){long end=SystemClock.elapsedRealtime()+60000;AtomicBoolean found=new AtomicBoolean();AtomicReference<String> state=new AtomicReference<>("");while(SystemClock.elapsedRealtime()<end){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{if(e!=null)throw e;TextView status=v.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());View loading=v.getRootView().findViewById(R.id.ide_designer_drawings);if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)v;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup root=(ViewGroup)canvas.getChildAt(0);if(root.getChildCount()!=children||!(root.getChildAt(1) instanceof android.gesture.GestureOverlayView))return;assertTrue(root.getChildAt(0) instanceof AnalogClock);found.set(true);});if(found.get())return;SystemClock.sleep(100);}fail("Graphics plugin not ready: "+state.get());}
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
