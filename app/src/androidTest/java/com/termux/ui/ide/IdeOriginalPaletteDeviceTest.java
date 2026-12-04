package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.os.LocaleList;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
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
public class IdeOriginalPaletteDeviceTest {
 @Test(timeout=180000) public void originalCatalogTemplatesAndBoundDefaultsExecuteAndRelease()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});AtomicReference<Throwable> failure=new AtomicReference<>();
  InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
   Context context=new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);WidgetPlugin widgets=plugin.widgets();Class<?> runtime=widgets.getClass();int initial=(Integer)runtime.getMethod("liveWebViewCount").invoke(null);
   WidgetPlugin.PaletteItem[] en=widgets.palette(localized(context,Locale.ENGLISH)),zh=widgets.palette(localized(context,Locale.SIMPLIFIED_CHINESE));assertEquals(44,en.length);assertEquals(en.length,zh.length);Set<String> keys=new HashSet<>();Map<String,Map<String,String>> templates=new LinkedHashMap<>();
   for(int i=0;i<en.length;i++){
    WidgetPlugin.PaletteItem item=en[i];assertTrue(keys.add(item.key));assertTrue(IdeLayoutDocument.WIDGETS.contains(item.tag));assertNotNull(item.icon);assertNotSame(item.icon,zh[i].icon);assertTrue(item.icon.getIntrinsicWidth()>0);assertFalse(item.label.startsWith("widget_"));assertTrue(Arrays.asList("LAYOUTS","WIDGETS").contains(item.group));
    Map<String,String> attrs=widgets.template(context,item.key);assertNotNull(attrs.get("layout_width"));assertNotNull(attrs.get("layout_height"));templates.put(item.key,attrs);assertEquals(initial,runtime.getMethod("liveWebViewCount").invoke(null));assertEquals(0,runtime.getMethod("boundModelCount").invoke(widgets));
   }
   assertEquals("horizontal",templates.get("LinearLayout.horizontal").get("orientation"));assertEquals("vertical",templates.get("LinearLayout").get("orientation"));assertEquals("AndroidIDE",templates.get("TextView").get("text"));assertEquals("true",templates.get("CheckBox").get("checked"));assertTrue(Float.parseFloat(templates.get("LinearLayout").get("padding").replace("dp",""))>0);
   String english="",chinese="";for(WidgetPlugin.PaletteItem item:en)if(item.key.equals("LinearLayout.horizontal"))english=item.label;for(WidgetPlugin.PaletteItem item:zh)if(item.key.equals("LinearLayout.horizontal"))chinese=item.label;assertEquals(english,chinese);
   String xml="<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'/>";IdeLayoutDocument doc=new IdeLayoutDocument(xml);doc.add("","LinearLayout",0,templates.get("LinearLayout.horizontal"));assertEquals("horizontal",doc.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"orientation"));String added=doc.xml();assertTrue(doc.canUndo());doc.undo();assertEquals(xml,doc.xml());assertFalse(doc.canUndo());assertTrue(doc.canRedo());doc.redo();assertEquals(added,doc.xml());
   doc.add("0","CheckBox",0,templates.get("CheckBox"));doc.add("0","TextView",1,templates.get("TextView"));doc.add("0","ImageView",2,templates.get("ImageView"));
   IdeLayoutPreview preview=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin,p->{},(p,v)->{},(p,i)->{});LinearLayout root=(LinearLayout)preview.render(doc);LinearLayout nested=(LinearLayout)root.getChildAt(0);assertEquals(LinearLayout.HORIZONTAL,nested.getOrientation());assertTrue(((CheckBox)nested.getChildAt(0)).isChecked());assertEquals("AndroidIDE",((TextView)nested.getChildAt(1)).getText().toString());assertNotNull(((ImageView)nested.getChildAt(2)).getDrawable());
   WidgetPlugin owner=(WidgetPlugin)root.getTag(com.termux.ui.R.id.ide_designer_widget_models);assertNotNull(owner);Object bound=owner.getClass().getMethod("boundModel",View.class).invoke(owner,nested.getChildAt(0));assertTrue(bound.getClass().getName().contains("ViewImpl"));FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,plugin);assertEquals(0,runtime.getMethod("boundModelCount").invoke(owner));assertEquals(initial,runtime.getMethod("liveWebViewCount").invoke(null));
   String authored="<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:orientation='vertical' a:layout_width='match_parent' a:layout_height='wrap_content'><CheckBox a:layout_width='wrap_content' a:layout_height='wrap_content'/><CheckBox a:text='Author' a:checked='false' a:layout_width='wrap_content' a:layout_height='wrap_content'/></LinearLayout>";LinearLayout checks=(LinearLayout)new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin,p->{},(p,v)->{},(p,i)->{}).render(new IdeLayoutDocument(authored));assertEquals("AndroidIDE",((CheckBox)checks.getChildAt(0)).getText().toString());assertTrue(((CheckBox)checks.getChildAt(0)).isChecked());assertEquals("Author",((CheckBox)checks.getChildAt(1)).getText().toString());assertFalse(((CheckBox)checks.getChildAt(1)).isChecked());canvas.addView(checks);IdeLayoutPreview.clear(canvas,plugin);
   try{widgets.template(context,"unknown");fail();}catch(IllegalArgumentException expected){}
  }catch(Throwable e){failure.set(e);}});
  if(failure.get()!=null)throw new AssertionError(failure.get());
  Files.write(new File(app.getCacheDir(),"ide-original-palette.json").toPath(),new JSONObject().put("status","passed").put("original_uiwidgets",44).put("original_icons",43).put("english_and_upstream_chinese_fallback",true).put("all_templates_constructed_and_released",true).put("original_applyBasic_live_models",true).put("horizontal_vertical_variants",true).put("atomic_undo_redo",true).put("temporary_webviews_and_models_released",true).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 private static Context localized(Context c,Locale locale){Configuration config=new Configuration(c.getResources().getConfiguration());config.setLocales(new LocaleList(locale));return c.createConfigurationContext(config);}
}
