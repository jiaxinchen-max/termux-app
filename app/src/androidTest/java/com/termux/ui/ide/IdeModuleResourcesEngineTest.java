package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeModuleResourcesEngineTest {
 private static Map<String,String> values(String xml){Map<String,String> files=new LinkedHashMap<>();files.put("values/values.xml",xml);return files;}
 @Test(timeout=120000) public void actualOriginalModuleTablesKeepPackageContextArraysStylesAndFrameworkSeparate()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
  assertNotNull(plugin.getClass().getClassLoader().loadClass("com.termux.ide.xml.OriginalModuleResources"));
  ResourcePlugin selector=IdeResourceArchives.selector(app,plugin);assertTrue(selector instanceof ResourcePlugin.PackageCompiler);
  Configuration requested=new Configuration(app.getResources().getConfiguration());requested.setLocale(Locale.US);
  Map<String,String> main=values("<resources><string name='value'>APP</string><string name='forward'>@source.code:string/alias</string><color name='accent'>#ff112233</color><style name='AppTheme' parent='@source.code:style/LibTheme'/></resources>");
  Map<String,String> source=values("<resources><string name='value'>SOURCE</string><string name='alias'>@string/value</string><string name='literal'>\\@kept</string><string-array name='mixed'><item>@string/alias</item><item>@external.code:string/alias</item><item>@app.code:string/value</item></string-array><style name='LibTheme' parent='@null'><item name='android:text'>@string/alias</item></style><style name='LibTheme.Child'><item name='android:alpha'>0.5</item></style></resources>");
  Map<String,String> external=values("<resources><string name='value'>EXTERNAL</string><string name='alias'>@string/value</string><color name='accent'>#ffcc00dd</color></resources>");
  List<ResourcePlugin.PackageValues> packages=Arrays.asList(new ResourcePlugin.PackageValues("project:library","source.code",true,source),new ResourcePlugin.PackageValues("aar:external","external.code",false,external));
  ResourcePlugin.ModuleSnapshot snapshot=((ResourcePlugin.PackageCompiler)selector).compilePackages(requested,"app.code",main,packages);
  assertEquals("APP",snapshot.resolve("@string/value").text);assertEquals("SOURCE",snapshot.resolve("@source.code:string/value").text);assertEquals("SOURCE",snapshot.resolve("@source.code:string/alias").text);assertEquals("SOURCE",snapshot.resolve("@string/forward").text);assertEquals("EXTERNAL",snapshot.resolve("@external.code:string/alias").text);assertEquals("#ff112233",snapshot.resolve("@color/accent").text);assertEquals("#ffcc00dd",snapshot.resolve("@external.code:color/accent").text);
  assertArrayEquals(new String[]{"SOURCE","EXTERNAL","APP"},snapshot.stringArray("@source.code:array/mixed"));assertEquals("@kept",snapshot.resolve("@source.code:string/literal").text);assertTrue(snapshot.resolve("@source.code:string/literal").literalString);
  assertEquals("@source.code:style/LibTheme",snapshot.styles().get("@style/AppTheme").parent);assertEquals("@source.code:string/alias",snapshot.styles().get("@source.code:style/LibTheme").items.get("android:text").text);assertEquals("@source.code:style/LibTheme",snapshot.styles().get("@source.code:style/LibTheme.Child").parent);
  assertNull(snapshot.resolve("@unknown.code:string/value"));assertEquals("OK",snapshot.resolve("@android:string/ok").text);assertTrue(snapshot instanceof ResourcePlugin.LinkedSnapshot);assertEquals(0,((ResourcePlugin.LinkedSnapshot)snapshot).resourceId("@source.code:string/value"));
  ResourcePlugin.ModuleSnapshot other=((ResourcePlugin.PackageCompiler)selector).compilePackages(requested,"app.code",values("<resources><string name='value'>OTHER</string></resources>"),Collections.emptyList());assertEquals("OTHER",other.resolve("@string/value").text);assertEquals("APP",snapshot.resolve("@string/value").text);assertNull(other.resolve("@source.code:string/value"));
  for(List<ResourcePlugin.PackageValues> invalid:Arrays.asList(Arrays.asList(packages.get(0),packages.get(0)),Collections.singletonList(new ResourcePlugin.PackageValues("spoof","android",false,external)))){
   try{((ResourcePlugin.PackageCompiler)selector).compilePackages(requested,"app.code",main,invalid);fail();}catch(java.io.IOException expected){}
  }
  IdeManifestSourcesUiTest.cache(app,"ide-module-resources-engine.json",new org.json.JSONObject().put("status","passed").put("actual_original_module_methods_in_art",true).put("independent_source_and_external_namespaces",true).put("originating_package_aliases_and_mixed_arrays",true).put("qualified_and_inferred_style_parent_and_items",true).put("literal_string_flags",true).put("shared_framework_unchanged",true).put("two_live_snapshots_isolated",true).put("unknown_namespace_duplicate_scope_framework_spoof_rejected",true).put("no_source_ids_synthesized",true).toString(2));
 }
}
