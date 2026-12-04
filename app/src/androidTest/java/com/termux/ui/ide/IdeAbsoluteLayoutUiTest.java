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
public class IdeAbsoluteLayoutUiTest {
 @Test(timeout=180000) public void originalAbsoluteAdapterUsesSdkCoordinatesAndPixels()throws Exception{
 Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"absolute-engine-"+UUID.randomUUID());assertTrue(project.mkdir());long start=SystemClock.elapsedRealtime();try{copy(test,"absolute-layout/res",new File(project,"res"));File layout=new File(project,"res/layout/al_ltr.xml");
 for(int density:new int[]{160,320}){Configuration c=IdeLayoutConfigurations.profile(app);c.densityDpi=density;String dir=density==160?"ltr":"rtl",xml=read(new File(project,"res/layout/al_"+dir+".xml"));IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),c);AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
 Context context=new android.view.ContextThemeWrapper(app.createConfigurationContext(c),android.R.style.Theme_Material_Light_NoActionBar),reference=rtlReference(new android.view.ContextThemeWrapper(test.createConfigurationContext(c),android.R.style.Theme_Material_Light_NoActionBar));AtomicReference<String> selected=new AtomicReference<>(),drag=new AtomicReference<>();IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,selected::set,(p,v)->drag.set(p),(p,i)->{});AbsoluteLayout actual=(AbsoluteLayout)preview.render(model),expected=(AbsoluteLayout)LayoutInflater.from(reference).inflate(test.getResources().getIdentifier("al_"+dir,"layout",test.getPackageName()),null);actual.setForeground(null);measureRoot(actual);measureRoot(expected);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertArrayEquals(density+"/"+dir,imagePixels(expected),imagePixels(actual));for(int i=0;i<2;i++){View a=actual.getChildAt(i),e=expected.getChildAt(i);assertEquals(e.getLeft(),a.getLeft());assertEquals(e.getTop(),a.getTop());AbsoluteLayout.LayoutParams ap=(AbsoluteLayout.LayoutParams)a.getLayoutParams(),ep=(AbsoluteLayout.LayoutParams)e.getLayoutParams();assertEquals(ep.x,ap.x);assertEquals(ep.y,ap.y);assertEquals(ep.width,ap.width);assertEquals(ep.height,ap.height);}View child=actual.getChildAt(0);input(actual,child.getLeft()+child.getWidth()/2f,child.getTop()+child.getHeight()/2f,false);assertEquals("0",selected.get());input(actual,child.getLeft()+child.getWidth()/2f,child.getTop()+child.getHeight()/2f,true);assertEquals("0",drag.get());assertEquals(xml,model.xml());model.setAttribute("0","android:layout_x","30dp");AbsoluteLayout edited=(AbsoluteLayout)preview.render(model);measureRoot(edited);assertEquals(Math.round(30f*context.getResources().getDisplayMetrics().density),((AbsoluteLayout.LayoutParams)edited.getChildAt(0).getLayoutParams()).x);model.undo();assertEquals(xml,model.xml());String margins=xml.replace("android:layout_x=\"8dp\"","android:layout_x=\"8dp\" android:layout_margin=\"20dp\"");IdeLayoutPreview warning=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});warning.render(new IdeLayoutDocument(margins));assertTrue(warning.warnings.toString(),warning.warnings.toString().contains("layout_margin"));
 }catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
 File work=new File(app.getCacheDir(),"absolute-system-"+UUID.randomUUID());assertTrue(work.mkdir());try{JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout);files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",read(layout));IdeToolchain tools=new IdeToolchain(app);File archive=plugin.layouts().compileSnapshot(work,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{ViewGroup frame=(ViewGroup)plugin.layouts().inflate(app,archive,"",IdeLayoutConfigurations.profile(app));assertTrue(frame.getChildAt(0) instanceof AbsoluteLayout);AbsoluteLayout actual=(AbsoluteLayout)frame.getChildAt(0);assertEquals(2,actual.getChildCount());assertTrue(((AbsoluteLayout.LayoutParams)actual.getChildAt(0).getLayoutParams()).x>0);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}finally{deleteOwnTree(work);}
 cache(app,"ide-absolute-layout-engine.json",new JSONObject().put("status","passed").put("strict_native_full_layout_pixel_comparisons",2).put("native_child_bounds_and_layout_params",4).put("profiles",2).put("sdk_absolute_parent_padding_and_coordinates",true).put("selection_drag_and_coordinate_undo",true).put("unsupported_margins_preserved_warned",true).put("resource_only_system_frontend",true).put("resource_archive_compilations",1).put("elapsed_ms",SystemClock.elapsedRealtime()-start).toString(2));
 }finally{deleteOwnTree(project);}}
 private static void input(View v,float x,float y,boolean drag){long time=SystemClock.uptimeMillis();for(int a:drag?new int[]{0,2,1}:new int[]{0,1}){MotionEvent e=MotionEvent.obtain(time,time+(a==0?0:400),a,x,y,0);v.dispatchTouchEvent(e);e.recycle();}}
 @Test(timeout=240000) public void absoluteCoordinatesRecreateAndApplyOnce()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-absolute-layout-"+UUID.randomUUID());assertTrue(project.mkdir());copy(test,"absolute-layout/res",new File(project,"res"));File layout=new File(project,"res/layout/al_ltr.xml");String xml=read(layout);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitGraphics(2);
    onView(isRoot()).inRoot(isDialog()).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,view->{View texture=((ViewGroup)findTexture(view)).getChildAt(0);assertNotNull(texture);Matrix matrix=new Matrix();texture.transformMatrixToGlobal(matrix);float[] point={texture.getWidth()/2f,texture.getHeight()/2f};matrix.mapPoints(point);return point;},androidx.test.espresso.action.Press.FINGER));onView(withContentDescription("layout-node:0")).inRoot(isDialog()).check(matches(withText(containsString("✓"))));scenario.recreate();awaitGraphics(2);
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("TextView")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitGraphics(3);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitGraphics(2);
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:layout_x"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("30dp"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitGraphics(2);scenario.recreate();awaitGraphics(2);onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{assertEquals(Math.round(30f*v.getResources().getDisplayMetrics().density),((AbsoluteLayout.LayoutParams)((AbsoluteLayout)findTexture(v)).getChildAt(0).getLayoutParams()).x);});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("layout_x=\"30dp\"")){after.set(text);return true;}return false;});IdeLayoutDocument model=new IdeLayoutDocument(after.get());assertEquals(3,model.items().size());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-absolute-layout-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("absolute_coordinate_and_recreation",true).put("single_editor_history",true).put("absolute_children_preserved",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static View findTexture(View view){if(view instanceof AbsoluteLayout)return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=findTexture(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static void awaitGraphics(int children){long end=SystemClock.elapsedRealtime()+60000;AtomicBoolean ready=new AtomicBoolean();AtomicReference<String> state=new AtomicReference<>("");while(SystemClock.elapsedRealtime()<end){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{if(e!=null)throw e;TextView status=v.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());View loading=v.getRootView().findViewById(R.id.ide_designer_drawings);if(loading!=null&&loading.getVisibility()!=View.GONE)return;View root=findTexture(v);if(root instanceof AbsoluteLayout&&((AbsoluteLayout)root).getChildCount()==children)ready.set(true);});if(ready.get())return;SystemClock.sleep(100);}fail(state.get());}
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
