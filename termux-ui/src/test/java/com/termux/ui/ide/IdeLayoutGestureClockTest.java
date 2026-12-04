package com.termux.ui.ide;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutGestureClockTest {
 @Test public void gestureIsContainerClockIsLeafAndHistoryKeepsChild()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");model.add("","AnalogClock");model.add("","GestureOverlayView");model.add("1","TextView");assertTrue(IdeLayoutDocument.container("android.gesture.GestureOverlayView"));assertFalse(IdeLayoutDocument.container("AnalogClock"));assertEquals("120dp",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_width"));assertEquals("160dp",model.element("1").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_height"));String before=model.xml();model.setAttribute("1","android:fadeOffset","321");model.undo();assertEquals(before,model.xml());assertEquals(4,model.items().size());
 }
 @Test public void hintsOnlyOfferPublicGestureFieldsAndClockBlendChoices(){assertFalse(IdeLayoutWidgets.hints("GestureOverlayView").contains("fadeDuration"));assertTrue(IdeLayoutWidgets.hints("GestureOverlayView").contains("gestureStrokeWidth"));assertEquals(Arrays.asList("single","multiple"),IdeLayoutWidgets.choices("gestureStrokeType"));assertEquals(IdeLayoutWidgets.choices("tintMode"),IdeLayoutWidgets.choices("hand_secondTintMode"));}
 @Test public void sdk28WithoutOptionalPluginKeepsClockGestureSources()throws Exception{for(String tag:Arrays.asList("AnalogClock","android.gesture.GestureOverlayView")){String xml="<"+tag+"/>";IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(model));assertTrue(preview.requiresDrawablePlugin);assertEquals(xml,model.xml());}}
}
