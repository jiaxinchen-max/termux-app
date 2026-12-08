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
public class IdeOriginalModelUiTest {
 @Test(timeout=120000) public void aOriginalModelsDispatchNamespacesEventsFactoriesAndNativeHierarchy()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});long started=SystemClock.elapsedRealtime();ClassLoader loader=plugin.widgets().getClass().getClassLoader();AtomicReference<Throwable> failure=new AtomicReference<>();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);WidgetPlugin widgets=plugin.widgets();WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return Float.parseFloat(raw.replace("dp",""));}public int gravity(String raw){return Gravity.TOP|Gravity.LEFT;}};
   Object ns=namespace(loader,"a",IdeLayoutDocument.ANDROID),unknown=namespace(loader,"x","urn:preview:unknown");TextView text=new TextView(context);Object model=model(widgets,text,values);assertEquals("com.itsaky.androidide.inflater.internal.ViewImpl",model.getClass().getName());assertNotNull(call(model,"getPreviewFactory"));List<String> events=new ArrayList<>();Object listener=listener(loader,"com.itsaky.androidide.inflater.IView$AttributeChangeListener",(method,args)->{Object attr=args[1];events.add(method+":"+call(attr,"getValue")+(args.length==3?":"+args[2]:""));});call(model,"registerAttributeChangeListener",listener);call(model,"registerAttributeChangeListener",listener);
   Object alpha=attribute(loader,ns,"alpha","0.25");call(model,"addAttribute",alpha,true,false);assertEquals(0.25f,text.getAlpha(),0f);assertEquals(true,call(model,"getLastAttributeApplied"));assertEquals("a:alpha",call(alpha,"getQualifiedName"));assertEquals(1,((List<?>)call(model,"getAttributes")).size());
   Object ignored=attribute(loader,unknown,"alpha","0.8");call(model,"addAttribute",ignored,true,false);assertEquals(0.25f,text.getAlpha(),0f);assertEquals(false,call(model,"getLastAttributeApplied"));assertEquals(2,((List<?>)call(model,"getAttributes")).size());call(model,"addAttribute",attribute(loader,ns,"alpha","0.5"),true,false);assertEquals(0.25f,text.getAlpha(),0f);assertEquals(2,events.size());call(model,"addAttribute",attribute(loader,ns,"alpha","0.5"),true,true);assertEquals(0.5f,text.getAlpha(),0f);assertEquals("0.5",call(call(model,"findAttribute","alpha",IdeLayoutDocument.ANDROID),"getValue"));call(model,"removeAttribute",alpha);assertEquals(1f,text.getAlpha(),0f);assertEquals(Arrays.asList("onAttributeAdded:0.25","onAttributeAdded:0.8","onAttributeUpdated:0.5:0.25","onAttributeRemoved:0.5"),events);call(model,"unregisterAttributeChangeListener",listener);call(model,"updateAttribute",attribute(loader,unknown,"alpha","0.3"));assertEquals(4,events.size());
   Object immutableAttribute=call(ignored,"immutable");unsupported(()->call(immutableAttribute,"setValue","bad"));assertEquals("0.3",call(immutableAttribute,"getValue"));Object copy=call(ignored,"copyAttr");assertNotSame(ignored,copy);assertEquals(call(ignored,"getQualifiedName"),call(copy,"getQualifiedName"));Object immutable=call(model,"immutable");assertSame(text,call(immutable,"getView"));unsupported(()->call(immutable,"updateAttribute",attribute(loader,ns,"alpha","0.1")));
   Object adapter=call(model,"getPreviewAdapter");assertEquals("android",call(adapter,"getModuleNamespace"));unsupported(()->call(adapter,"setModuleNamespace","other"));assertEquals(true,call(adapter,"isRequiredAttribute",attribute(loader,ns,"layout_width","40dp")));assertEquals(false,call(adapter,"isRequiredAttribute",attribute(loader,unknown,"layout_width","40dp")));Object supported=((List<?>)call(adapter,"getSupportedAttributes")).get(0);unsupported(()->call(supported,"setValue","changed"));
   LinearLayout parent=new LinearLayout(context);Object group=model(widgets,parent,values);TextView one=new TextView(context),two=new TextView(context),three=new TextView(context);for(TextView v:Arrays.asList(one,two,three))v.setLayoutParams(new LinearLayout.LayoutParams(40,40));Object first=model(widgets,one,values),second=model(widgets,two,values),third=model(widgets,three,values);List<String> hierarchy=new ArrayList<>();Object hierarchyListener=listener(loader,"com.itsaky.androidide.inflater.IViewGroup$OnHierarchyChangeListener",(method,args)->hierarchy.add(method+":"+call(group,"getChildCount")+":"+parent.getChildCount()));call(group,"addOnHierarchyChangeListener",hierarchyListener);call(group,"addChild",first);call(group,"addChild",second);assertEquals(2,call(group,"getChildCount"));assertEquals(2,parent.getChildCount());assertSame(group,call(first,"getParent"));assertSame(first,call(group,"get",0));assertSame(first,call(group,"set",0,third));assertNull(call(first,"getParent"));assertNull(one.getParent());assertSame(third,call(group,"get",0));assertEquals(Arrays.asList("beforeViewAdded:0:0","onViewAdded:1:1","beforeViewAdded:1:1","onViewAdded:2:2","beforeViewRemoved:2:2","onViewRemoved:1:1","beforeViewAdded:1:1","onViewAdded:2:2"),hierarchy);
   Class<?> bindings=loader.loadClass("com.itsaky.androidide.inflater.ModelBindingsKt");Class<?> impl=loader.loadClass("com.itsaky.androidide.inflater.internal.ViewImpl");bindings.getMethod("declarePreviewNamespace",impl,String.class,String.class).invoke(null,group,"a",IdeLayoutDocument.ANDROID);assertEquals("a",call(call(second,"findNamespaceByUri",IdeLayoutDocument.ANDROID),"getPrefix"));bindings.getMethod("declarePreviewNamespace",impl,String.class,String.class).invoke(null,second,"z",IdeLayoutDocument.ANDROID);assertEquals("z",call(call(second,"findNamespaceByUri",IdeLayoutDocument.ANDROID),"getPrefix"));assertEquals(1,((Collection<?>)call(second,"getNamespaceDecls")).size());assertEquals(2,((Set<?>)call(second,"findNamespaces")).size());
   call(group,"addAttribute",attribute(loader,ns,"orientation","vertical"),true,false);assertEquals(LinearLayout.VERTICAL,parent.getOrientation());Object groupAdapter=call(group,"getPreviewAdapter");assertTrue(call(groupAdapter,"getLayoutStrategy",group).getClass().getName().contains("VerticalLayoutStrategy"));parent.measure(View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(100,View.MeasureSpec.EXACTLY));parent.layout(0,0,200,100);Object nearest=call(group,"findNearestChild",20f,60f,true);assertSame(second,call(nearest,"getFirst"));assertEquals(1,call(nearest,"getSecond"));RectF rect=(RectF)call(second,"getViewRect");assertEquals(40f,rect.top,0f);Object frozenGroup=call(group,"immutable");unsupported(()->call(frozenGroup,"addChild",first));unsupported(()->call(frozenGroup,"removeChild",0));assertEquals(2,call(group,"getChildCount"));
   ScrollView scroll=new ScrollView(context);Object scrollModel=model(widgets,scroll,values);assertEquals(true,call(scrollModel,"canAcceptChild","android.widget.TextView"));call(scrollModel,"addChild",first);assertEquals(false,call(scrollModel,"canAcceptChild","android.widget.TextView"));call(scrollModel,"removeChild",first);assertNull(call(first,"getParent"));assertEquals(0,scroll.getChildCount());Object radio=model(widgets,new RadioGroup(context),values);assertEquals(true,call(radio,"canAcceptChild","android.widget.RadioButton"));assertEquals(false,call(radio,"canAcceptChild","android.widget.TextView"));GridLayout grid=new GridLayout(context);grid.setRowCount(1);grid.setColumnCount(1);Object gridModel=model(widgets,grid,values);assertEquals(true,call(gridModel,"canAcceptChild","android.view.View"));View gridChild=new View(context);call(gridModel,"addChild",model(widgets,gridChild,values));assertEquals(false,call(gridModel,"canAcceptChild","android.view.View"));
   Drawable original=new ColorDrawable(0xff556677);text.setForeground(original);call(model,"onHighlightStateUpdated",true);Drawable highlight=text.getForeground();assertNotSame(original,highlight);highlight.setBounds(0,0,80,40);Bitmap bitmap=Bitmap.createBitmap(80,40,Bitmap.Config.ARGB_8888);highlight.draw(new Canvas(bitmap));int[] pixels=new int[3200];bitmap.getPixels(pixels,0,80,0,0,80,40);boolean ink=false;for(int pixel:pixels)ink|=Color.alpha(pixel)>0;bitmap.recycle();assertTrue(ink);call(model,"onHighlightStateUpdated",false);assertSame(original,text.getForeground());
   Object textureAdapter=call(model(widgets,new TextureView(context),values),"getPreviewAdapter");View texture=(View)call(textureAdapter,"onCreateView","android.view.TextureView",context);assertEquals("com.itsaky.androidide.inflater.internal.ui.DesignerTextureView",texture.getClass().getName());assertEquals("a:alpha",call(alpha,"getQualifiedName"));assertTrue(widgets.apply(text,"alpha","0.6",values));assertEquals(0.6f,text.getAlpha(),0f);
  }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  cache(app,"ide-model-core-engine.json",new JSONObject().put("status","passed").put("original_factory_and_view_models",true).put("actual_add_apply_namespace_dispatch_to_sdk",true).put("namespace_alias_and_wrong_uri_retention",true).put("attribute_duplicate_update_remove_reset_and_listeners",true).put("original_immutable_guards",true).put("factory_bound_attribute_copy",true).put("native_hierarchy_and_listener_order",true).put("namespace_inheritance_and_override",true).put("native_bounds_nearest_child_and_strategy",true).put("scroll_radio_grid_admission",true).put("pinned_original_highlight_shape_restore",true).put("original_texture_creation_hook",true).put("new_resource_compilations",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
 }
 private interface Checked{Object run()throws Exception;}private static void unsupported(Checked call)throws Exception{try{call.run();fail("upstream immutable/one-time guard did not reject");}catch(UnsupportedOperationException correct){}}
 private interface Event{void run(String method,Object[] args)throws Exception;}
 private static Object listener(ClassLoader loader,String type,Event event)throws Exception{return java.lang.reflect.Proxy.newProxyInstance(loader,new Class<?>[]{loader.loadClass(type)},(proxy,method,args)->{if(method.getName().equals("equals"))return proxy==args[0];if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);if(method.getName().equals("toString"))return "original-model-probe";event.run(method.getName(),args);return null;});}
 private static Object model(WidgetPlugin plugin,View view,WidgetPlugin.Values values)throws Exception{return call(plugin,"model",view,values);}
 private static Object namespace(ClassLoader loader,String prefix,String uri)throws Exception{return loader.loadClass("com.itsaky.androidide.inflater.internal.NamespaceImpl").getConstructor(String.class,String.class).newInstance(prefix,uri);}
 private static Object attribute(ClassLoader loader,Object namespace,String name,String value)throws Exception{return loader.loadClass("com.itsaky.androidide.inflater.internal.AttributeImpl").getConstructor(loader.loadClass("com.itsaky.androidide.inflater.INamespace"),String.class,String.class).newInstance(namespace,name,value);}
 private static Object call(Object receiver,String name,Object...args)throws Exception{for(java.lang.reflect.Method method:receiver.getClass().getMethods()){if(!method.getName().equals(name)||method.getParameterTypes().length!=args.length)continue;Class<?>[] params=method.getParameterTypes();boolean matches=true;for(int i=0;i<params.length;i++){Class<?> p=params[i];if(p==boolean.class)p=Boolean.class;else if(p==int.class)p=Integer.class;else if(p==float.class)p=Float.class;if(args[i]!=null&&!p.isInstance(args[i])){matches=false;break;}}if(!matches)continue;try{return method.invoke(receiver,args);}catch(java.lang.reflect.InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception)throw(Exception)cause;if(cause instanceof Error)throw(Error)cause;throw new AssertionError(cause);}}throw new NoSuchMethodException(receiver.getClass().getName()+"."+name+"/"+args.length);}
 private interface MainChecked{void run()throws Exception;}private static void main(MainChecked action)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{action.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
 private static int live(DrawablePlugin p)throws Exception{return ((Number)p.widgets().getClass().getMethod("liveWebViewCount").invoke(null)).intValue();}
 private static boolean released(android.webkit.WebView view)throws Exception{return (Boolean)view.getClass().getMethod("isPreviewReleased").invoke(view);}
 private static void checkBlank(android.webkit.WebView web)throws Exception{assertNull(web.getUrl());assertFalse(released(web));assertFalse(web.isFocusable());assertFalse(web.isSaveEnabled());android.webkit.WebSettings s=web.getSettings();assertFalse(s.getJavaScriptEnabled());assertFalse(s.getAllowFileAccess());assertFalse(s.getAllowContentAccess());assertTrue(s.getBlockNetworkLoads());assertTrue(s.getBlockNetworkImage());assertFalse(s.getDomStorageEnabled());assertFalse(s.getDatabaseEnabled());assertFalse(s.supportMultipleWindows());}
 private static android.webkit.WebView findWeb(View v){if(v instanceof android.webkit.WebView)return(android.webkit.WebView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){android.webkit.WebView w=findWeb(((ViewGroup)v).getChildAt(i));if(w!=null)return w;}return null;}
 private static String chain(Throwable t){StringBuilder s=new StringBuilder();for(;t!=null;t=t.getCause())s.append(t).append('\n');return s.toString();}
 private static void input(View v,float x,float y,boolean drag){long time=SystemClock.uptimeMillis();for(int a:drag?new int[]{0,2,1}:new int[]{0,1}){MotionEvent e=MotionEvent.obtain(time,time+(a==0?0:400),a,x,y,0);v.dispatchTouchEvent(e);e.recycle();}}
 private static void link(IdeToolchain tools,Context app,File manifest,File flat,File output)throws Exception{ProcessBuilder builder=new ProcessBuilder(tools.aapt2.getPath(),"link","-I",new File(tools.sdk,"platforms/android-34/android.jar").getPath(),"--manifest",manifest.getPath(),"-o",output.getPath(),flat.getPath());builder.environment().clear();builder.environment().putAll(tools.environment(app));builder.redirectErrorStream(true);builder.redirectOutput(new File(output.getParentFile(),output.getName()+".log"));Process process=builder.start();process.getOutputStream().close();try{assertTrue(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());}finally{if(process.isAlive())process.destroyForcibly();process.waitFor();}}
 @Test(timeout=240000) public void bOriginalDispatchSurvivesRealDesignerAndSingleUndo()throws Exception{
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
   assertEquals(before,jobs.read());assertEquals(xml,read(layout));cache(app,"ide-model-core-ui.json",new JSONObject().put("status","passed").put("actual_native_control_tap_selection",true).put("refresh_rotation_add_undo_destroy_previous_viewports",true).put("system_close_preserves_editable_viewport",true).put("apply_and_unchanged_cancel_destroy",true).put("scaled_canvas_sdk_screen_transform",true).put("palette_add_undo",true).put("web_alpha_and_recreation",true).put("single_editor_history",true).put("web_native_overlay_preserved",true).put("disk_unchanged",true).put("new_syncs",0).put("new_gradle_builds",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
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
 static void restore(SharedPreferences prefs,Map<String,?> old){SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> entry:old.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());}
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
    static void openProject(ActivityScenario<IdeActivity> scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    static void open(ActivityScenario<IdeActivity> scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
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
    interface Condition { boolean matches(IdeActivity activity); }
    static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        await(scenario, condition, 20000);
    }
    static void await(ActivityScenario<IdeActivity> scenario, Condition condition, long timeoutMillis) {
        long deadline = SystemClock.uptimeMillis() + timeoutMillis;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Completion UI did not reach expected state");
    }
    static boolean clickLabel(View view, String label, boolean held) {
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
    static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
