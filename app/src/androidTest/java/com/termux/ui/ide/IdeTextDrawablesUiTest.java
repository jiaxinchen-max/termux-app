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
public class IdeTextDrawablesUiTest {
 @Test(timeout=180000) public void originalTextHandlersMatchSdkXmlForBothDirections()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"text-drawable-engine-"+UUID.randomUUID());assertTrue(project.mkdir());long started=SystemClock.elapsedRealtime();int comparisons=0;
  try{
   copy(test,"layout-source-sets/expected/res",new File(project,"res"));copy(test,"text-drawables/res/layout",new File(project,"res/layout"));copy(test,"editable-images/res/drawable",new File(project,"res/drawable"));
   File layout=new File(project,"res/layout/td_ltr.xml");String original=read(layout);IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(original,original));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);
   for(int density:new int[]{160,320}){
    Configuration profile=IdeLayoutConfigurations.profile(app);profile.densityDpi=density;IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),profile);
    try(IdeEditableImages image=IdeEditableImages.prepare(app,receipt,plugin.layouts(),null,"",profile)){
     for(String direction:new String[]{"ltr","rtl"}){
      String xml=read(new File(project,"res/layout/td_"+direction+".xml"));AtomicReference<Throwable> error=new AtomicReference<>();
      InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
       Context c=new android.view.ContextThemeWrapper(app.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar),r=rtlReference(new android.view.ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar));
       IdeLayoutPreview renderer=new IdeLayoutPreview(c,resources,"",plugin,image.images,p->{},(p,v)->{},(p,i)->{});ViewGroup actual=(ViewGroup)renderer.render(new IdeLayoutDocument(xml)),expected=(ViewGroup)LayoutInflater.from(r).inflate(test.getResources().getIdentifier("td_"+direction,"layout",test.getPackageName()),null);actual.setForeground(null);measureRoot(actual);measureRoot(expected);assertTrue(renderer.warnings.toString(),renderer.warnings.isEmpty());assertTrue(renderer.usesImageArchive);assertFalse(renderer.requiresDrawablePlugin);assertEquals(7,actual.getChildCount());assertEquals(direction.equals("rtl")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR,actual.getLayoutDirection());assertEquals(actual.getLayoutDirection(),expected.getLayoutDirection());
       for(int i=0;i<7;i++){
        TextView a=(TextView)actual.getChildAt(i),e=(TextView)expected.getChildAt(i);String label=density+"/"+direction+"/"+i;
        assertEquals(label+" left padding",e.getCompoundPaddingLeft(),a.getCompoundPaddingLeft());assertEquals(label+" right padding",e.getCompoundPaddingRight(),a.getCompoundPaddingRight());assertEquals(label+" top padding",e.getCompoundPaddingTop(),a.getCompoundPaddingTop());assertEquals(label+" bottom padding",e.getCompoundPaddingBottom(),a.getCompoundPaddingBottom());
        assertArrayEquals(label,imagePixels(e),imagePixels(a));
       }
       TextView links=(TextView)actual.getChildAt(5);assertEquals(3,links.getAutoLinkMask());assertFalse(links.getLinksClickable());assertFalse(links.isFocusable());assertFalse(links.isFocusableInTouchMode());assertFalse(links.isSaveEnabled());assertEquals(2,((android.text.Spanned)links.getText()).getSpans(0,links.length(),android.text.style.URLSpan.class).length);assertEquals(-1,((TextView)actual.getChildAt(6)).getMarqueeRepeatLimit());
       WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return 3;}public int gravity(String raw){return Gravity.START;}public Drawable drawable(String raw){try{return raw.equals("@null")?null:image.images.drawable(raw);}catch(Exception ex){throw new IllegalArgumentException(ex);}}};
       TextView clear=new TextView(c);assertTrue(plugin.widgets().apply(clear,"drawableStart","@drawable/bi_png",values));assertNotNull(clear.getCompoundDrawablesRelative()[0]);assertTrue(plugin.widgets().apply(clear,"drawableStart","@null",values));assertNull(clear.getCompoundDrawablesRelative()[0]);
       TextView isolated=new TextView(c);plugin.widgets().apply(clear,"drawableLeft","@drawable/bi_png",values);plugin.widgets().apply(isolated,"drawableLeft","@drawable/bi_png",values);assertNotSame(clear.getCompoundDrawables()[0],isolated.getCompoundDrawables()[0]);clear.getCompoundDrawables()[0].setAlpha(31);assertEquals(255,isolated.getCompoundDrawables()[0].getAlpha());
       for(String[] bad:new String[][]{{"autoLink","unknown"},{"autoLink","web||email"},{"linksClickable","yes"},{"marqueeRepeatLimit","-2"},{"marqueeRepeatLimit","10001"},{"drawableLeft","@other:drawable/icon"}}){try{plugin.widgets().apply(clear,bad[0],bad[1],values);fail(Arrays.toString(bad));}catch(IllegalArgumentException correct){}}
      }catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());comparisons+=7;
     }
    }
   }
   cache(app,"ide-text-drawables-engine.json",new JSONObject().put("status","passed").put("strict_native_textview_comparisons",comparisons).put("densities",2).put("directions",2).put("absolute_relative_mixed_and_null",true).put("framework_icon",true).put("link_spans_without_preview_focus",true).put("marquee_forever",true).put("independent_drawables",true).put("invalid_values_rejected",6).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{deleteOwnTree(project);}
 }
 @Test(timeout=240000) public void frameworkOnlyArchiveReloadsAndCompoundEditIsOneUndo()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-text-drawable-"+UUID.randomUUID());assertTrue(project.mkdir());File layout=new File(project,"res/layout/only.xml");assertTrue(layout.getParentFile().mkdirs());String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='320px' android:layout_height='64px'><TextView android:layout_width='320px' android:layout_height='64px' android:text='Framework icon' android:drawableStart='@android:drawable/ic_menu_add'/></LinearLayout>";Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);Set<String> archivesBefore=archives(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitIcon(true);
    scenario.recreate();awaitIcon(true);
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:drawableStart"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("@null"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitIcon(false);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("@null")){after.set(text);return true;}return false;});assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   Set<String> current=archives(app);current.removeAll(archivesBefore);awaitDeleted(app,current);assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-text-drawables-ui.json",new JSONObject().put("status","passed").put("framework_only_first_load",true).put("recreation_auto_reload",true).put("compound_edit_single_undo_redo",true).put("disk_unchanged",true).put("archive_cleanup",true).put("new_gradle_builds",0).put("new_syncs",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static Context rtlReference(Context base){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(base.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;return new android.content.ContextWrapper(base){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}@Override public Object getSystemService(String name){return Context.LAYOUT_INFLATER_SERVICE.equals(name)?LayoutInflater.from(getBaseContext()).cloneInContext(this):super.getSystemService(name);}};}
 private static void awaitIcon(boolean present){AtomicReference<String> state=new AtomicReference<>("not sampled");AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.elapsedRealtime()+60000;while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View loading=view.getRootView().findViewById(R.id.ide_designer_drawings);TextView status=view.getRootView().findViewById(R.id.ide_designer_status);state.set("loading="+(loading==null?null:loading.getVisibility())+" status="+(status==null?null:status.getText()));if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup root=(ViewGroup)canvas.getChildAt(0);if(root.getChildCount()!=1||!(root.getChildAt(0) instanceof TextView))return;TextView text=(TextView)root.getChildAt(0);Drawable icon=text.getCompoundDrawablesRelative()[0];assertEquals(present,icon!=null);if(icon!=null)assertTrue(icon.getBounds().width()>0);ready.set(true);});if(!ready.get())SystemClock.sleep(100);}assertTrue("Compound icon not ready: "+state.get(),ready.get());}
 private static void measureRoot(View view){view.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(448,View.MeasureSpec.EXACTLY));view.layout(0,0,320,448);}
 private static int[] imagePixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] p=new int[view.getWidth()*view.getHeight()];bitmap.getPixels(p,0,view.getWidth(),0,0,view.getWidth(),view.getHeight());bitmap.recycle();return p;}
 private static Set<String> archives(Context app){return new HashSet<>(Arrays.asList(Optional.ofNullable(new File(app.getCacheDir(),"ide-editable-images").list()).orElse(new String[0])));}
 private static void awaitDeleted(Context app,Set<String> names){long deadline=SystemClock.elapsedRealtime()+10000;while(SystemClock.elapsedRealtime()<deadline){Set<String> current=archives(app);current.retainAll(names);if(current.isEmpty())return;SystemClock.sleep(50);}fail("Leaked image archive: "+names);}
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
