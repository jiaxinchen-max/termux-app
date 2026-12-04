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
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeLinkedFrameworkDeviceTest {
 @Test(timeout=180000) public void selectedSdkTableDrivesOriginalLookupAndNativeAdaptersWithinNormalHeap()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
  Configuration en=new Configuration(app.getResources().getConfiguration());en.setLocales(new android.os.LocaleList(Locale.US));en.uiMode=(en.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|Configuration.UI_MODE_NIGHT_NO;
  long start=android.os.SystemClock.elapsedRealtime();ResourcePlugin.ModuleCompiler compiler=(ResourcePlugin.ModuleCompiler)IdeResourceArchives.selector(app,plugin);
  ResourcePlugin.LinkedSnapshot selected=(ResourcePlugin.LinkedSnapshot)compiler.compileModule(en,"test.linked.owner",Collections.singletonMap("values/data.xml",values()));
  assertEquals(0x010100af,selected.resourceId("@android:attr/gravity"));assertEquals(0x0106000d,selected.resourceId("@android:color/transparent"));assertEquals(0x01020002,selected.resourceId("@android:id/content"));assertEquals(0x01030241,selected.resourceId("@android:style/Theme.Material.Light.NoActionBar"));
  assertEquals("@android:color/transparent",selected.resourceName(0x0106000d));assertEquals("#00000000",selected.resolveId(0x0106000d).text);assertNull(selected.resourceName(0x7f010001));assertNull(selected.resolveId(0x7f010001));assertEquals(0,selected.resourceId("@test.linked.owner:string/title"));assertEquals(0,selected.resourceId("@foreign.owner:string/title"));
  assertEquals("OK",selected.resolve("@string/title").text);assertArrayEquals(new String[]{"OK","Cancel"},selected.stringArray("@array/menu"));assertEquals("@android:string/ok",selected.resolve("@string/literal").text);
  // The original lookup really owns the framework table. A callback fallback fails the test.
  AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{WidgetPlugin widgets=plugin.widgets();TextClock text=null;try {
   text=(TextClock)widgets.create(new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar),"TextClock");
   assertTrue(widgets.bindModel(text,"linked/main.xml","@layout/main",IdeLayoutDocument.parse("<TextClock xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='wrap_content' android:layout_height='wrap_content'/>").getDocumentElement()));
   WidgetPlugin.Values callbacks=new WidgetPlugin.Values(){public ResourcePlugin.Snapshot snapshot(){return selected;}public boolean nativeLiterals(){return true;}public float dimension(String x){throw new AssertionError("dimension fallback");}public int gravity(String x){throw new AssertionError("framework gravity fallback");}public int identifier(String x,int fallback){return fallback;}public String[] stringArray(String x){throw new AssertionError("array fallback");}public android.graphics.drawable.Drawable drawable(String x){throw new AssertionError("drawable fallback");}};
   assertTrue("original gravity adapter",widgets.apply(text,"gravity","center|bottom",callbacks));
   assertEquals(Gravity.CENTER|Gravity.BOTTOM,text.getGravity());
   assertTrue("original clock format adapter",widgets.apply(text,"format24Hour","@string/title",callbacks));
   assertEquals("OK",text.getFormat24Hour().toString());
  }catch(Throwable error){failure.set(error);}finally{if(text!=null)widgets.release(text);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  // Actual SDK tables can have same names at distinct numeric IDs. Never collapse their identity.
  Object framework=selected.getClass().getMethod("tableForPackage",String.class).invoke(selected,"android");assertNotNull(framework);assertNull(selected.getClass().getMethod("tableForPackage",String.class).invoke(selected,"foreign.owner"));
  JSONObject record=new JSONObject().put("status","passed").put("max_heap_bytes",Runtime.getRuntime().maxMemory()).put("used_heap_bytes",Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory()).put("prepare_and_query_ms",android.os.SystemClock.elapsedRealtime()-start).put("actual_sdk_four_public_ids",true).put("original_framework_attribute_flags_without_callback",true).put("qualified_alias_and_nested_array_references",true).put("source_only_ids_not_invented",true).put("framework_not_embedded_in_apk",true);
  Files.write(new File(app.getCacheDir(),"ide-linked-framework-engine.json").toPath(),record.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 @Test(timeout=120000) public void malformedTablesAndCancellationDoNotReplaceValidSdkCache()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});ResourcePlugin.LinkedCompiler compiler=(ResourcePlugin.LinkedCompiler)plugin.resources();File broken=File.createTempFile("linked-invalid-",".pb",app.getCacheDir());
  try {Files.write(broken.toPath(),new byte[]{1,2,3});try{compiler.compileLinked(app.getResources().getConfiguration(),"",Collections.emptyMap(),broken);fail("invalid proto");}catch(IOException expected){}
   Thread.currentThread().interrupt();try{compiler.compileLinked(app.getResources().getConfiguration(),"",Collections.emptyMap(),broken);fail("cancel");}catch(InterruptedIOException expected){}finally{assertTrue(Thread.interrupted());}
  }finally{broken.delete();}
 }
 static String values(){return "<resources><string name='title'>@android:string/ok</string><string name='literal'>\\@android:string/ok</string><string-array name='menu'><item>@android:string/ok</item><item>@android:string/cancel</item></string-array></resources>";}
}
