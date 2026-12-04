package com.termux.ui.ide;

import android.content.res.Configuration;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE)
public class IdeDependencyStylesTest {
 private static ResourcePlugin.Style style(String parent,String value){return new ResourcePlugin.Style(parent,false,Collections.singletonMap("android:text",new ResourcePlugin.Value(value,true)));}
 private static IdeLayoutStyles styles(Map<String,ResourcePlugin.Style> bags,boolean module)throws Exception {
  ResourcePlugin.StyleSnapshot raw=new ResourcePlugin.StyleSnapshot(){public Map<String,ResourcePlugin.Style> styles(){return bags;}public Map<String,String> values(){return Collections.emptyMap();}public ResourcePlugin.Value resolve(String ref){return null;}public String[] stringArray(String ref){return new String[0];}};
  ResourcePlugin.ModuleSnapshot named=new ResourcePlugin.ModuleSnapshot(){public String namespace(){return "app.code";}public Map<String,ResourcePlugin.Style> styles(){return raw.styles();}public Map<String,String> values(){return raw.values();}public ResourcePlugin.Value resolve(String ref){return null;}public String[] stringArray(String ref){return new String[0];}};
  ResourcePlugin compiler=new ResourcePlugin(){public Selection order(Configuration c,String[] q){return new Selection(new int[0],new int[0]);}public Snapshot compile(Configuration c,Map<String,String> files){return module?named:raw;}};
  return IdeLayoutStyles.read(Collections.emptyMap(),Collections.emptyList(),compiler,new Configuration());
 }
 @Test public void qualifiedParentsKeepLiteralMetadataAndRejectUnknownPackages()throws Exception {
  Map<String,ResourcePlugin.Style> bags=new LinkedHashMap<>();bags.put("@style/App",new ResourcePlugin.Style("@source.code:style/Child",false,Collections.emptyMap()));bags.put("@source.code:style/Child",new ResourcePlugin.Style("@external.code:style/Base",true,Collections.emptyMap()));bags.put("@external.code:style/Base",style("","@string/literal"));
  List<String> warnings=new ArrayList<>();IdeLayoutStyles.Resolver resolver=new IdeLayoutStyles.Resolver(styles(bags,true),warnings::add);
  assertEquals("@string/literal",resolver.items("@style/App").get("android:text"));assertTrue(resolver.literals("@style/App").contains("android:text"));assertTrue(warnings.toString(),warnings.isEmpty());assertNull(resolver.items("@unknown.code:style/Base"));assertFalse(resolver.selectedStyle("@unknown.code:style/Base"));
  assertNull(new IdeLayoutStyles.Resolver(styles(bags,false),warnings::add).items("@source.code:style/Child"));
 }
 @Test public void packageCyclesDoNotApplyPartialItemsOrLeakIntoOtherChains()throws Exception {
  Map<String,ResourcePlugin.Style> bags=new LinkedHashMap<>();bags.put("@style/A",style("@source.code:style/B","APP"));bags.put("@source.code:style/B",style("@style/A","SOURCE"));bags.put("@external.code:style/Base",style("","SAFE"));List<String> warnings=new ArrayList<>();IdeLayoutStyles.Resolver resolver=new IdeLayoutStyles.Resolver(styles(bags,true),warnings::add);
  assertNull(resolver.items("@style/A"));assertTrue(warnings.toString().contains("style parent cycle"));assertEquals("SAFE",resolver.items("@external.code:style/Base").get("android:text"));
 }
}
