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
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;


@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeEditableImagesUiTest {
 @Test(timeout=180000) public void sdkArchiveImagesMatchCompiledResourcesWithIndependentInstances()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"editable-image-engine-"+UUID.randomUUID());assertTrue(project.mkdir());JSONObject metrics=new JSONObject();long started=SystemClock.elapsedRealtime();
  try{
   copy(test,"layout-source-sets/expected/res",new File(project,"res"));copy(test,"editable-images/res/drawable",new File(project,"res/drawable"));File layout=new File(project,"res/layout/bi_images.xml");String xml=read(layout);Files.write(new File(project,"res/values/bi_local.xml").toPath(),"<resources><style name='Local' parent=''><item name='android:textColor'>#112233</item></style></resources>".getBytes(StandardCharsets.UTF_8));IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(xml,xml));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);
   for(int density:new int[]{160,320}){
    Configuration profile=IdeLayoutConfigurations.profile(app);profile.densityDpi=density;IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),profile);Set<String> before=archives(app);IdeEditableImages image=IdeEditableImages.prepare(app,receipt,plugin.layouts(),null,"",profile);Set<String> created=archives(app);created.removeAll(before);assertEquals(1,created.size());
    try{
     AtomicReference<Throwable> error=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
      Context actualContext=new android.view.ContextThemeWrapper(app.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar),referenceContext=new android.view.ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutPreview renderer=new IdeLayoutPreview(actualContext,resources,"",plugin,image.images,p->{},(p,v)->{},(p,i)->{});ViewGroup actual=(ViewGroup)renderer.render(new IdeLayoutDocument(xml)),reference=(ViewGroup)LayoutInflater.from(referenceContext).inflate(test.getResources().getIdentifier("bi_images","layout",test.getPackageName()),null);actual.setForeground(null);measureRoot(actual);measureRoot(reference);assertTrue(renderer.warnings.toString(),renderer.warnings.isEmpty());assertFalse(renderer.requiresDrawablePlugin);assertEquals(7,actual.getChildCount());
      for(int i=0;i<7;i++){assertEquals(reference.getChildAt(i).getWidth(),actual.getChildAt(i).getWidth());assertEquals(reference.getChildAt(i).getHeight(),actual.getChildAt(i).getHeight());assertArrayEquals("editable image "+density+" / "+i,imagePixels(reference.getChildAt(i)),imagePixels(actual.getChildAt(i)));}
      BitmapDrawable png=(BitmapDrawable)((ImageView)actual.getChildAt(0)).getDrawable();assertEquals(density==160?8:16,png.getIntrinsicWidth());assertEquals(density==160?0xff1155cc:0xff9922aa,png.getBitmap().getPixel(0,0));assertTrue(((ImageView)actual.getChildAt(2)).getDrawable() instanceof NinePatchDrawable);assertTrue(((ImageView)actual.getChildAt(6)).getDrawable() instanceof AdaptiveIconDrawable);
      android.graphics.Rect a=new android.graphics.Rect(),b=new android.graphics.Rect();((ImageView)actual.getChildAt(2)).getDrawable().getPadding(a);((ImageView)reference.getChildAt(2)).getDrawable().getPadding(b);assertEquals(b,a);assertTrue(a.left>0&&a.top>0);
      for(String name:new String[]{"ei_vector","ei_ring"}){String sample="<ImageView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='96px' android:layout_height='40px' android:scaleType='fitXY' android:src='@drawable/"+name+"'/>";IdeLayoutPreview nativeXml=new IdeLayoutPreview(actualContext,resources,"",plugin,image.images,p->{},(p,v)->{},(p,i)->{});View aView=nativeXml.render(new IdeLayoutDocument(sample));aView.setForeground(null);ImageView eView=new ImageView(referenceContext);eView.setScaleType(ImageView.ScaleType.FIT_XY);eView.setImageResource(test.getResources().getIdentifier(name,"drawable",test.getPackageName()));for(View view:new View[]{aView,eView}){view.measure(View.MeasureSpec.makeMeasureSpec(96,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(40,View.MeasureSpec.EXACTLY));view.layout(0,0,96,40);}assertTrue(nativeXml.warnings.toString(),nativeXml.warnings.isEmpty());assertArrayEquals("native XML "+name+" / "+density,imagePixels(eView),imagePixels(aView));}
      Drawable one=image.images.drawable("@drawable/bi_png"),two=image.images.drawable("@drawable/bi_png");assertNotSame(one,two);one.setAlpha(31);assertEquals(255,two.getAlpha());
      String local=xml.replaceFirst("android:src=","android:theme='@style/Local' android:src=");IdeLayoutPreview themed=new IdeLayoutPreview(actualContext,resources,"",plugin,image.images,p->{},(p,v)->{},(p,i)->{});ViewGroup restricted=(ViewGroup)themed.render(new IdeLayoutDocument(local));assertTrue(themed.warnings.toString(),themed.warnings.toString().contains(app.getString(R.string.ide_designer_images_local_theme)));
     }catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());
    }finally{image.close();}
    try{image.images.drawable("@drawable/bi_png");fail("Closed archive still readable");}catch(IOException expected){assertTrue(expected.getMessage().contains("closed"));}awaitDeleted(app,created);
   }
   assertEquals(xml,read(layout));metrics.put("status","passed").put("profiles",2).put("strict_native_widget_pixel_comparisons",18).put("nonuniform_group_stroke_clip_vector_and_ring_radial",true).put("png_density_and_colors",true).put("jpeg_webp_nine_patch_tile_mipmap_adaptive",true).put("drawable_instances_isolated",true).put("local_theme_binary_explicitly_rejected",true).put("closed_facade_rejects_reads",true).put("archive_files_removed",true).put("elapsed_ms",SystemClock.elapsedRealtime()-started);cache(app,"ide-editable-images-engine.json",metrics.toString(2));
  }finally{deleteOwnTree(project);}
 }
 @Test(timeout=240000) public void editableCanvasReloadsImagesAfterRecreationAndPreservesOneEditorUndo()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-editable-images-"+UUID.randomUUID());assertTrue(project.mkdir());IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);Set<String> archivesBefore=archives(app);long started=SystemClock.elapsedRealtime();
  try{
   copy(test,"layout-source-sets/expected/res",new File(project,"res"));File layout=new File(project,"res/layout/bi_images.xml");String xml=read(layout);AtomicReference<String> after=new AtomicReference<>();Configuration profile=IdeLayoutConfigurations.profile(app);AtomicReference<View> reference=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{Context c=new android.view.ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar);reference.set(LayoutInflater.from(c).inflate(test.getResources().getIdentifier("bi_images","layout",test.getPackageName()),null));});
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitImages(reference.get(),true);
    scenario.recreate();awaitImages(reference.get(),true);scenario.recreate();scenario.recreate();awaitImages(reference.get(),true);
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:src"));onView(withText(app.getString(R.string.ide_designer_choose_value))).inRoot(isDialog()).perform(click());onData(equalTo("@mipmap/bi_icon")).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitImages(reference.get(),false);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.indexOf("@mipmap/bi_icon")<text.indexOf("@drawable/bi_tile")){after.set(text);return true;}return false;});assertNotNull(after.get());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   Set<String> remaining=archives(app);remaining.removeAll(archivesBefore);awaitDeleted(app,remaining);assertEquals(before,jobs.read());assertEquals(xml,read(layout));JSONObject metrics=new JSONObject().put("status","passed").put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("actual_editable_images",7).put("recreation_auto_reload",true).put("rapid_recreation_and_archive_cleanup",true).put("source_picker_binds_existing_archive",true).put("single_editor_undo_redo",true).put("disk_unchanged",true).put("archive_cleanup",true).put("new_syncs",0).put("new_gradle_builds",0);cache(app,"ide-editable-images-ui.json",metrics.toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void awaitImages(View reference,boolean compare){AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.elapsedRealtime()+60000;while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View loading=view.getRootView().findViewById(R.id.ide_designer_drawings);if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup images=(ViewGroup)canvas.getChildAt(0);if(images.getChildCount()!=7)return;for(int i=0;i<7;i++)if(!(images.getChildAt(i) instanceof ImageView)||((ImageView)images.getChildAt(i)).getDrawable()==null)return;if(compare){images.setForeground(null);measureRoot(images);measureRoot(reference);for(int i=0;i<7;i++)assertArrayEquals("actual canvas "+i,imagePixels(((ViewGroup)reference).getChildAt(i)),imagePixels(images.getChildAt(i)));}ready.set(true);});if(!ready.get())SystemClock.sleep(100);}assertTrue("Editable images not ready",ready.get());}
 private static void measureRoot(View view){view.measure(View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY));view.layout(0,0,240,240);}
 private static int[] imagePixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] pixels=new int[view.getWidth()*view.getHeight()];bitmap.getPixels(pixels,0,view.getWidth(),0,0,view.getWidth(),view.getHeight());bitmap.recycle();return pixels;}
 private static Set<String> archives(Context app){File root=new File(app.getCacheDir(),"ide-editable-images");return new HashSet<>(Arrays.asList(Optional.ofNullable(root.list()).orElse(new String[0])));}
 private static void awaitDeleted(Context app,Set<String> names){long deadline=SystemClock.elapsedRealtime()+10000;while(SystemClock.elapsedRealtime()<deadline){Set<String> current=archives(app);current.retainAll(names);if(current.isEmpty())return;SystemClock.sleep(50);}fail("Editable image task leaked: "+names);}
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
