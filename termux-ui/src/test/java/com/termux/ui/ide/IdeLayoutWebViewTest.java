package com.termux.ui.ide;
import android.content.Context;
import android.view.*;
import android.widget.*;
import com.termux.ide.plugin.api.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutWebViewTest {
 private final Context context=RuntimeEnvironment.getApplication();
 private static DrawablePlugin plugin(WidgetPlugin widgets){return new DrawablePlugin(){public int protocol(){return 1;}public android.graphics.drawable.Drawable vector(String xml){return null;}public WidgetPlugin widgets(){return widgets;}};}
 private abstract static class Widgets implements WidgetPlugin {public String[] attributes(String tag){return new String[0];}public View create(Context c,String tag){return new FrameLayout(c);}public boolean apply(View v,String n,String val,Values values){return false;}}
 @Test public void webContainerKeepsNativeOverlayCoordinatesAndHistory()throws Exception{
  IdeLayoutDocument model=new IdeLayoutDocument("<FrameLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");model.add("","WebView");model.add("0","TextView");assertTrue(IdeLayoutDocument.container("android.webkit.WebView"));assertEquals("160dp",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_width"));assertEquals("120dp",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_height"));assertTrue(model.suggestedAttributes("0/0").contains("android:layout_x"));String before=model.xml();model.setAttribute("0/0","android:layout_x","8dp");model.undo();assertEquals(before,model.xml());
 }
 @Test public void absentPluginDoesNotInstantiateWebViewOrRewritePages()throws Exception{
  String xml="<android.webkit.WebView xmlns:android='"+IdeLayoutDocument.ANDROID+"' appPage='file:///private/index.html'/>";IdeLayoutDocument model=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(context,Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertTrue(preview.render(model) instanceof LinearLayout);assertTrue(preview.requiresDrawablePlugin);assertEquals(xml,model.xml());assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("appPage"));
 }
 @Test public void clearDetachesEveryRootAndAttemptsEveryRelease()throws Exception{
  FrameLayout owner=new FrameLayout(context);View first=new View(context),second=new View(context);owner.addView(first);owner.addView(second);List<View> released=new ArrayList<>();DrawablePlugin plugin=plugin(new Widgets(){@Override public void release(View root){assertEquals(0,owner.getChildCount());assertNull(root.getParent());released.add(root);if(root==first)throw new IllegalStateException("probe");}});
  try{IdeLayoutPreview.clear(owner,plugin);fail("cleanup failure lost");}catch(IllegalStateException expected){assertEquals("probe",expected.getMessage());}assertEquals(Arrays.asList(first,second),released);assertEquals(0,owner.getChildCount());
 }
 @Test public void failedEditableRenderReleasesAcquiredOptionalViews()throws Exception{
  List<View> acquired=new ArrayList<>(),released=new ArrayList<>();WidgetPlugin widgets=new Widgets(){@Override public View create(Context c,String tag){if(!acquired.isEmpty())throw new IllegalStateException("second construction failed");View v=new FrameLayout(c);acquired.add(v);return v;}@Override public void release(View v){released.add(v);}};
  IdeLayoutPreview preview=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin(widgets),p->{},(p,v)->{},(p,i)->{});try{preview.render(new IdeLayoutDocument("<LinearLayout><WebView/><WebView/></LinearLayout>"));fail("failed construction accepted");}catch(IllegalArgumentException correct){assertTrue(correct.getCause() instanceof IllegalStateException);}assertEquals(acquired,released);assertEquals(1,released.size());
 }
}
