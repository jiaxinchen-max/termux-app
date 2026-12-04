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
public class IdeOriginalValuesDeviceTest {
 @Test(timeout=150000) public void originalTablesDecodeTypedReferencesArraysAndFeedPreviewWithoutArchive()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});ResourcePlugin engine=plugin.resources();assertNotNull(engine);Configuration en=config(app,Locale.US,false);Map<String,String> files=new LinkedHashMap<>();
  files.put("values/data.xml",values("Base\\nSnow \\u2603"));files.put("values-en-rUS/data.xml","<resources><string name='title'>US\\nSnow \\u2603</string></resources>");files.put("values-night/data.xml","<resources><string name='title'>Night</string></resources>");ResourcePlugin.Snapshot snapshot=engine.compile(en,files);assertNotNull(snapshot);assertEquals("US\nSnow ☃",snapshot.resolve("@string/alias").text);assertEquals("@string/title",snapshot.resolve("@string/literal").text);assertTrue(snapshot.resolve("@string/literal").literalString);assertEquals("42",snapshot.resolve("@integer/hex").text);assertEquals("-7",snapshot.resolve("@integer/negative").text);assertEquals("true",snapshot.resolve("@bool/enabled").text);assertEquals("#ff112233",snapshot.resolve("@color/ink").text);assertEquals("-2.5dp",snapshot.resolve("@dimen/offset").text);assertNull(snapshot.resolve("@android:string/title"));assertArrayEquals(new String[]{"US\nSnow ☃","One\nItem","@string/title"},snapshot.stringArray("@array/menu"));String[] edited=snapshot.stringArray("@array/menu");edited[0]="changed";assertEquals("US\nSnow ☃",snapshot.stringArray("@array/menu")[0]);files.clear();assertEquals("US\nSnow ☃",snapshot.resolve("@string/title").text);try{snapshot.values().put("@string/new","bad");fail();}catch(UnsupportedOperationException expected){}
  Map<String,String> night=new LinkedHashMap<>();night.put("values/data.xml",values("Base"));night.put("values-night/data.xml","<resources><string name='title'>Night</string></resources>");assertEquals("Night",engine.compile(config(app,Locale.FRANCE,true),night).resolve("@string/title").text);
  for(String invalid:new String[]{"<!DOCTYPE resources [<!ENTITY x SYSTEM 'file:///system/build.prop'>]><resources><string name='x'>&x;</string></resources>","<other/>","<resources><string name='broken'>", "<resources><string name='x'>a</string><string name='x'>b</string></resources>"})try{engine.compile(en,Collections.singletonMap("values/bad.xml",invalid));fail("Accepted malformed values");}catch(IOException expected){}
  try{Thread.currentThread().interrupt();engine.compile(en,Collections.emptyMap());fail();}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
  File project=new File(app.getCacheDir(),"original-values-"+UUID.randomUUID()),layout=new File(project,"res/layout/main.xml"),data=new File(project,"res/values/data.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(data.getParentFile().mkdirs());Files.write(data.toPath(),values("Preview\\nSnow \\u2603").getBytes(StandardCharsets.UTF_8));String xml="<LinearLayout xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='match_parent' a:layout_height='wrap_content' a:orientation='vertical'><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='@string/alias' a:textColor='@color/ink'/><TextView a:layout_width='wrap_content' a:layout_height='wrap_content' a:text='@string/literal'/><Spinner a:layout_width='wrap_content' a:layout_height='wrap_content' a:entries='@array/menu'/><ListView a:layout_width='match_parent' a:layout_height='160dp' a:entries='@array/menu'/></LinearLayout>";Files.write(layout.toPath(),xml.getBytes(StandardCharsets.UTF_8));
  try{
   IdeLayoutResources resources=IdeLayoutResources.read(project,layout,engine,en);assertNotNull(resources.styles.originalValues);assertTrue(resources.warnings.toString(),resources.warnings.isEmpty());AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
    Context context=new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});LinearLayout root=(LinearLayout)preview.render(new IdeLayoutDocument(xml));assertEquals("Preview\nSnow ☃",((TextView)root.getChildAt(0)).getText().toString());assertEquals(0xff112233,((TextView)root.getChildAt(0)).getCurrentTextColor());assertEquals("@string/title",((TextView)root.getChildAt(1)).getText().toString());for(int i=2;i<4;i++){Adapter adapter=((AdapterView<?>)root.getChildAt(i)).getAdapter();assertEquals(3,adapter.getCount());assertEquals("Preview\nSnow ☃",adapter.getItem(0));assertEquals("One\nItem",adapter.getItem(1));assertEquals("@string/title",adapter.getItem(2));}assertFalse(preview.usesImageArchive);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());FrameLayout canvas=new FrameLayout(context);canvas.addView(root);IdeLayoutPreview.clear(canvas,plugin);
   }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  }finally{delete(project);}
  Files.write(new File(app.getCacheDir(),"ide-original-values.json").toPath(),new JSONObject().put("status","passed").put("original_table_extractor_and_resource_table",true).put("locale_night_per_name_config_selection",true).put("strings_escapes_aliases_and_literal_reference_text",true).put("integer_hex_negative_bool_color_dimension",true).put("arrays_native_spinner_and_list_without_archive",true).put("immutable_snapshot_and_fresh_arrays",true).put("malformed_dtd_duplicate_and_cancel_guards",true).put("foreign_namespace_not_guessed",true).toString(2).getBytes(StandardCharsets.UTF_8));
 }
 static String values(String title){return "<resources><string name='title'>"+title+"</string><string name='alias'>@string/title</string><string name='literal'>\\@string/title</string><integer name='hex'>0x2a</integer><integer name='negative'>-7</integer><bool name='enabled'>true</bool><color name='ink'>#123</color><dimen name='offset'>-2.5dp</dimen><string-array name='menu'><item>@string/title</item><item>One\\nItem</item><item>\\@string/title</item></string-array></resources>";}
 private static Configuration config(Context c,Locale locale,boolean night){Configuration p=new Configuration(c.getResources().getConfiguration());p.setLocales(new LocaleList(locale));p.uiMode=(p.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(night?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);return p;}
 private static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
}
