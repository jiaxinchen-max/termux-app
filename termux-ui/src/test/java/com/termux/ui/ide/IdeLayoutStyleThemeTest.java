package com.termux.ui.ide;

import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,qualifiers="mdpi")
public class IdeLayoutStyleThemeTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res;private IdeLayoutResources resources;private IdeLayoutPreview preview;
    @Before public void setUp()throws Exception{project=temporary.newFolder();res=new File(project,"res");assertTrue(new File(res,"values").mkdirs());assertTrue(new File(res,"layout").mkdir());}
    private void file(String path,String text)throws Exception{Files.write(new File(res,path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private void styles(String xml)throws Exception{file("values/styles.xml","<resources>"+xml+"</resources>");resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));}
    private static String item(String name,String value){return "<item name='"+name+"'>"+value+"</item>";}
    private static String style(String name,String items){return "<style name='"+name+"' parent=''>"+items+"</style>";}
    private static String tone(String name,String color){return style(name,item("tone",color));}
    private ViewGroup render(String children,String theme)throws Exception{
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,theme,p->{},(p,v)->{},(p,i)->{});
        ViewGroup root=(ViewGroup)preview.render(new IdeLayoutDocument("<LinearLayout"+NS+" a:orientation='vertical'>"+children+"</LinearLayout>"));root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));root.layout(0,0,300,300);return root;
    }
    private static int color(View v){return((TextView)v).getCurrentTextColor();}
    @Test public void inheritedStyleOverlayAppliesToSubtreeWithoutLeakingToSibling()throws Exception{
        styles(tone("Base","#ff0000")+tone("Blue","#0000ff")+style("Wrapper",item("android:theme","@style/Blue"))+"<style name='Wrapper.Child'/>"+style("Shared",item("android:textColor","?attr/tone")));
        ViewGroup root=render("<LinearLayout style='@style/Wrapper.Child'><TextView style='@style/Shared'/></LinearLayout><TextView style='@style/Shared'/>","@style/Base");assertEquals(Color.BLUE,color(((ViewGroup)root.getChildAt(0)).getChildAt(0)));assertEquals(Color.RED,color(root.getChildAt(1)));assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void xmlThemeAndExplicitNullOverrideStyleOverlay()throws Exception{
        styles(tone("Base","#ff0000")+tone("Blue","#0000ff")+tone("Green","#00ff00")+style("Styled",item("android:theme","@style/Blue")+item("android:textColor","?attr/tone")));
        ViewGroup root=render("<TextView style='@style/Styled' a:theme='@style/Green'/><TextView style='@style/Styled' a:theme='@null'/><TextView style='@style/Styled'/>","@style/Base");assertEquals(Color.GREEN,color(root.getChildAt(0)));assertEquals(Color.RED,color(root.getChildAt(1)));assertEquals(Color.BLUE,color(root.getChildAt(2)));
    }
    @Test public void themeSelectionOccursOnceButStyleIsResolvedAgainUnderNewTheme()throws Exception{
        styles(style("Base",item("tone","#ff0000")+item("widgetStyle","@style/Before"))+style("Blue",item("tone","#0000ff")+item("widgetStyle","@style/After"))+tone("Green","#00ff00")
            +style("Before",item("android:theme","@style/Blue")+item("android:text","before"))+style("After",item("android:theme","@style/Green")+item("android:text","after")+item("android:textColor","?attr/tone")));
        ViewGroup root=render("<TextView style='?attr/widgetStyle'/>","@style/Base");TextView view=(TextView)root.getChildAt(0);assertEquals("after",view.getText().toString());assertEquals(Color.BLUE,view.getCurrentTextColor());
    }
    @Test public void includeStyleOverlayWinsIncludedRootAndMergePropagates()throws Exception{
        file("layout/panel.xml","<TextView"+NS+" style='@style/Root'/>");file("layout/rows.xml","<merge><TextView style='@style/Text'/></merge>");
        styles(tone("Base","#ff0000")+tone("Blue","#0000ff")+tone("Green","#00ff00")+style("Slot",item("android:theme","@style/Green")+item("android:layout_width","40dp")+item("android:layout_height","20dp"))
            +style("Root",item("android:theme","@style/Blue")+item("android:textColor","?attr/tone")+item("android:layout_marginLeft","9dp")+item("android:layout_width","80dp")+item("android:layout_height","30dp"))+style("Text",item("android:textColor","?attr/tone")));
        ViewGroup root=render("<include layout='@layout/panel' style='@style/Slot'/><include layout='@layout/panel'/><include layout='@layout/rows' style='@style/Slot'/><TextView style='@style/Text'/>","@style/Base");assertEquals(Color.GREEN,color(root.getChildAt(0)));assertEquals(40,root.getChildAt(0).getWidth());assertEquals(20,root.getChildAt(0).getHeight());assertEquals(0,root.getChildAt(0).getLeft());assertEquals(Color.BLUE,color(root.getChildAt(1)));assertEquals(9,root.getChildAt(1).getLeft());assertEquals(Color.GREEN,color(root.getChildAt(2)));assertEquals(Color.RED,color(root.getChildAt(3)));
    }
    @Test public void widgetDefaultsAndTextAppearanceDoNotSelectInflaterOverlay()throws Exception{
        styles(style("Base",item("tone","#ff0000")+item("android:textViewStyle","@style/Default"))+tone("Blue","#0000ff")+style("Default",item("android:theme","@style/Blue")+item("android:textAppearance","@style/Appearance"))
            +style("Appearance",item("android:theme","@style/Blue")+item("android:textColor","?attr/tone")));
        ViewGroup root=render("<TextView/>","@style/Base");assertEquals(Color.RED,color(root.getChildAt(0)));assertTrue(preview.warnings.toString().contains("unsupported textAppearance item"));
    }
    @Test public void ambientThemeAttributeIsLowerPriorityThanExplicitStyleOrXmlNull()throws Exception{
        styles(style("Base",item("tone","#ff0000")+item("android:theme","@style/Blue"))+tone("Blue","#0000ff")+tone("Green","#00ff00")+style("Styled",item("android:theme","@style/Green")+item("android:textColor","?attr/tone")));
        // Disable the ambient overlay on the parent so the three children inherit Base directly.
        IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout"+NS+" a:theme='@null'><TextView a:textColor='?attr/tone'/><TextView style='@style/Styled'/><TextView style='@style/Styled' a:theme='@null'/></LinearLayout>");
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"@style/Base",p->{},(p,v)->{},(p,i)->{});ViewGroup root=(ViewGroup)preview.render(model);assertEquals(Color.BLUE,color(root.getChildAt(0)));assertEquals(Color.GREEN,color(root.getChildAt(1)));assertEquals(Color.RED,color(root.getChildAt(2)));
    }
    @Test public void invalidOverlayChainsWarnAndReferencesAndUndoRemainIntact()throws Exception{
        styles(tone("Base","#ff0000")+"<style name='Cycle' parent='Cycle'/>"+style("Bad",item("android:theme","@style/Cycle")+item("android:textColor","?attr/tone"))+style("External",item("android:theme","@android:style/Theme.Material")));
        render("<TextView style='@style/Bad'/><TextView style='@style/External'/>","@style/Base");assertTrue(preview.warnings.toString().contains("style parent cycle"));assertTrue(preview.warnings.toString().contains("unsupported preview theme"));
        String xml="<TextView"+NS+" style='@style/Bad' a:text='Original'/>";IdeLayoutDocument model=new IdeLayoutDocument(xml);model.setAttribute("","a:text","Edited");String edited=model.xml();preview.render(model);assertEquals(edited,model.xml());model.undo();assertEquals(xml,model.xml());assertFalse(model.canUndo());
    }
}
