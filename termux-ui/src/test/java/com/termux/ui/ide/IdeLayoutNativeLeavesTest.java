package com.termux.ui.ide;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutNativeLeavesTest {
 @Rule public final org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
 @Test public void nativeLeavesRejectXmlChildrenAndKeepBatchHistory()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");
  for(String tag:Arrays.asList("NumberPicker","CalendarView"))model.add("",tag);
  String before=model.xml();for(String path:Arrays.asList("0","1"))try{model.add(path,"TextView");fail("Generated leaf accepted XML child");}catch(java.io.IOException correct){}
  assertEquals(before,model.xml());model.setAttribute("1","style","@android:style/Widget.Holo.Light.CalendarView");model.undo();assertEquals(before,model.xml());assertEquals(3,model.items().size());
 }
 @Test public void missingNativeLeafPluginKeepsSourceAndRequiresEnable()throws Exception{
  for(String tag:Arrays.asList("NumberPicker","CalendarView")){IdeLayoutDocument model=new IdeLayoutDocument("<"+tag+" xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");String before=model.xml();IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(model));assertTrue(preview.requiresDrawablePlugin);assertEquals(before,model.xml());}
 }
 @Test public void originalStyleExpansionKeepsSdkConstructorParentAndExplicitOverride()throws Exception{
  java.io.File project=temporary.newFolder("native-style"),layout=new java.io.File(project,"res/layout/main.xml"),values=new java.io.File(project,"res/values/styles.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(values.getParentFile().mkdirs());
  String xml="<CalendarView xmlns:android='"+IdeLayoutDocument.ANDROID+"' style='@style/Local' android:firstDayOfWeek='7'/>";
  java.nio.file.Files.write(layout.toPath(),xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));java.nio.file.Files.write(values.toPath(),"<resources><style name='Local' parent='android:Widget.Holo.Light.CalendarView'><item name='android:firstDayOfWeek'>2</item><item name='android:shownWeekCount'>5</item></style></resources>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
  Map<String,Set<String>> named=Collections.singletonMap("CalendarView",Collections.singleton("@android:style/Widget.Holo.Light.CalendarView"));List<String> warnings=new ArrayList<>();IdeLayoutExpansion.Item item=new IdeLayoutExpansion(IdeLayoutResources.read(project,layout),"",warnings::add,named).expand(new IdeLayoutDocument(xml).element(""));assertEquals("@android:style/Widget.Holo.Light.CalendarView",item.element.getAttribute("style"));assertEquals("7",item.element.getAttributeNS(IdeLayoutDocument.ANDROID,"firstDayOfWeek"));assertEquals("5",item.element.getAttributeNS(IdeLayoutDocument.ANDROID,"shownWeekCount"));assertTrue(warnings.toString(),warnings.isEmpty());
 }
 @Test public void sdkConstructorMetadataDoesNotApplyCalendarStyleToNumberPicker()throws Exception{
  Map<String,Set<String>> named=Collections.singletonMap("CalendarView",Collections.singleton("@android:style/Widget.Holo.Light.CalendarView"));List<String> warnings=new ArrayList<>();IdeLayoutDocument model=new IdeLayoutDocument("<NumberPicker style='@android:style/Widget.Holo.Light.CalendarView'/>");IdeLayoutExpansion.Item item=new IdeLayoutExpansion(new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",warnings::add,named).expand(model.element(""));assertFalse(item.element.hasAttribute("style"));assertTrue(warnings.toString(),warnings.toString().contains("unsupported native style for NumberPicker"));
 }
}
