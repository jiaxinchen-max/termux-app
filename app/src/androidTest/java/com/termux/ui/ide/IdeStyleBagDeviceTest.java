package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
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
public class IdeStyleBagDeviceTest {
 @Test(timeout=150000) public void originalSelectedBagsPreserveParentsNamespacesAndTypedItems()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});ResourcePlugin compiler=plugin.resources();Map<String,String> files=new LinkedHashMap<>();files.put("values/data.xml",values("old"));files.put("values-fr-night/data.xml","<resources xmlns:a='http://schemas.android.com/apk/res/android'><style name='Base.Child'><item name='a:text'>nuit</item></style></resources>");
  Configuration day=new Configuration(app.getResources().getConfiguration());day.setLocale(Locale.ENGLISH);day.uiMode=(day.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|Configuration.UI_MODE_NIGHT_NO;
  ResourcePlugin.Snapshot snapshot=compiler.compile(day,files);assertTrue(snapshot instanceof ResourcePlugin.StyleSnapshot);Map<String,ResourcePlugin.Style> bags=((ResourcePlugin.StyleSnapshot)snapshot).styles();ResourcePlugin.Style base=bags.get("@style/Base"),child=bags.get("@style/Base.Child");assertNotNull(base);assertEquals("",base.parent);assertEquals("@style/Base",child.parent);assertTrue(child.parentInferred);assertEquals("",bags.get("@style/Base.Empty").parent);assertFalse(bags.get("@style/Base.Empty").parentInferred);assertEquals("@string/title",base.items.get("android:text").text);assertTrue(base.items.get("android:text").literalString);assertEquals("@string/title",child.items.get("android:text").text);assertFalse(child.items.get("android:text").literalString);assertEquals("@null",bags.get("@style/Clear").items.get("android:tint").text);assertEquals("Bold & plain",bags.get("@style/Markup").items.get("android:text").text);
  try{bags.clear();fail("mutable bags");}catch(UnsupportedOperationException expected){}try{base.items.clear();fail("mutable items");}catch(UnsupportedOperationException expected){}
  Configuration night=new Configuration(day);night.setLocale(Locale.FRENCH);night.uiMode=(night.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|Configuration.UI_MODE_NIGHT_YES;ResourcePlugin.Style selected=((ResourcePlugin.StyleSnapshot)compiler.compile(night,files)).styles().get("@style/Base.Child");assertEquals("nuit",selected.items.get("android:text").text);assertEquals("@style/Base",selected.parent);
  File project=new File(app.getCacheDir(),"style-bag-"+UUID.randomUUID()),layout=new File(project,"res/layout/main.xml"),data=new File(project,"res/values/data.xml"),include=new File(project,"res/layout/included.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(data.getParentFile().mkdirs());String xml=layout();Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));Files.write(data.toPath(),values("old").getBytes(StandardCharsets.UTF_8));Files.write(include.toPath(),included().getBytes(StandardCharsets.UTF_8));
  try{
   IdeLayoutResources resources=IdeLayoutResources.read(project,layout,compiler,day);assertTrue(resources.warnings.toString(),resources.warnings.isEmpty());assertEquals(base.items.get("android:text").text,resources.styles.definitions.get("@style/Base").items.get("android:text"));AtomicReference<Throwable> failure=new AtomicReference<>();
   InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
    Context context=new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutDocument document=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"@style/AppTheme",plugin,p->{},(p,v)->{},(p,i)->{});LinearLayout root=(LinearLayout)preview.render(document);assertRendered(root,"old");assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertFalse(preview.usesImageArchive);assertEquals(xml,document.xml());WidgetPlugin owner=(WidgetPlugin)root.getTag(com.termux.ui.R.id.ide_designer_widget_models);FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,plugin);assertEquals(0,owner.getClass().getMethod("boundModelCount").invoke(owner));
   }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  }finally{delete(project);}
  Files.write(new File(app.getCacheDir(),"ide-style-bag.json").toPath(),new JSONObject().put("status","passed").put("original_style_parents_namespace_alias_and_typed_items",true).put("locale_night_selection_and_immutable_bags",true).put("explicit_xml_parent_theme_precedence",true).put("literal_text_clock_theme_and_include_clones",true).put("author_xml_unchanged_and_native_models_released",true).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 static String values(String title){return "<resources xmlns:a='http://schemas.android.com/apk/res/android'><string name='title'>"+title+"</string><style name='Base'><item name='a:text'>\\@string/title</item><item name='a:hint'>\\@string/title</item><item name='a:textSize'>18sp</item><item name='a:layout_width'>80dp</item><item name='a:layout_height'>wrap_content</item></style><style name='Base.Child'><item name='a:text'>@string/title</item></style><style name='Base.Empty' parent=''><item name='a:text'>empty</item></style><style name='Clock'><item name='a:format24Hour'>\\@string/title</item></style><style name='Clear'><item name='a:tint'>@null</item></style><style name='Markup'><item name='a:text'><b>Bold</b> &amp; plain</item></style><style name='AppTheme'><item name='a:textViewStyle'>@style/Base</item><item name='customLiteral'>\\@string/title</item><item name='customReference'>@string/title</item></style></resources>";}
 static String layout(){return "<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><TextView style='@style/Base'/><TextView style='@style/Base.Child'/><TextView style='@style/Base' a:text='explicit'/><TextView style='@style/Base.Empty'/><TextClock style='@style/Clock' a:layout_width='wrap_content' a:layout_height='wrap_content'/><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='?attr/customLiteral'/><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='?attr/customReference'/><include layout='@layout/included'/></LinearLayout>";}
 static String included(){return "<TextView xmlns:a='http://schemas.android.com/apk/res/android' style='@style/Base'/>";}
 static void assertRendered(LinearLayout root,String title){assertEquals(8,root.getChildCount());assertEquals("@string/title",((TextView)root.getChildAt(0)).getText().toString());assertEquals(title,((TextView)root.getChildAt(1)).getText().toString());assertEquals("@string/title",((TextView)root.getChildAt(1)).getHint().toString());assertEquals("explicit",((TextView)root.getChildAt(2)).getText().toString());assertEquals("empty",((TextView)root.getChildAt(3)).getText().toString());assertEquals("@string/title",((TextClock)root.getChildAt(4)).getFormat24Hour());assertEquals("@string/title",((TextView)root.getChildAt(5)).getText().toString());assertEquals(title,((TextView)root.getChildAt(6)).getText().toString());assertEquals("@string/title",((TextView)root.getChildAt(7)).getText().toString());assertTrue(root.getChildAt(7).getLayoutParams().width>0);}
 static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
}
