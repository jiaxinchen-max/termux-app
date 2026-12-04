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
public class IdeCollectionsUiTest {
 @Test(timeout=180000) public void pinnedCollectionAdaptersMatchSdkControlsAndResourceArrays()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"collection-engine-"+UUID.randomUUID());assertTrue(project.mkdir());long started=SystemClock.elapsedRealtime();
  try{
   copy(test,"layout-source-sets/expected/res",new File(project,"res"));copy(test,"editable-images/res/drawable",new File(project,"res/drawable"));copy(test,"collections/res",new File(project,"res"));File layout=new File(project,"res/layout/ac_ltr.xml");String original=read(layout);IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(original,original));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);
   for(int density:new int[]{160,320}){
    String direction=density==160?"ltr":"rtl";Configuration profile=IdeLayoutConfigurations.profile(app);profile.densityDpi=density;profile.setLocale(density==160?Locale.ENGLISH:Locale.CHINA);IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),profile);
    try(IdeEditableImages image=IdeEditableImages.prepare(app,receipt,plugin.layouts(),null,"",profile)){
     AtomicReference<Throwable> error=new AtomicReference<>();String xml=read(new File(project,"res/layout/ac_"+direction+".xml"));InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
      Context c=new android.view.ContextThemeWrapper(app.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar),r=rtlReference(new android.view.ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar));
      IdeLayoutPreview renderer=new IdeLayoutPreview(c,resources,"",plugin,image.images,p->{},(p,v)->{},(p,i)->{});ViewGroup actual=(ViewGroup)renderer.render(new IdeLayoutDocument(xml)),expected=(ViewGroup)LayoutInflater.from(r).inflate(test.getResources().getIdentifier("ac_"+direction,"layout",test.getPackageName()),null);actual.setForeground(null);
      String[] entries=r.getResources().getStringArray(r.getResources().getIdentifier("ac_entries","array",test.getPackageName()));assertArrayEquals(entries,image.images.stringArray("@array/ac_entries"));assertEquals(density==160?"English":"Red",entries[0]);
      ArrayAdapter<String> spinnerRows=new ArrayAdapter<>(r,android.R.layout.simple_list_item_1,entries);spinnerRows.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);((Spinner)expected.getChildAt(0)).setAdapter(spinnerRows);((GridView)expected.getChildAt(2)).setAdapter(new ArrayAdapter<String>(r,android.R.layout.simple_list_item_1,new String[]{"Item 0","Item 1","Item 2"}));
      measureRoot(actual);measureRoot(expected);assertTrue(renderer.warnings.toString(),renderer.warnings.isEmpty());assertFalse(renderer.requiresDrawablePlugin);assertTrue(renderer.usesImageArchive);assertEquals(3,actual.getChildCount());assertEquals(direction.equals("rtl")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR,actual.getLayoutDirection());assertEquals(actual.getLayoutDirection(),expected.getLayoutDirection());
      for(int i=0;i<3;i++){
       AdapterView a=(AdapterView)actual.getChildAt(i),e=(AdapterView)expected.getChildAt(i);String label=density+"/"+direction+"/"+i;assertEquals(label,e.getCount(),a.getCount());assertEquals(label,e.getWidth(),a.getWidth());assertEquals(label,e.getHeight(),a.getHeight());assertEquals(label,e.getChildCount(),a.getChildCount());assertFalse(a.isFocusable());assertFalse(a.isSaveEnabled());assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS,a.getDescendantFocusability());assertArrayEquals(label+" expected="+geometry(e)+" actual="+geometry(a),imagePixels(e),imagePixels(a));
       for(int j=0;j<a.getCount();j++)assertEquals(e.getItemAtPosition(j),a.getItemAtPosition(j));
      }
      ListView list=(ListView)actual.getChildAt(1);assertEquals(3,list.getDividerHeight());assertEquals(AbsListView.CHOICE_MODE_SINGLE,list.getChoiceMode());assertEquals(AbsListView.TRANSCRIPT_MODE_NORMAL,list.getTranscriptMode());assertEquals(3,((GridView)actual.getChildAt(2)).getNumColumns());
      assertEquals(0,image.images.stringArray("@array/ac_empty").length);try{image.images.stringArray("@array/ac_large");fail("Oversized array accepted");}catch(IOException correct){assertTrue(correct.getMessage().contains("Array entry limit"));}
      WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return Float.parseFloat(raw.substring(0,raw.length()-2));}public int gravity(String raw){return Gravity.CENTER;}public Drawable drawable(String raw){try{return raw.equals("@null")?null:image.images.drawable(raw);}catch(Exception ex){throw new IllegalArgumentException(ex);}}public String[] stringArray(String raw){try{return image.images.stringArray(raw);}catch(IOException ex){throw new IllegalArgumentException(ex);}}};
      assertTrue(plugin.widgets().apply((View)actual.getChildAt(0),"entries","@array/ac_empty",values));assertEquals(0,((Spinner)actual.getChildAt(0)).getCount());assertTrue(plugin.widgets().apply(list,"divider","@null",values));assertNull(list.getDivider());
      for(String[] bad:new String[][]{{"numColumns","0"},{"numColumns","129"},{"columnWidth","-1px"},{"horizontalSpacing","-1px"},{"stretchMode","unknown"}}){try{plugin.widgets().apply(actual.getChildAt(2),bad[0],bad[1],values);fail(Arrays.toString(bad));}catch(IllegalArgumentException correct){}}
      try{plugin.widgets().apply(actual.getChildAt(0),"entries","@android:array/emailAddressTypes",values);fail("Framework array allowed");}catch(IllegalArgumentException correct){}
     }catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());
    }
   }
   cache(app,"ide-collections-engine.json",new JSONObject().put("status","passed").put("strict_native_widget_comparisons",6).put("profiles",2).put("sdk_native_reference_with_original_spinner_row_layout",true).put("localized_array_and_string_references",true).put("empty_array_and_65_entry_rejection",true).put("sdk_default_grid_samples",3).put("adapter_focus_and_state_disabled",true).put("invalid_values_rejected",6).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{deleteOwnTree(project);}
 }
 @Test(timeout=240000) public void arrayOnlyPreviewRebuildsKeepsAdapterChildrenOutOfXmlAndUndoesOnce()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-collections-"+UUID.randomUUID());assertTrue(project.mkdir());copy(test,"collections/res/values",new File(project,"res/values"));copy(test,"collections/res/values-en",new File(project,"res/values-en"));File layout=new File(project,"res/layout/only.xml");assertTrue(layout.getParentFile().mkdirs());String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='320px' android:layout_height='512px' android:orientation='vertical'><Spinner android:layout_width='280px' android:layout_height='64px' android:entries='@array/ac_entries'/><ListView android:layout_width='280px' android:layout_height='224px' android:entries='@array/ac_entries'/><GridView android:layout_width='280px' android:layout_height='160px' android:numColumns='3'/></LinearLayout>";Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> oldPrefs=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);Set<String> prior=archives(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());awaitCollections(4,3);scenario.recreate();awaitCollections(4,3);
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("GridView")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());awaitCollections(4,4);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitCollections(4,3);
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:entries"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("@array/ac_empty"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitCollections(0,3);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("@array/ac_empty")){after.set(text);return true;}return false;});assertFalse(after.get().contains("Item 0"));IdeLayoutDocument document=new IdeLayoutDocument(after.get());assertEquals(4,document.items().size());for(org.w3c.dom.Element child:IdeLayoutDocument.children(document.element("")))assertTrue(IdeLayoutDocument.children(child).isEmpty());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));
   }
   Set<String> current=archives(app);current.removeAll(prior);awaitDeleted(app,current);assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-collections-ui.json",new JSONObject().put("status","passed").put("array_only_initial_load_and_recreation",true).put("palette_grid_add_undo",true).put("sdk_generated_children_absent_from_xml",true).put("entries_change_and_single_editor_undo_redo",true).put("disk_unchanged",true).put("archive_cleanup",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,oldPrefs);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static void awaitCollections(int count,int children){AtomicBoolean ready=new AtomicBoolean();AtomicReference<String> state=new AtomicReference<>();long deadline=SystemClock.elapsedRealtime()+60000;while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;View loading=view.getRootView().findViewById(R.id.ide_designer_drawings);TextView status=view.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());if(loading!=null&&loading.getVisibility()!=View.GONE)return;ViewGroup canvas=(ViewGroup)view;if(canvas.getChildCount()!=1||!(canvas.getChildAt(0) instanceof ViewGroup))return;ViewGroup root=(ViewGroup)canvas.getChildAt(0);if(root.getChildCount()!=children)return;assertEquals(count,((Spinner)root.getChildAt(0)).getCount());assertEquals(4,((ListView)root.getChildAt(1)).getCount());assertEquals(3,((GridView)root.getChildAt(2)).getCount());if(children==4)assertEquals(3,((GridView)root.getChildAt(3)).getCount());ready.set(true);});if(!ready.get())SystemClock.sleep(100);}assertTrue("Collection preview not ready: "+state.get(),ready.get());}
 private static Context rtlReference(Context base){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(base.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;return new android.content.ContextWrapper(base){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}@Override public Object getSystemService(String name){return Context.LAYOUT_INFLATER_SERVICE.equals(name)?LayoutInflater.from(getBaseContext()).cloneInContext(this):super.getSystemService(name);}};}
 private static void measureRoot(View view){view.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(512,View.MeasureSpec.EXACTLY));view.layout(0,0,320,512);}
 private static String geometry(View view){String text=view.getClass().getSimpleName()+"@"+view.getLeft()+","+view.getTop()+":"+view.getWidth()+"x"+view.getHeight()+" padding="+view.getPaddingLeft()+","+view.getPaddingTop()+","+view.getPaddingRight()+","+view.getPaddingBottom()+" dir="+view.getLayoutDirection();if(view instanceof TextView)text+=" text="+((TextView)view).getText()+" gravity="+((TextView)view).getGravity();if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)text+=" ["+geometry(((ViewGroup)view).getChildAt(i))+"]";return text;}
 private static int[] imagePixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] p=new int[view.getWidth()*view.getHeight()];bitmap.getPixels(p,0,view.getWidth(),0,0,view.getWidth(),view.getHeight());bitmap.recycle();return p;}
 private static Set<String> archives(Context app){return new HashSet<>(Arrays.asList(Optional.ofNullable(new File(app.getCacheDir(),"ide-editable-images").list()).orElse(new String[0])));}
 private static void awaitDeleted(Context app,Set<String> names){long deadline=SystemClock.elapsedRealtime()+10000;while(SystemClock.elapsedRealtime()<deadline){Set<String> current=archives(app);current.retainAll(names);if(current.isEmpty())return;SystemClock.sleep(50);}fail("Leaked collection archive: "+names);}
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
