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
public class IdePreviewModelTreeDeviceTest {
 private static final String NS="http://schemas.android.com/apk/res/android";
 @Test(timeout=120000) public void productionTreeOwnsOriginalModelsSourceAttributesAndRelease()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});long started=SystemClock.elapsedRealtime();AtomicReference<Throwable> failure=new AtomicReference<>();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);
   String xml="<LinearLayout xmlns:a='"+NS+"' xmlns:x='urn:foreign' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical' a:baselineAlignedChildIndex='1'><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:alpha='0.25' x:alpha='0.9' a:text='Model tree'/><include layout='@layout/detail'/></LinearLayout>";
   String detail="<TextView xmlns:d='"+NS+"' d:layout_width='wrap_content' d:layout_height='wrap_content' d:text='Source identity'/>";
   IdeLayoutResources resources=new IdeLayoutResources(Collections.emptyMap(),Collections.singletonMap("@layout/detail",detail),"@layout/main");IdeLayoutDocument document=new IdeLayoutDocument(xml,"/project/app/src/main/res/layout/main.xml");
   IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup tree=(ViewGroup)preview.render(document);WidgetPlugin owner=(WidgetPlugin)tree.getTag(R.id.ide_designer_widget_models);assertNotNull(owner);assertEquals(3,count(owner));Object root=model(owner,tree);assertEquals("com.itsaky.androidide.inflater.internal.ViewGroupImpl",root.getClass().getName());assertEquals(2,call(root,"getChildCount"));assertSame(tree,call(root,"getView"));assertEquals(1,((LinearLayout)tree).getBaselineAlignedChildIndex());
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
  }catch(Throwable error){failure.set(error);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  Files.write(new File(app.getCacheDir(),"ide-preview-model-tree.json").toPath(),new JSONObject().put("status","passed").put("original_native_hierarchy",true).put("primary_and_include_source_identity",true).put("same_model_and_attribute_reused",true).put("foreign_namespace_preserved",true).put("resolver_scope_released",true).put("owner_release_without_plugin_argument",true).put("rejected_web_model_released",true).put("editor_xml_unchanged",true).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 private static Object call(Object object,String name)throws Exception{return object.getClass().getMethod(name).invoke(object);}
 private static Object model(WidgetPlugin owner,View view)throws Exception{return owner.getClass().getMethod("boundModel",View.class).invoke(owner,view);}
 private static int count(WidgetPlugin owner)throws Exception{return (Integer)call(owner,"boundModelCount");}
}
