package com.termux.ui.ide;

import android.content.*;
import android.content.res.*;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeNativeLayoutParamsDeviceTest {
 @Test(timeout=180000) public void relativeRulesKeepSdkIdsAndStylePrecedence()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
  DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
  File project=new File(app.getCacheDir(),"native-relative-"+UUID.randomUUID());
  File layout=new File(project,"res/layout/main.xml"),broken=new File(project,"res/layout/broken.xml");
  String source="<RelativeLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent'>"
   +"<include layout='@layout/panel' style='@style/IncludeSlot' android:theme='@style/IncludeTheme'/>"
   +"<include layout='@layout/panel' style='@style/IncludeSlot' android:id='@null' android:visibility='visible' android:layout_marginTop='50dp'/>"
   +"<TextView style='@style/Anchored' android:text='anchored'/>"
   +"<TextView style='@style/Anchored' android:layout_below='@null' android:layout_toEndOf='@null' android:text='cleared'/>"
   +"<TextView style='@style/Anchored' android:layout_below='@id/absent' android:layout_toEndOf='@id/absent' android:layout_alignWithParentIfMissing='true' android:layout_marginTop='13dp' android:layout_marginStart='17dp' android:text='fallback'/>"
   +"</RelativeLayout>";
  String invalid="<RelativeLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent'>"
   +"<View android:id='@+id/first' android:layout_width='20dp' android:layout_height='20dp' android:layout_below='?attr/secondAnchor'/>"
   +"<View android:id='@+id/second' android:layout_width='20dp' android:layout_height='20dp' android:layout_below='@id/first' android:layout_toEndOf='@id/first'/>"
   +"<View android:id='@+id/self' android:layout_width='20dp' android:layout_height='20dp' android:layout_below='@id/self'/>"
   +"<View android:id='@+id/duplicate' android:layout_width='20dp' android:layout_height='20dp'/>"
   +"<View android:id='@id/duplicate' android:layout_width='20dp' android:layout_height='20dp'/>"
   +"<View android:layout_width='20dp' android:layout_height='20dp' android:layout_below='@id/duplicate'/>"
   +"<View android:id='@+id/left_loop' android:layout_width='20dp' android:layout_height='20dp' android:layout_toEndOf='@id/right_loop'/>"
   +"<View android:id='@+id/right_loop' android:layout_width='20dp' android:layout_height='20dp' android:layout_toStartOf='@id/left_loop'/>"
   +"</RelativeLayout>";
  try{
   IdeNativeThemeDeviceTest.write(layout,source);
   IdeNativeThemeDeviceTest.write(broken,invalid);
   IdeNativeThemeDeviceTest.write(new File(project,"res/layout/panel.xml"),"<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:id='@+id/original' android:layout_width='50dp' android:layout_height='25dp' android:text='panel'/>");
   IdeNativeThemeDeviceTest.write(new File(project,"res/values/data.xml"),"<resources>"
    +"<item type='id' name='panel_override'/><item type='id' name='absent'/>"
    +"<attr name='panelId' format='reference'/><attr name='secondAnchor' format='reference'/>"
    +"<style name='AppTheme' parent='@android:style/Theme.Material.Light.NoActionBar'><item name='panelId'>@id/absent</item><item name='secondAnchor'>@id/second</item></style>"
    +"<style name='IncludeTheme' parent=''><item name='panelId'>@id/panel_override</item></style>"
    +"<style name='IncludeSlot' parent=''><item name='android:id'>?attr/panelId</item><item name='android:visibility'>invisible</item><item name='android:layout_width'>50dp</item><item name='android:layout_height'>25dp</item></style>"
    +"<style name='AnchorBase' parent=''><item name='android:layout_width'>40dp</item><item name='android:layout_height'>20dp</item><item name='android:layout_below'>@test.native.theme:id/panel_override</item><item name='android:layout_toEndOf'>@id/panel_override</item></style>"
    +"<style name='Anchored' parent='@style/AnchorBase'/></resources>");
   IdeToolchain tools=new IdeToolchain(app);
   JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout).put("layout/"+LayoutArchivePlugin.ROOT+".xml",source);
   File task=new File(project,"native");assertTrue(task.mkdir());
   File archive=IdeResourceArchives.compile(plugin.layouts(),task,files,IdeNativeThemeDeviceTest.NS,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
   for(String locale:Arrays.asList("en","ar")){
    Configuration config=IdeLayoutConfigurations.profile(app);config.setLayoutDirection(new Locale(locale));
    try(LayoutArchivePlugin.Images images=plugin.layouts().openImages(app,archive,"@style/AppTheme",config)){
     IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),config,null,IdeNativeThemeDeviceTest.NS);
     AtomicReference<Throwable> failure=new AtomicReference<>();
     InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
      Context context=new ContextThemeWrapper(app.createConfigurationContext(config),android.R.style.Theme_Material_Light_NoActionBar);
      IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"@style/AppTheme",plugin,images,p->{},(p,v)->{},(p,i)->{});
      IdeLayoutDocument document=new IdeLayoutDocument(source);
      RelativeLayout actual=(RelativeLayout)preview.render(document);
      FrameLayout owner=new FrameLayout(IdeLayoutPreview.previewContext(context));owner.setLayoutDirection(config.getLayoutDirection());owner.addView(actual);
      RelativeLayout expected=(RelativeLayout)((ViewGroup)plugin.layouts().inflate(app,archive,"@style/AppTheme",config)).getChildAt(0);
      measure(actual);measure(expected);
      assertEquals("include style ID resolved in local theme",expected.getChildAt(0).getId(),actual.getChildAt(0).getId());
      assertEquals("null include override retains included ID",expected.getChildAt(1).getId(),actual.getChildAt(1).getId());
      assertEquals(View.INVISIBLE,expected.getChildAt(0).getVisibility());
      assertEquals(View.VISIBLE,expected.getChildAt(1).getVisibility());
      for(int child=0;child<2;child++)assertEquals(expected.getChildAt(child).getVisibility(),actual.getChildAt(child).getVisibility());
      assertEquals(Arrays.asList("@id/panel_override", "@id/original"),
       IdePreviewIdReferences.siblingReferences(actual,"2",false,IdeNativeThemeDeviceTest.NS));
      compare(actual,expected,false);
      assertEquals(actual.getChildAt(0).getBottom(),actual.getChildAt(2).getTop());
      assertEquals(0,((RelativeLayout.LayoutParams)actual.getChildAt(3).getLayoutParams()).getRule(RelativeLayout.BELOW));
      assertTrue(preview.warnings.toString(),preview.warnings.stream().noneMatch(w->w.contains("=@null")||w.contains("include/style")));
      assertEquals(source,document.xml());
      IdeLayoutPreview.clear(owner,plugin);

      IdeLayoutResources brokenResources=IdeLayoutResources.read(project,broken,plugin.resources(),config,null,IdeNativeThemeDeviceTest.NS);
      preview=new IdeLayoutPreview(context,brokenResources,"@style/AppTheme",plugin,images,p->{},(p,v)->{},(p,i)->{});
      document=new IdeLayoutDocument(invalid);
      actual=(RelativeLayout)preview.render(document);owner.addView(actual);measure(actual);
      assertEquals(Arrays.asList("@id/first", "@id/self", "@id/left_loop", "@id/right_loop"),
       IdePreviewIdReferences.siblingReferences(actual,"1",false,IdeNativeThemeDeviceTest.NS));
      for(int index:new int[]{0,1,2,5})assertEquals(0,((RelativeLayout.LayoutParams)actual.getChildAt(index).getLayoutParams()).getRule(RelativeLayout.BELOW));
      for(int index:new int[]{6,7}){
       RelativeLayout.LayoutParams params=(RelativeLayout.LayoutParams)actual.getChildAt(index).getLayoutParams();
       assertEquals(0,params.getRule(RelativeLayout.LEFT_OF));assertEquals(0,params.getRule(RelativeLayout.RIGHT_OF));
      }
      assertEquals(actual.getChildAt(0).getId(),((RelativeLayout.LayoutParams)actual.getChildAt(1).getLayoutParams()).getRule(config.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?RelativeLayout.LEFT_OF:RelativeLayout.RIGHT_OF));
      for(String warning:Arrays.asList(" (cycle)"," (self)"," (duplicate)"))assertTrue(preview.warnings.toString(),preview.warnings.stream().anyMatch(w->w.endsWith(warning)));
      assertEquals(invalid,document.xml());
      IdeLayoutPreview.clear(owner,plugin);
     }catch(Throwable error){failure.set(error);}});
     if(failure.get()!=null)throw new AssertionError("locale="+locale,failure.get());
    }
   }
  }finally{IdeStyleBagDeviceTest.delete(project);}
 }

 @Test(timeout=180000) public void actualParentParametersMatchNativeGridWeightsRtlIncludesAndRootMerge()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"native-params-"+UUID.randomUUID()),layout=new File(project,"res/layout/main.xml");fixture(project);Configuration base=IdeLayoutConfigurations.profile(app);IdeToolchain tools=new IdeToolchain(app);
  try{
   JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout);File[] archives=new File[2];String[] roots={layout(),merged()};
   for(int i=0;i<2;i++){File task=new File(project,"native-"+i);assertTrue(task.mkdir());JSONObject snapshot=new JSONObject(files.toString()).put("layout/"+LayoutArchivePlugin.ROOT+".xml",roots[i]);archives[i]=IdeResourceArchives.compile(plugin.layouts(),task,snapshot,IdeNativeThemeDeviceTest.NS,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));}
   for(int density:new int[]{160,240})for(int variant=0;variant<2;variant++){
    Configuration config=new Configuration(base);config.densityDpi=density;config.setLayoutDirection(new Locale(density==160?"en":"ar"));LayoutArchivePlugin.LayoutParameters images=(LayoutArchivePlugin.LayoutParameters)plugin.layouts().openImages(app,archives[variant],"@style/AppTheme",config);String source=roots[variant];int mode=variant;
    try{IdeLayoutResources resources=IdeLayoutResources.read(project,variant==0?layout:new File(project,"res/layout/merged.xml"),plugin.resources(),config,null,IdeNativeThemeDeviceTest.NS);AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
     IdeLayoutDocument document=new IdeLayoutDocument(source);IdeLayoutPreview preview=new IdeLayoutPreview(new ContextThemeWrapper(app.createConfigurationContext(config),android.R.style.Theme_Material_Light_NoActionBar),resources,"@style/AppTheme",plugin,images,p->{},(p,v)->{},(p,i)->{});
     View actual=preview.render(document),frame=plugin.layouts().inflate(app,archives[mode],"@style/AppTheme",config);
     View expected=mode==0?((ViewGroup)frame).getChildAt(0):frame;
     FrameLayout owner=new FrameLayout(IdeLayoutPreview.previewContext(app));
     owner.setLayoutDirection(config.getLayoutDirection());
     owner.addView(actual);
     measure(actual);measure(expected);compare(actual,expected,false);
     assertEquals(config.getLayoutDirection(),actual.getLayoutDirection());
     assertEquals(config.getLayoutDirection(),expected.getLayoutDirection());
     if(mode==0){assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());LinearLayout root=(LinearLayout)actual;TextView child=(TextView)((LinearLayout)root.getChildAt(0)).getChildAt(0);assertEquals(Math.round(120*child.getResources().getDisplayMetrics().density),child.getLayoutParams().width);assertEquals(IdeNativeThemeDeviceTest.LOCAL,child.getCurrentTextColor());GridLayout grid=(GridLayout)root.getChildAt(2);assertTrue(grid.getChildAt(0).getLayoutParams() instanceof GridLayout.LayoutParams);GridLayout.LayoutParams params=(GridLayout.LayoutParams)grid.getChildAt(0).getLayoutParams();GridLayout.LayoutParams nativeParams=(GridLayout.LayoutParams)((GridLayout)((LinearLayout)expected).getChildAt(2)).getChildAt(0).getLayoutParams();assertEquals(nativeParams.rowSpec,params.rowSpec);assertEquals(nativeParams.columnSpec,params.columnSpec);assertTrue(document.suggestedAttributes("2/0").contains("android:layout_columnSpan"));assertEquals(Math.round(70*child.getResources().getDisplayMetrics().density),root.getChildAt(4).getLayoutParams().width);RelativeLayout relative=(RelativeLayout)root.getChildAt(5);assertEquals(relative.getChildAt(0).getBottom(),relative.getChildAt(1).getTop());}
     else{assertEquals(Collections.singletonList("merge: FrameLayout preview parent"),new ArrayList<>(preview.warnings));assertEquals(2,((ViewGroup)actual).getChildCount());}
     assertEquals(source,document.xml());
     Map<String,String> bad=Collections.singletonMap("style","@style/BadGrid");try{images.widget(new String[0],"GridLayout",bad);fail("style resource count limit");}catch(IOException accepted){}
     try{images.parameters(new LinearLayout(images.themedContext(new String[0])),IdeNativeTheme.attributes(new IdeLayoutDocument("<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='10dp' android:layout_height='10dp' android:layout_row='129'/>").element("")));fail("layout span limit");}catch(IOException accepted){}
     try{images.parameters(new FrameLayout(app),IdeNativeTheme.attributes(document.element("")));fail("foreign parent resources");}catch(IOException accepted){}
     IdeLayoutPreview.clear(owner,plugin);
    }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError("density="+density+" mode="+variant,failure.get());}finally{images.close();}
   }
  }finally{IdeStyleBagDeviceTest.delete(project);}
  IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-native-params-engine.json"),new JSONObject().put("status","passed").put("native_xml_tree_comparisons",4).put("densities",new org.json.JSONArray(Arrays.asList(160,240))).put("ltr_and_rtl_geometry_and_margins",true).put("parent_theme_not_child_overlay_controls_layout_params",true).put("linear_weight_frame_gravity_grid_specs_weights_spans",true).put("include_primary_and_platform_fallback",true).put("root_merge_virtual_parent_and_original_models",true).put("relative_anchor_ids_remapped_through_original_engine",true).put("foreign_parent_resource_archive_rejected",true).put("author_xml_unchanged",true).toString(2));
 }
 static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));view.layout(0,0,480,720);}
 static void compare(View actual,View expected,boolean parameters){assertEquals(expected.getClass(),actual.getClass());assertEquals(expected.getLeft(),actual.getLeft());assertEquals(expected.getTop(),actual.getTop());assertEquals(expected.getRight(),actual.getRight());assertEquals(expected.getBottom(),actual.getBottom());if(parameters){ViewGroup.LayoutParams a=actual.getLayoutParams(),e=expected.getLayoutParams();assertEquals(e.getClass(),a.getClass());assertEquals(e.width,a.width);assertEquals(e.height,a.height);if(a instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams am=(ViewGroup.MarginLayoutParams)a,em=(ViewGroup.MarginLayoutParams)e;assertEquals(em.leftMargin,am.leftMargin);assertEquals(em.topMargin,am.topMargin);assertEquals(em.rightMargin,am.rightMargin);assertEquals(em.bottomMargin,am.bottomMargin);assertEquals(em.getMarginStart(),am.getMarginStart());assertEquals(em.getMarginEnd(),am.getMarginEnd());}if(a instanceof LinearLayout.LayoutParams){assertEquals(((LinearLayout.LayoutParams)e).weight,((LinearLayout.LayoutParams)a).weight,0f);assertEquals(((LinearLayout.LayoutParams)e).gravity,((LinearLayout.LayoutParams)a).gravity);}if(a instanceof FrameLayout.LayoutParams)assertEquals(((FrameLayout.LayoutParams)e).gravity,((FrameLayout.LayoutParams)a).gravity);}
  if(actual instanceof ViewGroup){ViewGroup a=(ViewGroup)actual,e=(ViewGroup)expected;assertEquals(e.getChildCount(),a.getChildCount());for(int i=0;i<a.getChildCount();i++)compare(a.getChildAt(i),e.getChildAt(i),true);}}
 static void fixture(File project)throws Exception{IdeNativeThemeDeviceTest.fixture(project);IdeNativeThemeDeviceTest.write(new File(project,"res/values/data.xml"),values());IdeNativeThemeDeviceTest.write(new File(project,"res/layout/main.xml"),layout());IdeNativeThemeDeviceTest.write(new File(project,"res/layout/panel.xml"),"<TextView xmlns:android='http://schemas.android.com/apk/res/android' style='@style/Slot' android:text='included' android:textColor='?attr/accent'/>");IdeNativeThemeDeviceTest.write(new File(project,"res/layout/merged.xml"),merged());IdeNativeThemeDeviceTest.write(new File(project,"res/layout/bad.xml"),"<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content'><GridLayout style='@style/BadGrid'/><TextView android:layout_width='10dp' android:layout_height='10dp' android:layout_row='129'/></LinearLayout>");}
 static String values(){return IdeNativeThemeDeviceTest.values().replace("<item name='accent'>#ff225588</item>","<item name='accent'>#ff225588</item><item name='slotWidth'>120dp</item>").replace("<item name='accent'>#ffcc3344</item>","<item name='accent'>#ffcc3344</item><item name='slotWidth'>72dp</item>").replace("</resources>","<integer name='too_many'>129</integer><style name='BadGrid' parent=''><item name='android:columnCount'>@integer/too_many</item></style><attr name='slotWidth' format='dimension'/><style name='Slot' parent=''><item name='android:layout_width'>?attr/slotWidth</item><item name='android:layout_height'>29dp</item><item name='android:layout_marginStart'>7dp</item><item name='android:layout_marginEnd'>11dp</item><item name='android:layout_weight'>1.5</item><item name='android:layout_gravity'>end|bottom</item></style><style name='GridCell' parent=''><item name='android:layout_width'>0dp</item><item name='android:layout_height'>0dp</item><item name='android:layout_row'>0</item><item name='android:layout_column'>1</item><item name='android:layout_rowSpan'>2</item><item name='android:layout_columnSpan'>2</item><item name='android:layout_columnWeight'>1.5</item><item name='android:layout_rowWeight'>1</item><item name='android:layout_gravity'>fill</item></style></resources>");}
 static String merged(){return "<merge xmlns:android='http://schemas.android.com/apk/res/android'><TextView style='@style/Slot' android:text='merged'/><TextView android:layout_width='40dp' android:layout_height='20dp' android:layout_gravity='end|bottom' android:text='end'/></merge>";}
 static String layout(){return "<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content' android:orientation='vertical'><LinearLayout android:layout_width='match_parent' android:layout_height='60dp' android:orientation='horizontal'><TextView style='@style/Slot' android:theme='@style/Overlay' android:text='parent scope' android:textColor='?attr/accent'/></LinearLayout><FrameLayout android:layout_width='match_parent' android:layout_height='60dp'><TextView style='@style/Slot' android:text='frame'/></FrameLayout><GridLayout android:layout_width='match_parent' android:layout_height='100dp' android:columnCount='3' android:rowCount='2'><TextView style='@style/GridCell' android:text='spanned'/></GridLayout><include layout='@layout/panel' android:theme='@style/Overlay' android:layout_marginTop='17dp'/><include layout='@layout/panel' android:layout_width='70dp' android:layout_height='31dp' android:layout_marginLeft='13dp'/><RelativeLayout android:layout_width='match_parent' android:layout_height='60dp'><TextView android:id='@+id/anchor' android:layout_width='50dp' android:layout_height='20dp' android:text='anchor'/><TextView android:layout_width='50dp' android:layout_height='20dp' android:layout_below='@id/anchor' android:text='below'/></RelativeLayout></LinearLayout>";}
}
