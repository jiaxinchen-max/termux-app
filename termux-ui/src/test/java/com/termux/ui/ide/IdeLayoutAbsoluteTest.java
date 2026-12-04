package com.termux.ui.ide;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutAbsoluteTest {
 @Test public void absoluteCoordinatesAreContextualAndKeepHistory()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");model.add("","AbsoluteLayout");model.add("0","TextView");assertEquals("160dp",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_height"));assertTrue(IdeLayoutDocument.container("android.widget.AbsoluteLayout"));assertTrue(model.suggestedAttributes("0/0").contains("android:layout_x"));assertTrue(model.suggestedAttributes("0/0").contains("android:layout_y"));assertFalse(model.suggestedAttributes("0").contains("android:layout_x"));String before=model.xml();model.setAttribute("0/0","android:layout_x","-4dp");model.undo();assertEquals(before,model.xml());assertEquals(3,model.items().size());
 }
 @Test public void pluginAbsentDoesNotReplaceCoordinateSource()throws Exception{
  String xml="<AbsoluteLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'><TextView android:layout_x='8dp' android:layout_y='12dp'/></AbsoluteLayout>";IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(model));assertTrue(preview.requiresDrawablePlugin);assertEquals(xml,model.xml());
 }
}
