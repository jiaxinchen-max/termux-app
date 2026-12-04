package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeDependencyStylesDeviceTest {
 private static final String NS=" xmlns:a='http://schemas.android.com/apk/res/android'";
 private static Map<String,String> values(String xml){return Collections.singletonMap("values/data.xml","<resources>"+xml+"</resources>");}
 @Test(timeout=120000) public void originalDependencyBagsDriveParentsDefaultsOverlaysAndLayoutWithoutNativeAliases()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});ResourcePlugin compiler=IdeResourceArchives.selector(app,plugin);Configuration profile=new Configuration(app.getResources().getConfiguration());
  Map<String,String> main=values("<string name='title'>APP</string><style name='App' parent='@source.code:style/Widget.Child'><item name='android:padding'>5dp</item></style><style name='Cycle' parent='@source.code:style/Cycle'><item name='android:textColor'>#ffff0000</item></style>");
  Map<String,String> source=values("<string name='title'>SOURCE</string><style name='Widget' parent='@external.code:style/Base'><item name='android:text'>@string/title</item><item name='android:textSize'>23sp</item></style><style name='Widget.Child'/><style name='Theme' parent=''><item name='android:textViewStyle'>@style/Widget.Child</item></style><style name='Cycle' parent='@app.code:style/Cycle'><item name='android:text'>BAD</item></style>");
  Map<String,String> external=values("<color name='accent'>#ffcc00dd</color><style name='Base' parent=''><item name='android:textColor'>@color/accent</item><item name='android:layout_width'>100dp</item><item name='android:layout_height'>45dp</item><item name='android:hint'>\\@string/title</item></style><style name='Alt' parent=''><item name='android:textColor'>#ff0055ee</item><item name='android:textSize'>17sp</item></style><style name='Theme' parent=''><item name='android:textViewStyle'>@style/Alt</item></style>");
  compiler=IdeResourceArchives.withPackages(compiler,Arrays.asList(new ResourcePlugin.PackageValues("project:source","source.code",true,source),new ResourcePlugin.PackageValues("aar:external","external.code",false,external)));
  IdeLayoutResources empty=new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/main");IdeLayoutResources resources=IdeLayoutResources.merged(empty,new JSONObject(main),compiler,profile,"app.code");assertNotNull(resources.styles.originalValues);assertEquals("@external.code:style/Base",resources.styles.definitions.get("@source.code:style/Widget").parent);
  String xml="<LinearLayout"+NS+" a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical' a:theme='@source.code:style/Theme'><TextView style='@style/App'/><TextView style='@source.code:style/Widget.Child'/><TextView style='@external.code:style/Base' a:text='AAR'/><TextView a:text='THEME' a:layout_width='100dp' a:layout_height='45dp'/><LinearLayout a:theme='@external.code:style/Theme' a:layout_width='100dp' a:layout_height='45dp'><TextView a:text='OVERLAY' a:layout_width='100dp' a:layout_height='45dp'/></LinearLayout><TextView a:text='SIBLING' a:layout_width='100dp' a:layout_height='45dp'/><TextView style='@style/App' a:text='XML' a:textColor='#ff112233'/><TextView style='@style/Cycle' a:text='CYCLE' a:textColor='#ff00ff00' a:layout_width='100dp' a:layout_height='45dp'/></LinearLayout>";
  AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutDocument document=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});LinearLayout root=(LinearLayout)preview.render(document);root.measure(View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,1200,root.getMeasuredHeight());assertEquals(8,root.getChildCount());
   float scale=context.getResources().getDisplayMetrics().scaledDensity,density=context.getResources().getDisplayMetrics().density;
   // The host preserves TextView XML getDimensionPixelSize rounding.
   for(int i:new int[]{0,1,2,3,5}){TextView text=(TextView)root.getChildAt(i);assertEquals(i+" "+preview.warnings,0xffcc00dd,text.getCurrentTextColor());assertEquals(Math.round(23*scale),text.getTextSize(),.1f);}
   assertEquals("SOURCE",((TextView)root.getChildAt(0)).getText().toString());assertEquals("SOURCE",((TextView)root.getChildAt(1)).getText().toString());assertEquals("@string/title",((TextView)root.getChildAt(0)).getHint().toString());assertEquals(Math.round(5*density),root.getChildAt(0).getPaddingLeft());assertEquals(Math.round(100*density),root.getChildAt(1).getLayoutParams().width);assertEquals(Math.round(45*density),root.getChildAt(1).getLayoutParams().height);
   TextView overlay=(TextView)((LinearLayout)root.getChildAt(4)).getChildAt(0);assertEquals(0xff0055ee,overlay.getCurrentTextColor());assertEquals(Math.round(17*scale),overlay.getTextSize(),.1f);assertEquals(0xff112233,((TextView)root.getChildAt(6)).getCurrentTextColor());assertEquals("XML",((TextView)root.getChildAt(6)).getText().toString());assertEquals("CYCLE",((TextView)root.getChildAt(7)).getText().toString());assertEquals(0xff00ff00,((TextView)root.getChildAt(7)).getCurrentTextColor());assertTrue(preview.warnings.toString().contains("style parent cycle"));assertFalse(preview.warnings.toString(),preview.warnings.toString().contains("unsupported style parent"));assertFalse(preview.warnings.toString(),preview.warnings.toString().contains("unsupported preview theme"));assertFalse(preview.usesImageArchive);assertEquals(xml,document.xml());
   WidgetPlugin owner=(WidgetPlugin)root.getTag(com.termux.ui.R.id.ide_designer_widget_models);FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,plugin);assertEquals(0,owner.getClass().getMethod("boundModelCount").invoke(owner));
  }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  IdeManifestSourcesUiTest.cache(app,"ide-dependency-styles.json",new JSONObject().put("status","passed").put("actual_original_package_style_bags",true).put("current_source_aar_parent_chain",true).put("inferred_parent_and_typed_literals",true).put("qualified_direct_styles_and_parent_layout_parameters",true).put("qualified_theme_defaults_and_sibling_isolation",true).put("explicit_xml_priority_and_cycle_rejection",true).put("original_models_released",true).put("no_native_dependency_aliases_or_project_ids",true).put("new_project_syncs",0).put("new_gradle_tasks",0).toString(2));
 }
}
