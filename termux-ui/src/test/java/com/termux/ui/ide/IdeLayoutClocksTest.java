package com.termux.ui.ide;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutClocksTest {
 @Test public void clocksAreLeafWidgetsAndFitNativeTextSwitcherSlots()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<TextSwitcher xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");model.add("","Chronometer");model.add("","TextClock");String before=model.xml();assertEquals("Elapsed %s",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"format"));try{model.add("","DigitalClock");fail("Switcher exceeded two slots");}catch(java.io.IOException expected){}assertEquals(before,model.xml());for(String tag:Arrays.asList("Chronometer","TextClock","DigitalClock"))assertFalse(IdeLayoutDocument.container(tag));model.setAttribute("1","android:timeZone","UTC");model.undo();assertEquals(before,model.xml());
 }
 @Test public void missingClockPluginPreservesSourceAndShowsEnableRequirement()throws Exception{
  for(String tag:Arrays.asList("Chronometer","TextClock","DigitalClock")){IdeLayoutDocument model=new IdeLayoutDocument("<"+tag+" xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");String before=model.xml();IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(model));assertTrue(preview.requiresDrawablePlugin);assertEquals(before,model.xml());}
 }
}
