package com.termux.ui.ide;

import android.content.*;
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
public class IdeRawStyleDeviceTest {
 @Test(timeout=120000) public void originalCookedStyleTextMatchesNativeAaptAfterIncludeClone()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
  File project=new File(app.getCacheDir(),"raw-style-"+UUID.randomUUID()),layout=new File(project,"res/layout/main.xml"),data=new File(project,"res/values/data.xml"),included=new File(layout.getParentFile(),"sb33_included.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(data.getParentFile().mkdirs());String xml=layout();Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));Files.write(data.toPath(),values().getBytes(StandardCharsets.UTF_8));Files.write(included.toPath(),included().getBytes(StandardCharsets.UTF_8));
  try{
   IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),app.getResources().getConfiguration());assertTrue(resources.warnings.toString(),resources.warnings.isEmpty());Map<String,ResourcePlugin.Style> bags=((ResourcePlugin.StyleSnapshot)resources.styles.originalValues).styles();assertEquals("  A  B  ",bags.get("@style/sb33_quoted").items.get("android:text").text);assertEquals("A B",bags.get("@style/sb33_plain").items.get("android:text").text);assertTrue(bags.get("@style/sb33_quoted").items.get("android:contentDescription").literalString);
   Map<String,String> nativeFiles=new LinkedHashMap<>();nativeFiles.put("values/data.xml",values().replace("xmlns:a=","xmlns:android=").replace("name='a:","name='android:"));nativeFiles.put("layout/"+LayoutArchivePlugin.ROOT+".xml",xml);nativeFiles.put("layout/sb33_included.xml",included());File task=new File(project,"native-reference");assertTrue(task.mkdir());IdeToolchain tools=new IdeToolchain(app);File archive=plugin.layouts().compile(task,nativeFiles,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
   AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
    Context context=new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutDocument document=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});LinearLayout actual=(LinearLayout)preview.render(document),expected=(LinearLayout)((ViewGroup)plugin.layouts().inflate(app,archive,"",app.getResources().getConfiguration())).getChildAt(0);assertEquals(4,actual.getChildCount());assertEquals("  A  B  ",((TextView)actual.getChildAt(0)).getText().toString());assertEquals(" ☃ \"Q\"\nnext ",((TextView)actual.getChildAt(0)).getHint().toString());assertEquals("@string/sb33_title",((TextView)actual.getChildAt(1)).getHint().toString());
    for(int i=0;i<3;i++){TextView a=(TextView)actual.getChildAt(i),e=(TextView)expected.getChildAt(i);assertEquals("text "+i,e.getText().toString(),a.getText().toString());assertEquals("hint "+i,String.valueOf(e.getHint()),String.valueOf(a.getHint()));}
    assertEquals("?attr/sb33_label",((TextClock)actual.getChildAt(3)).getHint().toString());assertEquals(((TextClock)expected.getChildAt(3)).getHint(),((TextClock)actual.getChildAt(3)).getHint());assertEquals(((TextClock)expected.getChildAt(3)).getFormat24Hour(),((TextClock)actual.getChildAt(3)).getFormat24Hour());assertEquals("  HH  mm  ",((TextClock)actual.getChildAt(3)).getFormat24Hour());assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertFalse(preview.usesImageArchive);assertEquals(xml,document.xml());FrameLayout canvas=new FrameLayout(context);canvas.addView(actual);IdeLayoutPreview.clear(canvas,plugin);
   }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  }finally{IdeStyleBagDeviceTest.delete(project);}
  Files.write(new File(app.getCacheDir(),"ide-raw-style.json").toPath(),new JSONObject().put("status","passed").put("original_cooked_metadata_not_reparsed",true).put("native_aapt_text_hint_clock_match",true).put("quoted_spaces_unicode_quotes_newline_and_reference_literals",true).put("include_clone_and_author_xml_preserved",true).put("native_reference_archive_not_installed_no_gradle_build",true).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 static String values(){return "<resources xmlns:a='http://schemas.android.com/apk/res/android'><string name='sb33_title'>resolved</string><style name='sb33_quoted' parent=''><item name='a:text'>\"  A  B  \"</item><item name='a:hint'>\" \\u2603 \\\"Q\\\"\\nnext \"</item><item name='a:contentDescription'>\\?attr/sb33_label</item></style><style name='sb33_plain' parent=''><item name='a:text'> A   B </item><item name='a:hint'>\\@string/sb33_title</item></style><style name='sb33_clock' parent=''><item name='a:hint'>\\?attr/sb33_label</item><item name='a:format24Hour'>\"  HH  mm  \"</item></style></resources>";}
 static String included(){return "<TextView xmlns:a='http://schemas.android.com/apk/res/android' style='@style/sb33_quoted' a:layout_width='wrap_content' a:layout_height='wrap_content'/>";}
 static String layout(){return "<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><TextView style='@style/sb33_quoted' a:layout_width='wrap_content' a:layout_height='wrap_content'/><TextView style='@style/sb33_plain' a:layout_width='wrap_content' a:layout_height='wrap_content'/><include layout='@layout/sb33_included'/><TextClock style='@style/sb33_clock' a:layout_width='wrap_content' a:layout_height='wrap_content'/></LinearLayout>";}
}
