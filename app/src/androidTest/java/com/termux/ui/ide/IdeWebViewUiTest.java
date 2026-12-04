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


@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=31)
public class IdeWebViewUiTest {
 @Test(timeout=180000) public void aNativeArchiveFirstInitializesWebViewAndReleasesEveryOwnedViewport()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File work=new File(app.getCacheDir(),"webview-engine-"+UUID.randomUUID());assertTrue(work.mkdir());long start=SystemClock.elapsedRealtime();boolean enabled=IdePreference.isEnabled(app);SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();IdePreference.setEnabled(app,true);
  try{copy(test,"webview/res",new File(work,"res"));String xml=read(new File(work,"res/layout/wv_main.xml"));IdeToolchain tools=new IdeToolchain(app);Map<String,String> files=new HashMap<>();files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",xml);files.put("values/probe.xml","<resources><color name='accent'>#ff123456</color><string-array name='items'><item>one</item><item>two</item></string-array><style name='Preview' parent='android:style/Theme.Material.Light.NoActionBar'><item name='android:colorAccent'>@color/accent</item></style></resources>");files.put("drawable/probe.xml","<shape xmlns:android='http://schemas.android.com/apk/res/android'><size android:width='10dp' android:height='6dp'/><solid android:color='?android:attr/colorAccent'/></shape>");File valid=new File(work,"valid");assertTrue(valid.mkdir());File archive=plugin.layouts().compile(valid,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
   // Open and close both profile facades before the first WebView provider initialization.
   for(int density:new int[]{160,320}){Configuration config=IdeLayoutConfigurations.profile(app);config.densityDpi=density;LayoutArchivePlugin.Images images=plugin.layouts().openImages(app,archive,"@style/Preview",config);try{AtomicReference<Throwable> error=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{assertArrayEquals(new String[]{"one","two"},images.stringArray("@array/items"));Drawable d=images.drawable("@drawable/probe");assertEquals(density/16,d.getIntrinsicWidth());assertEquals(density*6/160,d.getIntrinsicHeight());d.setBounds(0,0,10,10);Bitmap b=Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888);d.draw(new Canvas(b));assertEquals(0xff123456,b.getPixel(5,5));b.recycle();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}finally{images.close();}}
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){AtomicReference<android.app.Dialog> window=new AtomicReference<>();AtomicReference<FrameLayout> host=new AtomicReference<>();scenario.onActivity(activity->{android.app.Dialog d=new android.app.Dialog(activity);FrameLayout h=new FrameLayout(activity);d.setContentView(h);d.show();d.getWindow().setLayout(-1,-1);window.set(d);host.set(h);});AtomicReference<android.webkit.WebView> nativeWeb=new AtomicReference<>();
    try{main(()->{assertEquals(0,live(plugin));View root=plugin.layouts().inflate(app,archive,"@style/Preview",IdeLayoutConfigurations.profile(app));host.get().addView(root,new FrameLayout.LayoutParams(-1,-1));android.webkit.WebView web=findWeb(root);assertNotNull(web);nativeWeb.set(web);checkBlank(web);assertEquals(1,live(plugin));assertTrue(web.getChildAt(0).getLayoutParams() instanceof AbsoluteLayout.LayoutParams);assertTrue(((AbsoluteLayout.LayoutParams)web.getChildAt(0).getLayoutParams()).x>0);});InstrumentationRegistry.getInstrumentation().waitForIdleSync();main(()->{assertTrue(nativeWeb.get().isAttachedToWindow());assertTrue(nativeWeb.get().isHardwareAccelerated());IdeLayoutPreview.clear(host.get(),plugin);assertTrue(released(nativeWeb.get()));assertNull(nativeWeb.get().getParent());assertEquals(0,live(plugin));plugin.widgets().release(nativeWeb.get());assertEquals(0,live(plugin));});
     // Editable SDK WebView uses original inherited adapters and native overlay coordinates.
     main(()->{AtomicReference<String> selection=new AtomicReference<>(),drag=new AtomicReference<>();IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview renderer=new IdeLayoutPreview(app,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin,selection::set,(p,v)->drag.set(p),(p,i)->{});View root=renderer.render(model);host.get().addView(root,new FrameLayout.LayoutParams(-1,-1));measureRoot(root);android.webkit.WebView web=findWeb(root);checkBlank(web);assertFalse(web.getClipToPadding());assertTrue(renderer.warnings.toString().contains("blank SDK viewport"));View child=web.getChildAt(0);input(web,child.getLeft()+child.getWidth()/2f,child.getTop()+child.getHeight()/2f,false);assertEquals("0/0",selection.get());input(web,web.getWidth()-5,web.getHeight()-5,false);assertEquals("0",selection.get());input(web,web.getWidth()-5,web.getHeight()-5,true);assertEquals("0",drag.get());assertEquals(xml,model.xml());WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String s){return 0;}public int gravity(String s){return Gravity.START;}};assertTrue(plugin.widgets().apply(web,"alpha","0.5",values));assertEquals(0.5f,web.getAlpha(),0f);IdeLayoutPreview.clear(host.get(),plugin);assertTrue(released(web));assertEquals(0,live(plugin));
      List<android.webkit.WebView> acquired=new ArrayList<>();WidgetPlugin delegate=plugin.widgets();DrawablePlugin failing=new DrawablePlugin(){public int protocol(){return 1;}public Drawable vector(String x){return null;}public WidgetPlugin widgets(){return new WidgetPlugin(){public String[] attributes(String tag){return delegate.attributes(tag);}public View create(Context c,String tag){if(!acquired.isEmpty())throw new IllegalStateException("second widget probe failure");View v=delegate.create(c,tag);acquired.add((android.webkit.WebView)v);return v;}public boolean apply(View v,String n,String val,Values values){return delegate.apply(v,n,val,values);}public void release(View v){delegate.release(v);}};}};try{new IdeLayoutPreview(app,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",failing,p->{},(p,v)->{},(p,i)->{}).render(new IdeLayoutDocument("<LinearLayout><WebView/><WebView/></LinearLayout>"));fail("construction failure expected");}catch(IllegalArgumentException correct){assertTrue(correct.getCause() instanceof IllegalStateException);}assertEquals(1,acquired.size());assertTrue(released(acquired.get(0)));assertEquals(0,live(plugin));});
     Map<String,String> partial=Collections.singletonMap("layout/"+LayoutArchivePlugin.ROOT+".xml","<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent'><WebView android:layout_width='80dp' android:layout_height='60dp'/><TextView android:layout_width='20dp' android:layout_height='20dp' android:textSize='2000sp'/></LinearLayout>");File partialDirectory=new File(work,"partial");assertTrue(partialDirectory.mkdir());File broken=plugin.layouts().compile(partialDirectory,partial,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));main(()->{assertEquals(0,live(plugin));try{plugin.layouts().inflate(app,broken,"",IdeLayoutConfigurations.profile(app));fail("oversized native text expected");}catch(IOException expected){assertTrue(chain(expected),chain(expected).contains("text size limit"));}assertEquals(0,live(plugin));});
    }finally{scenario.onActivity(a->{IdeLayoutPreview.clear(host.get(),plugin);window.get().dismiss();});}
   }
   // Guards still reject code and package/SDK substitutions without PackageArchiveInfo.
   for(String kind:new String[]{"code","package","sdk"}){File manifest=new File(work,"valid/AndroidManifest.xml"),bad=new File(work,"bad-"+kind+".apk");String pkg=kind.equals("package")?"com.termux.ide.wrong":LayoutArchivePlugin.PACKAGE;String manifestXml="<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='"+pkg+"'><uses-sdk android:minSdkVersion='26' android:targetSdkVersion='"+(kind.equals("sdk")?"33":"34")+"'/><application android:hasCode='"+kind.equals("code")+"'/></manifest>";Files.write(manifest.toPath(),manifestXml.getBytes(StandardCharsets.UTF_8));link(tools,app,manifest,new File(work,"valid/compiled.zip"),bad);try{plugin.layouts().openImages(app,bad,"",IdeLayoutConfigurations.profile(app));fail(kind);}catch(IOException expected){assertTrue(chain(expected),chain(expected).contains(kind.equals("code")?"application code":kind.equals("package")?"package":"manifest SDK"));}}
   File dex=new File(work,"bad-dex.apk");try(java.util.zip.ZipFile z=new java.util.zip.ZipFile(archive);java.util.zip.ZipOutputStream out=new java.util.zip.ZipOutputStream(new FileOutputStream(dex))){for(Enumeration<? extends java.util.zip.ZipEntry> entries=z.entries();entries.hasMoreElements();){java.util.zip.ZipEntry e=entries.nextElement();out.putNextEntry(new java.util.zip.ZipEntry(e.getName()));try(InputStream in=z.getInputStream(e)){byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);}out.closeEntry();}out.putNextEntry(new java.util.zip.ZipEntry("classes2.dex"));out.write(new byte[]{100,101,120,10});out.closeEntry();}try{plugin.layouts().openImages(app,dex,"",IdeLayoutConfigurations.profile(app));fail("secondary dex accepted");}catch(IOException expected){assertTrue(chain(expected),chain(expected).contains("resource-only"));}
   cache(app,"ide-webview-engine.json",new JSONObject().put("status","passed").put("native_archive_first_provider_initialization",true).put("image_array_theme_density_profiles_before_webview",2).put("actual_hardware_window",true).put("sdk_webview_no_page_requested",true).put("instance_settings_and_navigation_restricted",true).put("native_overlay_parent_child_selection_and_drag",true).put("sdk_destroy_and_idempotence",true).put("editable_partial_construction_disposed",true).put("native_partial_inflation_disposed",true).put("live_plugin_viewports_at_end",0).put("invalid_manifest_and_dex_rejections",4).put("resource_snapshot_compilations",2).put("extra_manifest_validation_links",3).put("elapsed_ms",SystemClock.elapsedRealtime()-start).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);deleteOwnTree(work);}
 }
 private interface Checked{void run()throws Exception;}private static void main(Checked action)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{action.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
 private static int live(DrawablePlugin p)throws Exception{return ((Number)p.widgets().getClass().getMethod("liveWebViewCount").invoke(null)).intValue();}
 private static boolean released(android.webkit.WebView view)throws Exception{return (Boolean)view.getClass().getMethod("isPreviewReleased").invoke(view);}
 private static void checkBlank(android.webkit.WebView web)throws Exception{assertNull(web.getUrl());assertFalse(released(web));assertFalse(web.isFocusable());assertFalse(web.isSaveEnabled());android.webkit.WebSettings s=web.getSettings();assertFalse(s.getJavaScriptEnabled());assertFalse(s.getAllowFileAccess());assertFalse(s.getAllowContentAccess());assertTrue(s.getBlockNetworkLoads());assertTrue(s.getBlockNetworkImage());assertFalse(s.getDomStorageEnabled());assertFalse(s.getDatabaseEnabled());assertFalse(s.supportMultipleWindows());}
 private static android.webkit.WebView findWeb(View v){if(v instanceof android.webkit.WebView)return(android.webkit.WebView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){android.webkit.WebView w=findWeb(((ViewGroup)v).getChildAt(i));if(w!=null)return w;}return null;}
 private static String chain(Throwable t){StringBuilder s=new StringBuilder();for(;t!=null;t=t.getCause())s.append(t).append('\n');return s.toString();}
 private static void input(View v,float x,float y,boolean drag){long time=SystemClock.uptimeMillis();for(int a:drag?new int[]{0,2,1}:new int[]{0,1}){MotionEvent e=MotionEvent.obtain(time,time+(a==0?0:400),a,x,y,0);v.dispatchTouchEvent(e);e.recycle();}}
 private static void link(IdeToolchain tools,Context app,File manifest,File flat,File output)throws Exception{ProcessBuilder builder=new ProcessBuilder(tools.aapt2.getPath(),"link","-I",new File(tools.sdk,"platforms/android-34/android.jar").getPath(),"--manifest",manifest.getPath(),"-o",output.getPath(),flat.getPath());builder.environment().clear();builder.environment().putAll(tools.environment(app));builder.redirectErrorStream(true);builder.redirectOutput(new File(output.getParentFile(),output.getName()+".log"));Process process=builder.start();process.getOutputStream().close();try{assertTrue(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());}finally{if(process.isAlive())process.destroyForcibly();process.waitFor();}}
 @Test(timeout=240000) public void bDesignerRefreshRecreateSystemAndCloseDestroyOnlyOwnedWebViews()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("ui-webview-"+UUID.randomUUID());assertTrue(project.mkdir());copy(test,"webview/res",new File(project,"res"));File layout=new File(project,"res/layout/wv_main.xml");String xml=read(layout);IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);AtomicReference<String> after=new AtomicReference<>();long started=SystemClock.elapsedRealtime();
  try{
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());android.webkit.WebView first=awaitWebs(1).get(0);
    onView(isRoot()).inRoot(isDialog()).perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,root->{View web=findWeb(root);assertNotNull(web);Matrix m=new Matrix();web.transformMatrixToGlobal(m);float[] point={web.getWidth()-10f,web.getHeight()-10f};m.mapPoints(point);return point;},androidx.test.espresso.action.Press.FINGER));onView(withContentDescription("layout-node:0")).inRoot(isDialog()).check(matches(withText(containsString("✓"))));main(()->assertTrue(released(first)));android.webkit.WebView beforeRotate=awaitWebs(1).get(0);scenario.recreate();awaitWebs(1);main(()->assertTrue(released(beforeRotate)));
    onView(withContentDescription("layout-node:")).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_palette)).inRoot(isDialog()).perform(click());onData(equalTo("WebView")).inRoot(isPlatformPopup()).perform(click());onView(withId(R.id.ide_designer_add)).inRoot(isDialog()).perform(click());List<android.webkit.WebView> added=awaitWebs(2);onView(withText(app.getString(R.string.ide_undo))).inRoot(isDialog()).perform(click());awaitWebs(1);main(()->{for(android.webkit.WebView w:added)assertTrue(released(w));});
    android.webkit.WebView editable=awaitWebs(1).get(0);onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());android.webkit.WebView system=awaitSystemWeb();onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());awaitWebs(1);main(()->{assertTrue(released(system));assertFalse(released(editable));});
    onView(withContentDescription("layout-node:0")).inRoot(isDialog()).perform(click());android.webkit.WebView beforeProperty=awaitWebs(1).get(0);onView(withText(app.getString(R.string.ide_designer_properties))).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_designer_attribute)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("android:alpha"));onView(withId(R.id.ide_designer_value)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText("0.5"));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());awaitWebs(1);main(()->assertTrue(released(beforeProperty)));scenario.recreate();android.webkit.WebView applied=awaitWebs(1).get(0);main(()->assertEquals(0.5f,applied.getAlpha(),0f));onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());main(()->assertTrue(released(applied)));
    await(scenario,a->{String text=editor(a.findViewById(android.R.id.content)).getText().toString();if(text.contains("alpha=\"0.5\"")){after.set(text);return true;}return false;});IdeLayoutDocument model=new IdeLayoutDocument(after.get());assertEquals(4,model.items().size());assertEquals(xml,read(layout));menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));menu(scenario,app,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(after.get()));menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());android.webkit.WebView cancelled=awaitWebs(1).get(0);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());main(()->assertTrue(released(cancelled)));
   }
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-webview-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("refresh_rotation_add_undo_destroy_previous_viewports",true).put("system_close_preserves_editable_viewport",true).put("apply_and_unchanged_cancel_destroy",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("web_alpha_and_recreation",true).put("single_editor_history",true).put("web_native_overlay_preserved",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  }finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);workspace.deleteProject(project);}
 }
 private static List<android.webkit.WebView> awaitWebs(int expected){long end=SystemClock.elapsedRealtime()+60000;List<android.webkit.WebView> result=new ArrayList<>();AtomicReference<String> state=new AtomicReference<>("");while(SystemClock.elapsedRealtime()<end){onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((v,e)->{if(e!=null)throw e;TextView status=v.getRootView().findViewById(R.id.ide_designer_status);state.set(status==null?"":status.getText().toString());View loading=v.getRootView().findViewById(R.id.ide_designer_drawings);if(loading!=null&&loading.getVisibility()!=View.GONE)return;List<android.webkit.WebView> found=new ArrayList<>();collectWebs(v,found);if(found.size()==expected){for(android.webkit.WebView web:found)try{checkBlank(web);}catch(Exception error){throw new AssertionError(error);}result.addAll(found);}});if(result.size()==expected)return result;SystemClock.sleep(100);}throw new AssertionError("Web preview not ready: "+state.get());}
 private static android.webkit.WebView awaitSystemWeb(){long end=SystemClock.elapsedRealtime()+60000;AtomicReference<android.webkit.WebView> result=new AtomicReference<>();while(SystemClock.elapsedRealtime()<end){onView(withTagValue(is((Object)"ide-system-layout-preview"))).inRoot(isDialog()).check((v,e)->{if(e!=null)throw e;android.webkit.WebView web=findWeb(v);if(web==null){List<String> messages=new ArrayList<>();texts(v,messages);String message=android.text.TextUtils.join(" | ",messages);if(!message.isEmpty()&&!message.equals(v.getContext().getString(R.string.ide_designer_system_preparing)))throw new AssertionError(message);}if(web!=null){try{checkBlank(web);}catch(Exception error){throw new AssertionError(error);}result.set(web);}});if(result.get()!=null)return result.get();SystemClock.sleep(100);}throw new AssertionError("System WebView not ready");}
 private static void texts(View root,List<String> values){if(root instanceof TextView)values.add(((TextView)root).getText().toString());if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)texts(((ViewGroup)root).getChildAt(i),values);}
 private static void collectWebs(View root,List<android.webkit.WebView> result){if(root instanceof android.webkit.WebView)result.add((android.webkit.WebView)root);if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)collectWebs(((ViewGroup)root).getChildAt(i),result);}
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
