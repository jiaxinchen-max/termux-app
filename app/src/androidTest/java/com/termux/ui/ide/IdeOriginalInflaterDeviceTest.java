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
public class IdeOriginalInflaterDeviceTest {
 private static final String NS="http://schemas.android.com/apk/res/android";
 @Test(timeout=120000) public void originalLoopDrivesSourceBoundModelsAndNativeLifecycle()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin loaded=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});final int[] loopCalls={0};final java.util.List<String> events=new java.util.ArrayList<>();DrawablePlugin plugin=observed(loaded,loopCalls,events);long started=SystemClock.elapsedRealtime();AtomicReference<Throwable> failure=new AtomicReference<>();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);
   String xml="<LinearLayout xmlns:a='"+NS+"' xmlns:x='urn:foreign' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical' a:baselineAlignedChildIndex='1'><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:alpha='0.25' x:alpha='0.9' a:text='Model tree'/><include layout='@layout/detail'/></LinearLayout>";
   String detail="<TextView xmlns:d='"+NS+"' d:layout_width='wrap_content' d:layout_height='wrap_content' d:text='Source identity'/>";
   IdeLayoutResources resources=new IdeLayoutResources(Collections.emptyMap(),Collections.singletonMap("@layout/detail",detail),"@layout/main");IdeLayoutDocument document=new IdeLayoutDocument(xml,"/project/app/src/main/res/layout/main.xml");
   IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup tree=(ViewGroup)preview.render(document);WidgetPlugin owner=(WidgetPlugin)tree.getTag(R.id.ide_designer_widget_models);assertNotNull(owner);assertEquals(3,count(owner));assertEquals(3,loopCalls[0]);assertEquals(Arrays.asList("TextView","TextView","LinearLayout"),events);Object root=model(owner,tree);assertEquals("com.itsaky.androidide.inflater.internal.ViewGroupImpl",root.getClass().getName());assertEquals(2,call(root,"getChildCount"));assertSame(tree,call(root,"getView"));assertEquals(1,((LinearLayout)tree).getBaselineAlignedChildIndex());
   TextView first=(TextView)tree.getChildAt(0);Object child=model(owner,first),included=model(owner,tree.getChildAt(1));assertSame(root,call(child,"getParent"));assertSame(child,root.getClass().getMethod("get",int.class).invoke(root,0));assertEquals("/project/app/src/main/res/layout/main.xml",((File)call(call(child,"getFile"),"getFile")).getPath());assertEquals("main",call(call(child,"getFile"),"getResName"));assertEquals("detail",call(call(included,"getFile"),"getResName"));assertEquals("layout/detail.xml",((File)call(call(included,"getFile"),"getFile")).getPath());assertSame(root,call(included,"getParent"));assertEquals("Source identity",((TextView)tree.getChildAt(1)).getText().toString());
   Object alpha=child.getClass().getMethod("findAttribute",String.class,String.class).invoke(child,"alpha",NS);assertEquals("a:alpha",call(alpha,"getQualifiedName"));assertEquals(0.25f,first.getAlpha(),0f);Object foreign=child.getClass().getMethod("findAttribute",String.class,String.class).invoke(child,"alpha","urn:foreign");assertEquals("0.9",call(foreign,"getValue"));
   WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return Float.parseFloat(raw);}public int gravity(String raw){return Gravity.TOP;}};assertTrue(owner.apply(first,"alpha","0.6",values));assertSame(child,model(owner,first));assertSame(alpha,child.getClass().getMethod("findAttribute",String.class,String.class).invoke(child,"alpha",NS));assertEquals("0.6",call(alpha,"getValue"));assertEquals(0.6f,first.getAlpha(),0f);assertNotSame(values,call(call(child,"getPreviewAdapter"),"getValues"));assertEquals(xml,document.xml());
   View other=preview.render(document);assertSame(owner,other.getTag(R.id.ide_designer_widget_models));assertEquals(6,count(owner));
   FrameLayout canvas=new FrameLayout(context);canvas.addView(tree);IdeLayoutPreview.clear(canvas,null);assertEquals(0,canvas.getChildCount());assertEquals(3,count(owner));assertNull(model(owner,tree));assertNull(call(child,"getParent"));assertNull(tree.getTag(R.id.ide_designer_widget_models));assertNotNull(model(owner,other));canvas.addView(other);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(owner));IdeLayoutPreview.clear(canvas,plugin);
   String mixed="<LinearLayout xmlns:a='"+NS+"' a:layout_width='match_parent' a:layout_height='wrap_content'><com.example.Unavailable a:layout_width='wrap_content' a:layout_height='wrap_content'/><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='After placeholder'/></LinearLayout>";
   IdeLayoutPreview mixedPreview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup mixedRoot=(ViewGroup)mixedPreview.render(new IdeLayoutDocument(mixed));assertEquals(2,mixedRoot.getChildCount());assertTrue(mixedRoot.getChildAt(0) instanceof LinearLayout);assertEquals("After placeholder",((TextView)mixedRoot.getChildAt(1)).getText().toString());WidgetPlugin mixedOwner=(WidgetPlugin)mixedRoot.getTag(R.id.ide_designer_widget_models);canvas.addView(mixedRoot);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(mixedOwner));
   // Container rejection happens after child creation. The rejected native WebView
   // and its original model must be disposed rather than escaping the returned tree.
   int liveBefore=((Number)owner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue();
   String rejected="<ScrollView xmlns:a='"+NS+"' a:layout_width='match_parent' a:layout_height='match_parent'><WebView a:layout_width='40dp' a:layout_height='40dp'/><WebView a:layout_width='40dp' a:layout_height='40dp'/></ScrollView>";
   IdeLayoutPreview second=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/rejected"),"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup scroll=(ViewGroup)second.render(new IdeLayoutDocument(rejected,"/project/res/layout/rejected.xml"));WidgetPlugin scrollOwner=(WidgetPlugin)scroll.getTag(R.id.ide_designer_widget_models);assertEquals(1,scroll.getChildCount());assertEquals(2,count(scrollOwner));assertEquals(liveBefore+1,((Number)owner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue());assertTrue(second.warnings.toString().contains("children > 1"));
   Object web=scroll.getChildAt(0);assertEquals(false,call(web,"isPreviewReleased"));canvas.addView(scroll);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(scrollOwner));assertEquals(true,call(web,"isPreviewReleased"));assertNull(model(scrollOwner,(View)web));assertEquals(liveBefore,((Number)owner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue());
   for(boolean afterAttach:new boolean[]{false,true}){
    WidgetPlugin failedOwner=loaded.widgets();LayoutInflaterPlugin engine=loaded.inflater(failedOwner);final View[] created={null};int before=((Number)failedOwner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue();
    org.w3c.dom.Element source=IdeLayoutDocument.parse("<WebView xmlns:a='"+NS+"' a:layout_width='40dp' a:layout_height='40dp'/>").getDocumentElement();
    LayoutInflaterPlugin.Node node=new LayoutInflaterPlugin.Node(source,"layout/failure.xml","@layout/failure",true,Collections.emptyList());
    LayoutInflaterPlugin.Callbacks failCallbacks=new LayoutInflaterPlugin.Callbacks(){
     public View create(LayoutInflaterPlugin.Node n,ViewGroup parent){return created[0]=failedOwner.create(context,"WebView");}
     public void prepare(LayoutInflaterPlugin.Node n,View view){if(!afterAttach)throw new IllegalArgumentException("synthetic before attach");}
     public ViewGroup.LayoutParams parameters(LayoutInflaterPlugin.Node parent,ViewGroup group,LayoutInflaterPlugin.Node n,View view){return new FrameLayout.LayoutParams(40,40);}
     public void finish(LayoutInflaterPlugin.Node n,View view){assertNotNull(view.getParent());throw new IllegalArgumentException("synthetic after attach");}
     public void discarded(LayoutInflaterPlugin.Node n,View view){}
    };
    try{engine.inflate(context,node,failCallbacks);fail("Callback failure accepted");}catch(IOException expected){assertTrue(expected.toString(),expected.getMessage().contains("synthetic"));}
    assertNotNull(created[0]);assertEquals(0,count(failedOwner));assertEquals(true,call(created[0],"isPreviewReleased"));assertEquals(before,((Number)failedOwner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue());
    Thread.currentThread().interrupt();try{engine.inflate(context,node,failCallbacks);fail("Cancelled inflater accepted");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
    LayoutInflaterPlugin.Node repeated=new LayoutInflaterPlugin.Node(source,"layout/repeated.xml","@layout/repeated",true,Arrays.asList(node,node));try{engine.inflate(context,repeated,failCallbacks);fail("Repeated snapshot node accepted");}catch(IOException expected){assertTrue(expected.getMessage().contains("structure limit"));}
   }
  }catch(Throwable error){failure.set(error);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  assertEquals(12,loopCalls[0]);
  Files.write(new File(app.getCacheDir(),"ide-original-inflater.json").toPath(),new JSONObject().put("status","passed").put("actual_original_onCreateView_stack_calls",loopCalls[0]).put("original_postorder_events",true).put("failure_before_and_after_attach_releases_web_models",true).put("cancel_and_repeated_node_rejected",true).put("original_native_hierarchy",true).put("primary_and_include_source_identity",true).put("same_model_and_attribute_reused",true).put("foreign_namespace_preserved",true).put("resolver_scope_released",true).put("owner_release_without_plugin_argument",true).put("rejected_web_model_released",true).put("editor_xml_unchanged",true).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 @Test(timeout=120000) public void nestedNativeContainersRetainAdmissionIdsAndOpaqueChildren()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin loaded=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});int[] calls={0};List<String> events=new ArrayList<>();DrawablePlugin plugin=observed(loaded,calls,events);AtomicReference<Throwable> failure=new AtomicReference<>();long start=SystemClock.elapsedRealtime();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);int before=((Number)loaded.widgets().getClass().getMethod("liveWebViewCount").invoke(null)).intValue();
   String xml="<LinearLayout xmlns:a='"+NS+"' a:orientation='vertical' a:layout_width='match_parent' a:layout_height='wrap_content'>"
    +"<RadioGroup a:layout_width='match_parent' a:layout_height='wrap_content'><RadioButton a:layout_width='wrap_content' a:layout_height='wrap_content' a:checked='true'/><RadioButton a:layout_width='wrap_content' a:layout_height='wrap_content' a:checked='true'/></RadioGroup>"
    +"<RelativeLayout a:layout_width='match_parent' a:layout_height='80dp'><TextView a:id='@+id/left' a:layout_width='40dp' a:layout_height='40dp'/><TextView a:id='@+id/right' a:layout_toRightOf='@id/left' a:layout_width='40dp' a:layout_height='40dp'/></RelativeLayout>"
    +"<GridLayout a:rowCount='1' a:columnCount='1' a:layout_width='match_parent' a:layout_height='80dp'><View a:layout_width='40dp' a:layout_height='40dp'/><WebView a:layout_width='40dp' a:layout_height='40dp'/></GridLayout>"
    +"<NumberPicker a:layout_width='100dp' a:layout_height='100dp'><WebView a:layout_width='40dp' a:layout_height='40dp'/></NumberPicker></LinearLayout>";
   IdeLayoutPreview preview=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/nested"),"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup root=(ViewGroup)preview.render(new IdeLayoutDocument(xml,"/project/res/layout/nested.xml"));WidgetPlugin owner=(WidgetPlugin)root.getTag(R.id.ide_designer_widget_models);assertEquals(11,calls[0]);assertEquals(10,count(owner));assertEquals(4,root.getChildCount());
   RadioGroup radio=(RadioGroup)root.getChildAt(0);assertEquals(radio.getChildAt(1).getId(),radio.getCheckedRadioButtonId());assertFalse(((RadioButton)radio.getChildAt(0)).isChecked());assertTrue(((RadioButton)radio.getChildAt(1)).isChecked());
   RelativeLayout relative=(RelativeLayout)root.getChildAt(1);assertEquals(relative.getChildAt(0).getId(),((RelativeLayout.LayoutParams)relative.getChildAt(1).getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));
   root.measure(View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.AT_MOST));root.layout(0,0,root.getMeasuredWidth(),root.getMeasuredHeight());assertTrue(relative.getChildAt(1).getLeft()>=relative.getChildAt(0).getRight());
   assertEquals(1,((GridLayout)root.getChildAt(2)).getChildCount());NumberPicker number=(NumberPicker)root.getChildAt(3);assertTrue(number.getChildCount()>0);assertEquals(0,call(model(owner,number),"getChildCount"));assertEquals(before,((Number)owner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue());assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("children exceed"));assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("generated SDK children"));
   FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(owner));assertEquals(before,((Number)owner.getClass().getMethod("liveWebViewCount").invoke(null)).intValue());
  }catch(Throwable error){failure.set(error);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  Files.write(new File(app.getCacheDir(),"ide-original-inflater-nesting.json").toPath(),new JSONObject().put("status","passed").put("original_loop_calls",calls[0]).put("radio_checked_hierarchy",true).put("relative_ids_and_measured_position",true).put("grid_rejected_web_released",true).put("opaque_number_picker_children_not_inflated",true).put("elapsed_ms",SystemClock.elapsedRealtime()-start).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 private static DrawablePlugin observed(DrawablePlugin loaded,int[] calls,List<String> events){return new DrawablePlugin(){
  public int protocol(){return 1;}public WidgetPlugin widgets(){return loaded.widgets();}public LayoutXmlPlugin xml(){return loaded.xml();}
  public LayoutInflaterPlugin inflater(WidgetPlugin widgets){LayoutInflaterPlugin engine=loaded.inflater(widgets);assertNotNull(engine);return (context,node,callbacks)->engine.inflate(context,node,new LayoutInflaterPlugin.Callbacks(){
   public View create(LayoutInflaterPlugin.Node source,ViewGroup parent){boolean original=false;for(StackTraceElement frame:Thread.currentThread().getStackTrace())if(frame.getClassName().equals("com.itsaky.androidide.inflater.internal.LayoutInflaterImpl")&&frame.getMethodName().equals("onCreateView"))original=true;assertTrue("Host recursion replaced the original loop",original);calls[0]++;return callbacks.create(source,parent);}
   public void prepare(LayoutInflaterPlugin.Node source,View view){callbacks.prepare(source,view);}
   public ViewGroup.LayoutParams parameters(LayoutInflaterPlugin.Node parent,ViewGroup group,LayoutInflaterPlugin.Node source,View view){assertNull(view.getParent());return callbacks.parameters(parent,group,source,view);}
   public void finish(LayoutInflaterPlugin.Node source,View view){events.add(source.element.getTagName());callbacks.finish(source,view);}
   public void discarded(LayoutInflaterPlugin.Node source,View view){callbacks.discarded(source,view);}
  });}
  public android.graphics.drawable.Drawable vector(String xml)throws IOException{return loaded.vector(xml);}
 };}
 private static Object call(Object object,String name)throws Exception{return object.getClass().getMethod(name).invoke(object);}
 private static Object model(WidgetPlugin owner,View view)throws Exception{return owner.getClass().getMethod("boundModel",View.class).invoke(owner,view);}
 private static int count(WidgetPlugin owner)throws Exception{return (Integer)call(owner,"boundModelCount");}
}
