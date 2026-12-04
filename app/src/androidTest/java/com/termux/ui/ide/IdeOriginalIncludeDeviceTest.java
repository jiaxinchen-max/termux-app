package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.R;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeOriginalIncludeDeviceTest {
 private static final String NS="http://schemas.android.com/apk/res/android";
 @Test(timeout=120000) public void selectedResourcesDriveOriginalIncludeMergeAndCleanup()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin loaded=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});Tracker trace=new Tracker();DrawablePlugin observed=observed(loaded,trace,true,false);AtomicReference<Throwable> failure=new AtomicReference<>();long start=SystemClock.elapsedRealtime();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);
   Map<String,String> layouts=new LinkedHashMap<>();
   layouts.put("@layout/panel","<LinearLayout xmlns:q='"+NS+"' q:layout_width='30dp' q:layout_height='40dp' q:orientation='vertical'><TextView q:layout_width='10dp' q:layout_height='10dp' q:text='panel'/><include layout='@layout/inner'/></LinearLayout>");
   layouts.put("@layout/inner","<TextView xmlns:q='"+NS+"' q:layout_width='20dp' q:layout_height='10dp' q:text='inner'/>");
   layouts.put("@layout/rows","<merge xmlns:q='"+NS+"'><TextView q:layout_width='20dp' q:layout_height='10dp' q:text='merge one'/><TextView q:layout_width='20dp' q:layout_height='10dp' q:text='merge two'/></merge>");
   layouts.put("@layout/single","<merge xmlns:q='"+NS+"'><TextView q:layout_width='20dp' q:layout_height='10dp' q:text='single merge'/></merge>");
   layouts.put("@layout/empty","<merge xmlns:empty='urn:empty:merge'/>");
   layouts.put("@layout/radio","<RadioButton xmlns:q='"+NS+"' q:layout_width='40dp' q:layout_height='30dp' q:checked='true'/>");
   String xml="<LinearLayout xmlns:a='"+NS+"' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><TextView a:layout_width='20dp' a:layout_height='10dp' a:text='before'/><include layout='@layout/panel' a:layout_width='80dp' a:layout_height='60dp'/><include layout='@layout/panel' a:layout_width='90dp'/><include layout='@layout/rows'/><include layout='@layout/single' a:layout_width='99dp' a:layout_height='99dp'/><include layout='@layout/empty'/><RadioGroup a:layout_width='100dp' a:layout_height='50dp'><include layout='@layout/radio'/></RadioGroup><TextView a:layout_width='20dp' a:layout_height='10dp' a:text='after'/></LinearLayout>";
   IdeLayoutResources resources=new IdeLayoutResources(Collections.emptyMap(),layouts,"@layout/main");IdeLayoutDocument document=new IdeLayoutDocument(xml,"/nonexistent/project/res/layout/main.xml");IdeLayoutPreview preview=preview(context,resources,observed);ViewGroup root=(ViewGroup)preview.render(document);WidgetPlugin owner=owner(root);Object model=model(owner,root);assertEquals(8,root.getChildCount());assertEquals(14,count(owner));assertTrue(trace.includes>0);assertTrue(trace.merges>0);
   assertEquals("before",((TextView)root.getChildAt(0)).getText().toString());assertEquals("after",((TextView)root.getChildAt(7)).getText().toString());
   for(int i:new int[]{1,2}){Object wrapper=child(model,i);assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",wrapper.getClass().getName());assertEquals("layout/panel.xml",((File)call(call(wrapper,"getFile"),"getFile")).getPath());Object raw=wrapper.getClass().getMethod("findAttribute",String.class,String.class).invoke(wrapper,"layout",null);assertEquals("@layout/panel",call(raw,"getValue"));ViewGroup panel=(ViewGroup)root.getChildAt(i);assertEquals(2,panel.getChildCount());Object panelModel=model(owner,panel);assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",child(panelModel,1).getClass().getName());assertEquals("inner",((TextView)panel.getChildAt(1)).getText().toString());}
   int density80=Math.round(80*context.getResources().getDisplayMetrics().density),density30=Math.round(30*context.getResources().getDisplayMetrics().density);assertEquals(density80,root.getChildAt(1).getLayoutParams().width);assertEquals(density30,root.getChildAt(2).getLayoutParams().width);
   for(int i:new int[]{3,4,5})assertEquals("com.itsaky.androidide.inflater.internal.ViewImpl",child(model,i).getClass().getName());assertEquals(Math.round(20*context.getResources().getDisplayMetrics().density),root.getChildAt(5).getLayoutParams().width);assertNotNull(model.getClass().getMethod("findNamespaceByUri",String.class).invoke(model,"urn:empty:merge"));
   RadioGroup radio=(RadioGroup)root.getChildAt(6);assertEquals(radio.getChildAt(0).getId(),radio.getCheckedRadioButtonId());assertTrue(((RadioButton)radio.getChildAt(0)).isChecked());assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",child(model(owner,radio),0).getClass().getName());assertEquals(xml,document.xml());FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(owner));
   String merge="<merge xmlns:a='"+NS+"'><include layout='@layout/panel'/></merge>";ViewGroup merged=(ViewGroup)preview(context,new IdeLayoutResources(Collections.emptyMap(),layouts,"@layout/root_merge"),observed).render(new IdeLayoutDocument(merge,"/nonexistent/project/res/layout/root_merge.xml"));assertTrue(merged instanceof FrameLayout);assertEquals(1,merged.getChildCount());WidgetPlugin mergeOwner=owner(merged);assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",child(model(mergeOwner,merged),0).getClass().getName());canvas.addView(merged);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(mergeOwner));
   Tracker flat=new Tracker();ViewGroup legacy=(ViewGroup)preview(context,resources,observed(loaded,flat,false,false)).render(new IdeLayoutDocument(xml));assertEquals(8,legacy.getChildCount());assertEquals(0,flat.includes);assertEquals(0,flat.merges);WidgetPlugin legacyOwner=owner(legacy);assertEquals("com.itsaky.androidide.inflater.internal.ViewGroupImpl",child(model(legacyOwner,legacy),1).getClass().getName());canvas.addView(legacy);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(legacyOwner));
   Map<String,String> cyclic=Collections.singletonMap("@layout/cycle","<FrameLayout><include layout='@layout/cycle'/></FrameLayout>");IdeLayoutPreview cyclePreview=preview(context,new IdeLayoutResources(Collections.emptyMap(),cyclic,"@layout/cycle_root"),observed);View cyclicRoot=cyclePreview.render(new IdeLayoutDocument("<FrameLayout><include layout='@layout/cycle'/></FrameLayout>"));assertTrue(cyclePreview.warnings.toString().contains("include cycle"));WidgetPlugin cycleOwner=owner(cyclicRoot);canvas.addView(cyclicRoot);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(cycleOwner));
   Tracker failed=new Tracker();int before=((Number)loaded.widgets().getClass().getMethod("liveWebViewCount").invoke(null)).intValue();Map<String,String> web=Collections.singletonMap("@layout/web","<WebView xmlns:a='"+NS+"' a:layout_width='40dp' a:layout_height='40dp'/>");try{preview(context,new IdeLayoutResources(Collections.emptyMap(),web,"@layout/failure"),observed(loaded,failed,true,true)).render(new IdeLayoutDocument("<FrameLayout><include layout='@layout/web'/></FrameLayout>"));fail("Failure in included resource accepted");}catch(IllegalArgumentException expected){boolean found=false;for(Throwable at=expected;at!=null;at=at.getCause())if(String.valueOf(at.getMessage()).contains("synthetic included view"))found=true;assertTrue(found);}
   assertTrue(failed.includes>0);for(WidgetPlugin failedOwner:failed.owners)assertEquals(0,count(failedOwner));assertEquals(before,((Number)loaded.widgets().getClass().getMethod("liveWebViewCount").invoke(null)).intValue());
  }catch(Throwable error){failure.set(error);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  Files.write(new File(app.getCacheDir(),"ide-original-include.json").toPath(),new JSONObject().put("status","passed").put("original_include_stack_view_creations",trace.includes).put("original_merge_stack_view_creations",trace.merges).put("original_include_wrappers_and_raw_attributes",true).put("repeated_nested_and_main_merge",true).put("empty_and_single_merge_not_wrapped",true).put("complete_and_partial_include_params",true).put("radio_checked_replacement",true).put("protocol_zero_flattened_compatibility",true).put("cycle_and_included_failure_cleanup",true).put("nonexistent_source_paths_no_file_io",true).put("elapsed_ms",SystemClock.elapsedRealtime()-start).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 private static final class Tracker{int includes,merges;final List<WidgetPlugin> owners=new ArrayList<>();}
 private static DrawablePlugin observed(DrawablePlugin loaded,Tracker trace,boolean boundaries,boolean failWeb){return new DrawablePlugin(){
  public int protocol(){return 1;}public WidgetPlugin widgets(){WidgetPlugin owner=loaded.widgets();trace.owners.add(owner);return owner;}public LayoutXmlPlugin xml(){return loaded.xml();}
  public LayoutInflaterPlugin inflater(WidgetPlugin widgets){LayoutInflaterPlugin engine=loaded.inflater(widgets);assertEquals(1,engine.resourcesProtocol());return new LayoutInflaterPlugin(){public int resourcesProtocol(){return boundaries?1:0;}public View inflate(Context context,Node node,Callbacks callbacks)throws IOException{return engine.inflate(context,node,new Callbacks(){
   public View create(Node source,ViewGroup parent){boolean included=false,merged=false;for(StackTraceElement frame:Thread.currentThread().getStackTrace())if(frame.getClassName().equals("com.itsaky.androidide.inflater.internal.LayoutInflaterImpl")){included|=frame.getMethodName().equals("onCreateIncludedView");merged|=frame.getMethodName().equals("onCreateMergedView");}if(included)trace.includes++;if(merged)trace.merges++;return callbacks.create(source,parent);}
   public void prepare(Node source,View view){if(failWeb&&view instanceof android.webkit.WebView)throw new IllegalArgumentException("synthetic included view");callbacks.prepare(source,view);}
   public ViewGroup.LayoutParams parameters(Node parent,ViewGroup group,Node source,View view){return callbacks.parameters(parent,group,source,view);}
   public void finish(Node source,View view){callbacks.finish(source,view);}public void discarded(Node source,View view){callbacks.discarded(source,view);}
  });}};}
  public android.graphics.drawable.Drawable vector(String xml)throws IOException{return loaded.vector(xml);}
 };}
 private static IdeLayoutPreview preview(Context context,IdeLayoutResources resources,DrawablePlugin plugin){return new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});}
 private static WidgetPlugin owner(View root){WidgetPlugin owner=(WidgetPlugin)root.getTag(R.id.ide_designer_widget_models);assertNotNull(owner);return owner;}
 private static Object call(Object object,String name)throws Exception{return object.getClass().getMethod(name).invoke(object);}
 private static Object child(Object model,int index)throws Exception{return model.getClass().getMethod("get",int.class).invoke(model,index);}
 private static Object model(WidgetPlugin owner,View view)throws Exception{return owner.getClass().getMethod("boundModel",View.class).invoke(owner,view);}
 private static int count(WidgetPlugin owner)throws Exception{return(Integer)call(owner,"boundModelCount");}
}
