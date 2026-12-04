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
public class IdeGraphicsWidgetsUiTest {
 @Test(timeout=180000) public void originalGraphicsLeavesCreateReleaseAndNeverLaunchContact()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"graphics-engine-"+UUID.randomUUID());assertTrue(project.mkdir());File layout=new File(project,"res/layout/graphics.xml");assertTrue(layout.getParentFile().mkdirs());Files.write(layout.toPath(),XML.getBytes(StandardCharsets.UTF_8));boolean enabled=IdePreference.isEnabled(app);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();IdePreference.setEnabled(app,true);long started=SystemClock.elapsedRealtime();
  try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
   AtomicReference<android.app.Dialog> dialog=new AtomicReference<>();AtomicReference<FrameLayout> host=new AtomicReference<>();scenario.onActivity(activity->{android.app.Dialog d=new android.app.Dialog(activity);FrameLayout h=new FrameLayout(activity);d.setContentView(h);d.show();d.getWindow().setLayout(-1,-1);dialog.set(d);host.set(h);});
   try{

    AtomicInteger available=new AtomicInteger(),destroyed=new AtomicInteger(),textureAvailable=new AtomicInteger(),textureDestroyed=new AtomicInteger();List<SurfaceView> surfaces=new ArrayList<>();List<android.graphics.SurfaceTexture> textures=new ArrayList<>();AtomicReference<ViewGroup> root=new AtomicReference<>();AtomicReference<String> selection=new AtomicReference<>();
    File work=new File(app.getCacheDir(),"graphics-system-"+UUID.randomUUID());assertTrue(work.mkdir());
    try{JSONObject snapshot=IdeLayoutSourceSets.singleRootSnapshot(project,layout);snapshot.put("layout/"+LayoutArchivePlugin.ROOT+".xml",XML);IdeToolchain tools=new IdeToolchain(app);File archive=plugin.layouts().compileSnapshot(work,snapshot,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
     for(boolean system:new boolean[]{false,true}){
      AtomicReference<Throwable> error=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
       Drawable icon=((QuickContactBadge)plugin.widgets().create(app,"QuickContactBadge")).getDrawable();assertNotNull(icon);assertTrue(icon.getClass().getName(),icon.getClass().getName().contains("VectorMasterDrawable"));
       Context c=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);ViewGroup content;
       if(system){ViewGroup wrapper=(ViewGroup)plugin.layouts().inflate(c,archive,"",IdeLayoutConfigurations.profile(app));content=(ViewGroup)wrapper.getChildAt(0);host.get().addView(wrapper,new FrameLayout.LayoutParams(-1,-1));}
       else {IdeLayoutDocument model=new IdeLayoutDocument(XML);IdeLayoutPreview preview=new IdeLayoutPreview(c,IdeLayoutResources.read(project,layout,plugin.resources(),IdeLayoutConfigurations.profile(app)),"",plugin,selection::set,(p,v)->{},(p,i)->{});content=(ViewGroup)preview.render(model);assertEquals(XML,model.xml());assertEquals(5,model.items().size());assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("background"));assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("foreground"));host.get().addView(content,new FrameLayout.LayoutParams(-1,-1));}
       root.set(content);assertEquals(4,content.getChildCount());assertTrue(content.getChildAt(0) instanceof SurfaceView);assertEquals("com.itsaky.androidide.inflater.internal.ui.DesignerTextureView",content.getChildAt(1).getClass().getName());assertTrue(content.getChildAt(2) instanceof VideoView);QuickContactBadge badge=(QuickContactBadge)content.getChildAt(3);assertFalse(badge.hasOnClickListeners());assertFalse(badge.performClick());assertNotNull(badge.getDrawable());assertEquals(ImageView.ScaleType.CENTER_INSIDE,badge.getScaleType());assertNull(content.getChildAt(1).getBackground());assertNull(content.getChildAt(1).getForeground());
       if(!system){tap(badge);assertEquals("3",selection.get());tap(content.getChildAt(1));assertEquals("1",selection.get());WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String x){return 0;}public int gravity(String x){return Gravity.START;}};assertFalse(plugin.widgets().apply(content.getChildAt(1),"background","#ff0000",values));assertTrue(plugin.widgets().apply(content.getChildAt(1),"alpha","0.5",values));assertEquals(0.5f,content.getChildAt(1).getAlpha(),0f);}
       for(int i:new int[]{0,2}){SurfaceView surface=(SurfaceView)content.getChildAt(i);surfaces.add(surface);surface.getHolder().addCallback(new SurfaceHolder.Callback(){public void surfaceCreated(SurfaceHolder h){available.incrementAndGet();}public void surfaceChanged(SurfaceHolder h,int f,int w,int hgt){}public void surfaceDestroyed(SurfaceHolder h){destroyed.incrementAndGet();}});}
       ((TextureView)content.getChildAt(1)).setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture s,int w,int h){textures.add(s);textureAvailable.incrementAndGet();}public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture s,int w,int h){}public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture s){textureDestroyed.incrementAndGet();return true;}public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture s){}});
      }catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());
      int expected=system?4:2,tex=system?2:1;waitFor(()->available.get()==expected&&textureAvailable.get()==tex);InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{assertTrue(root.get().isHardwareAccelerated());for(SurfaceView s:surfaces)assertTrue(s.getHolder().getSurface().isValid());host.get().removeAllViews();});waitFor(()->destroyed.get()==expected&&textureDestroyed.get()==tex);InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{for(SurfaceView s:surfaces)assertFalse(s.getHolder().getSurface().isValid());for(android.graphics.SurfaceTexture t:textures)assertTrue(t.isReleased());});surfaces.clear();
     }
    }finally{deleteOwnTree(work);}
    cache(app,"ide-graphics-widgets-engine.json",new JSONObject().put("status","passed").put("editable_and_system_frontends",true).put("actual_hardware_window",true).put("surface_created_destroyed",available.get()).put("surface_texture_created_released",textureAvailable.get()).put("original_designer_texture_class",true).put("contact_listener_absent_no_launch",true).put("pinned_original_icon_vectormaster",true).put("unsupported_texture_fields_preserved_warned",true).put("project_media_not_claimed",true).put("resource_archive_compilations",1).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
   }finally{scenario.onActivity(a->dialog.get().dismiss());}
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);deleteOwnTree(project);}
 }
 @Test(timeout=240000) public void graphicsLeavesSelectRecreateAndApplyOnce()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-graphics-widgets-"+UUID.randomUUID());assertTrue(project.mkdir());File layout=new File(project,"res/layout/graphics.xml");assertTrue(layout.getParentFile().mkdirs());String xml=XML;Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitGraphics(4);
    onView(isRoot()).inRoot(isDialog()).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,view->{View texture=findTexture(view);assertNotNull(texture);Matrix matrix=new Matrix();texture.transformMatrixToGlobal(matrix);float[] point={texture.getWidth()/2f,texture.getHeight()/2f};matrix.mapPoints(point);return point;},androidx.test.espresso.action.Press.FINGER));onView(withContentDescription("layout-node:1")).inRoot(isDialog()).check(matches(withText(containsString("✓"))));scenario.recreate();awaitGraphics(4);
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("QuickContactBadge")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitGraphics(5);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitGraphics(4);
    onView(withContentDescription("layout-node:1")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:alpha"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("0.5"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitGraphics(4);scenario.recreate();awaitGraphics(4);onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{assertEquals(0.5f,findTexture(v).getAlpha(),0f);});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("alpha=\"0.5\"")){after.set(text);return true;}return false;});IdeLayoutDocument model=new IdeLayoutDocument(after.get());assertEquals(5,model.items().size());for(org.w3c.dom.Element child:IdeLayoutDocument.children(model.element("")))assertTrue(IdeLayoutDocument.children(child).isEmpty());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-graphics-widgets-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("texture_alpha_and_recreation",true).put("single_editor_history",true).put("generated_children_not_xml",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static View findTexture(View view){if(view instanceof TextureView)return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=findTexture(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 private static void awaitGraphics(int children){long end=SystemClock.elapsedRealtime()+60000;AtomicBoolean found=new AtomicBoolean();AtomicReference<String> state=new AtomicReference<>("");while(SystemClock.elapsedRealtime()<end){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{if(e!=null)throw e;TextView status=v.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());View loading=v.getRootView().findViewById(R.id.ide_designer_drawings);if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)v;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup root=(ViewGroup)canvas.getChildAt(0);if(root.getChildCount()!=children||!(root.getChildAt(1) instanceof TextureView))return;assertTrue(root.getChildAt(0) instanceof SurfaceView);assertFalse(root.getChildAt(3).hasOnClickListeners());found.set(true);});if(found.get())return;SystemClock.sleep(100);}fail("Graphics plugin not ready: "+state.get());}
 private interface Ready{boolean value();}private static void waitFor(Ready ready){long end=SystemClock.elapsedRealtime()+20000;while(SystemClock.elapsedRealtime()<end){if(ready.value())return;SystemClock.sleep(50);}fail("Surface lifecycle timed out");}
 private static final String XML="<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><SurfaceView android:layout_width='120dp' android:layout_height='80dp'/><TextureView android:layout_width='120dp' android:layout_height='80dp' android:background='#123456' android:foreground='#abcdef'/><VideoView android:layout_width='120dp' android:layout_height='80dp'/><QuickContactBadge android:layout_width='48dp' android:layout_height='48dp' android:src='@android:drawable/ic_menu_info_details' android:scaleType='centerInside'/></LinearLayout>";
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
