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
public class IdeOriginalIdsDeviceTest {
 private static final String NS="http://schemas.android.com/apk/res/android";
 @Test(timeout=120000) public void originalIdsAssignNativeRulesCheckedButtonAndRemoveIncludeWrapper()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});AtomicReference<Throwable> failure=new AtomicReference<>();long start=SystemClock.elapsedRealtime();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);
   String main="<LinearLayout xmlns:a='"+NS+"' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><RelativeLayout a:layout_width='match_parent' a:layout_height='80dp'><View a:id='@+id/right' a:layout_toRightOf='@id/left' a:layout_width='40dp' a:layout_height='40dp'/><include layout='@layout/anchor'/></RelativeLayout><RadioGroup a:checkedButton='@id/first' a:layout_width='match_parent' a:layout_height='wrap_content'><RadioButton a:id='@+id/first' a:layout_width='wrap_content' a:layout_height='wrap_content'/><RadioButton a:id='@+id/second' a:checked='true' a:layout_width='wrap_content' a:layout_height='wrap_content'/></RadioGroup></LinearLayout>";
   String anchor="<View xmlns:a='"+NS+"' a:id='@+id/left' a:layout_width='40dp' a:layout_height='40dp'/>";IdeLayoutResources resources=new IdeLayoutResources(Collections.emptyMap(),Collections.singletonMap("@layout/anchor",anchor),"@layout/main");IdeLayoutDocument source=new IdeLayoutDocument(main,"/project/res/layout/main.xml");IdeLayoutPreview preview=preview(context,resources,plugin);ViewGroup root=(ViewGroup)preview.render(source);WidgetPlugin owner=owner(root);WidgetPlugin.Ids ids=owner.ids();assertNotNull(ids);RelativeLayout relative=(RelativeLayout)root.getChildAt(0);View right=relative.getChildAt(0),left=relative.getChildAt(1);assertTrue(left.getId()>0&&left.getId()<0x01000000);assertNotEquals(right.getId(),left.getId());assertEquals(left.getId(),((RelativeLayout.LayoutParams)right.getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));measure(root);assertTrue(right.getLeft()>=left.getRight());RadioGroup radio=(RadioGroup)root.getChildAt(1);assertEquals(radio.getChildAt(0).getId(),radio.getCheckedRadioButtonId());assertTrue(((RadioButton)radio.getChildAt(0)).isChecked());assertFalse(((RadioButton)radio.getChildAt(1)).isChecked());
   Object rightModel=model(owner,right);Object id=rightModel.getClass().getMethod("findAttribute",String.class,String.class).invoke(rightModel,"id",NS);assertEquals("@+id/right",call(id,"getValue"));assertEquals(main,source.xml());assertFalse(source.canUndo());
   WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String raw){return Float.parseFloat(raw);}public int gravity(String raw){return Gravity.TOP;}};int generated=ids.allocate("probe","alpha");assertEquals(generated,ids.resolve("probe","@+id/alpha",-17));assertEquals(-17,ids.resolve("probe","@id/missing",-17));assertEquals(-17,ids.resolve("probe","@null",-17));assertTrue(ids.apply(root,"id","@id/alpha","probe",values));assertEquals(generated,root.getId());assertNull(model(owner,root).getClass().getMethod("findAttribute",String.class,String.class).invoke(model(owner,root),"id",NS));
   for(String invalid:Arrays.asList("@string/alpha","@android:id/text1","@other:id/alpha","?attr/id","@id/../alpha"))try{ids.resolve("probe",invalid,-1);fail(invalid);}catch(IllegalArgumentException expected){}
   try{ids.bind("probe","not_project",android.R.id.text1);fail("Linked platform ID accepted as generated ID");}catch(IllegalArgumentException expected){}
   ViewGroup other=(ViewGroup)preview.render(source);WidgetPlugin same=owner(other);assertSame(owner,same);RelativeLayout otherRelative=(RelativeLayout)other.getChildAt(0);assertNotEquals(left.getId(),otherRelative.getChildAt(1).getId());assertEquals(otherRelative.getChildAt(1).getId(),((RelativeLayout.LayoutParams)otherRelative.getChildAt(0).getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));
   Object relativeModel=model(owner,relative),wrapper=relativeModel.getClass().getMethod("get",int.class).invoke(relativeModel,1);assertEquals("com.itsaky.androidide.inflater.internal.IncludeView",wrapper.getClass().getName());call(wrapper,"removeFromParent");assertNull(left.getParent());assertEquals(1,relative.getChildCount());assertEquals(1,call(relativeModel,"getChildCount"));assertNull(call(wrapper,"getParent"));call(wrapper,"removeFromParent");owner.release(left);FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,null);assertTrue(count(owner)>0);assertEquals(generated,ids.resolve("probe","@id/alpha",-17));canvas.addView(other);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(owner));assertEquals(-17,ids.resolve("probe","@id/alpha",-17));
   String bad="<RelativeLayout xmlns:a='"+NS+"' a:layout_width='match_parent' a:layout_height='200dp'><View a:id='@+id/dup' a:layout_width='10dp' a:layout_height='10dp'/><View a:id='@+id/dup' a:layout_width='10dp' a:layout_height='10dp'/><View a:layout_below='@id/dup' a:layout_width='10dp' a:layout_height='10dp'/><View a:id='@+id/cycleA' a:layout_toRightOf='@id/cycleB' a:layout_width='10dp' a:layout_height='10dp'/><View a:id='@+id/cycleB' a:layout_toRightOf='@id/cycleA' a:layout_width='10dp' a:layout_height='10dp'/><View a:id='@+id/self' a:layout_below='@id/self' a:layout_width='10dp' a:layout_height='10dp'/><View a:layout_alignTop='@id/missing' a:layout_alignWithParentIfMissing='true' a:layout_width='10dp' a:layout_height='10dp'/></RelativeLayout>";
   IdeLayoutPreview invalidPreview=preview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/bad"),plugin);RelativeLayout invalid=(RelativeLayout)invalidPreview.render(new IdeLayoutDocument(bad));assertNotEquals(invalid.getChildAt(0).getId(),invalid.getChildAt(1).getId());for(int at:new int[]{2,5})assertEquals(0,((RelativeLayout.LayoutParams)invalid.getChildAt(at).getLayoutParams()).getRule(RelativeLayout.BELOW));for(int at:new int[]{3,4})assertEquals(0,((RelativeLayout.LayoutParams)invalid.getChildAt(at).getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));RelativeLayout.LayoutParams missing=(RelativeLayout.LayoutParams)invalid.getChildAt(6).getLayoutParams();assertTrue(missing.getRule(RelativeLayout.ALIGN_TOP)>0);assertTrue(missing.alignWithParent);String warnings=invalidPreview.warnings.toString();for(String required:new String[]{"duplicate","cycle","self","missing sibling"})assertTrue(warnings,warnings.contains(required));measure(invalid);WidgetPlugin invalidOwner=owner(invalid);canvas.addView(invalid);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(invalidOwner));
   for(String target:new String[]{"@id/missing","@id/dup","@null"}){
    String name=target.equals("@id/dup")?"dup":"first";String radios="<RadioGroup xmlns:a='"+NS+"' a:checkedButton='"+target+"' a:layout_width='match_parent' a:layout_height='wrap_content'><RadioButton a:id='@+id/"+name+"' a:checked='true' a:layout_width='wrap_content' a:layout_height='wrap_content'/><RadioButton a:id='@+id/"+(name.equals("dup")?"dup":"second")+"' a:layout_width='wrap_content' a:layout_height='wrap_content'/></RadioGroup>";
    IdeLayoutPreview rp=preview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/radio"),plugin);RadioGroup group=(RadioGroup)rp.render(new IdeLayoutDocument(radios));if(target.equals("@null")){assertEquals(View.NO_ID,group.getCheckedRadioButtonId());assertFalse(((RadioButton)group.getChildAt(0)).isChecked());}else{assertTrue(((RadioButton)group.getChildAt(0)).isChecked());assertTrue(rp.warnings.toString(),rp.warnings.toString().contains("checkedButton"));}WidgetPlugin radioOwner=owner(group);canvas.addView(group);IdeLayoutPreview.clear(canvas,null);assertEquals(0,count(radioOwner));
   }
  }catch(Throwable error){failure.set(error);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  Files.write(new File(app.getCacheDir(),"ide-original-ids.json").toPath(),new JSONObject().put("status","passed").put("original_id_table_and_reference_resolution",true).put("native_generated_ids_and_original_relative_rules",true).put("forward_include_anchor_and_measured_geometry",true).put("checkedButton_post_children_precedence_and_clear",true).put("duplicate_cycle_self_missing_guards_preserved",true).put("include_wrapper_remove_native_and_model_identity",true).put("two_live_tree_id_isolation_and_release",true).put("linked_and_foreign_ids_rejected",true).put("source_references_unchanged",true).put("elapsed_ms",SystemClock.elapsedRealtime()-start).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 private static IdeLayoutPreview preview(Context context,IdeLayoutResources resources,DrawablePlugin plugin){return new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});}
 private static void measure(View root){root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.AT_MOST));root.layout(0,0,root.getMeasuredWidth(),root.getMeasuredHeight());}
 private static WidgetPlugin owner(View view){return(WidgetPlugin)view.getTag(R.id.ide_designer_widget_models);}
 private static Object model(WidgetPlugin owner,View view)throws Exception{return owner.getClass().getMethod("boundModel",View.class).invoke(owner,view);}
 private static Object call(Object object,String method)throws Exception{return object.getClass().getMethod(method).invoke(object);}
 private static int count(WidgetPlugin owner)throws Exception{return(Integer)call(owner,"boundModelCount");}
}
