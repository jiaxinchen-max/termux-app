package com.termux.ui.ide;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutGraphicsWidgetsTest {
 @Test public void paletteSizesAreBoundedLeavesAndUndoIsAtomic()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");
  for(String tag:Arrays.asList("SurfaceView","TextureView","VideoView","QuickContactBadge"))model.add("",tag);
  String before=model.xml();for(int i=0;i<4;i++){assertEquals(i==3?"48dp":"160dp",model.element(""+i).getAttributeNS(IdeLayoutDocument.ANDROID,"layout_width"));try{model.add(""+i,"TextView");fail("SDK leaf accepted child");}catch(java.io.IOException correct){}}
  assertEquals(before,model.xml());model.setAttribute("1","android:alpha","0.5");model.undo();assertEquals(before,model.xml());assertEquals(5,model.items().size());
 }
 @Test public void optionalPluginAndUnsupportedTextureFieldsPreserveXml()throws Exception{
  for(String tag:Arrays.asList("SurfaceView","TextureView","VideoView","QuickContactBadge")){IdeLayoutDocument model=new IdeLayoutDocument("<"+tag+" xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:background='#123456'/>");String before=model.xml();IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(model));assertTrue(preview.requiresDrawablePlugin);assertEquals(before,model.xml());if(tag.equals("TextureView"))assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("background"));}
 }
 @Test public void pluginImageReferencesRequestArchiveBeforePluginCreatesTheirSdkView()throws Exception{
  for(String tag:Arrays.asList("ImageButton","QuickContactBadge")){IdeLayoutDocument model=new IdeLayoutDocument("<"+tag+" xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:src='@android:drawable/ic_menu_info_details'/>");IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});preview.render(model);assertTrue(preview.usesImageArchive);assertTrue(preview.requiresDrawablePlugin);}
 }
 @Test public void contactExposesImageFieldsWithoutBecomingContainer()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<QuickContactBadge/>");assertFalse(IdeLayoutDocument.container("QuickContactBadge"));assertTrue(IdeLayoutWidgets.hints("QuickContactBadge").contains("tint"));assertTrue(model.attributes("").toString(),model.suggestedAttributes("").contains("android:scaleType"));
 }
}
