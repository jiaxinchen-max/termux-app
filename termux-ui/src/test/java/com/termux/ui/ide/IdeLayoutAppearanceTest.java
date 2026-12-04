package com.termux.ui.ide;

import android.graphics.*;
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
public class IdeLayoutAppearanceTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res;private IdeLayoutResources resources;private IdeLayoutPreview preview;
    @Before public void setUp()throws Exception{project=temporary.newFolder();res=new File(project,"res");assertTrue(new File(res,"values").mkdirs());assertTrue(new File(res,"layout").mkdir());}
    private void file(String path,String text)throws Exception{Files.write(new File(res,path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private void styles(String xml)throws Exception{file("values/styles.xml","<resources>"+xml+"</resources>");resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));}
    private static String item(String name,String value){return "<item name='android:"+name+"'>"+value+"</item>";}
    private static String style(String name,String items){return "<style name='"+name+"' parent=''>"+items+"</style>";}
    private ViewGroup render(String children,String theme)throws Exception{
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,theme,p->{},(p,v)->{},(p,i)->{});
        ViewGroup root=(ViewGroup)preview.render(new IdeLayoutDocument("<LinearLayout"+NS+" a:orientation='vertical'>"+children+"</LinearLayout>"));
        root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));root.layout(0,0,300,300);return root;
    }
    @Test public void directXmlStyleWidgetAndThemeValuesOverrideAppearance()throws Exception{
        styles(style("Appearance",item("textColor","#0000ff")+item("textSize","22sp")+item("textStyle","bold"))
            +style("Widget",item("textAppearance","@style/Appearance")+item("textStyle","italic"))+style("Direct",item("textColor","#00ff00"))
            +style("Theme",item("textViewStyle","@style/Widget")+item("textColor","#ff0000")+item("textSize","17sp")));
        ViewGroup root=render("<TextView style='@style/Direct' a:textColor='#123456'/><TextView style='@style/Direct'/><TextView/>","@style/Theme");
        int[] colors={0xff123456,Color.GREEN,Color.RED};for(int i=0;i<3;i++){TextView v=(TextView)root.getChildAt(i);assertEquals(colors[i],v.getCurrentTextColor());assertEquals(17f,v.getTextSize(),.01f);assertEquals(Typeface.ITALIC,v.getTypeface().getStyle());}
        assertEquals(Color.BLUE,((TextView)render("<TextView a:textAppearance='@style/Appearance'/>","").getChildAt(0)).getCurrentTextColor());
    }
    @Test public void inheritedAppearanceUsesPerSubtreeThemeAndOnlyTextItems()throws Exception{
        styles(style("Base",item("textColor","?android:attr/colorAccent")+item("textSize","20sp")+item("layout_width","1dp")+item("padding","40dp")+item("text","not text content"))
            +"<style name='Base.Child'>"+item("textStyle","bold|italic")+"</style>"+style("Theme",item("colorAccent","#123456")+item("textAppearance","@style/Base.Child"))
            +style("Overlay",item("colorAccent","#654321")));
        ViewGroup root=render("<TextView a:layout_width='80dp' a:layout_height='30dp' a:text='Original'/><TextView a:theme='@style/Overlay' a:layout_width='70dp' a:layout_height='30dp'/>","@style/Theme");
        TextView first=(TextView)root.getChildAt(0),second=(TextView)root.getChildAt(1);assertEquals(0xff123456,first.getCurrentTextColor());assertEquals(0xff654321,second.getCurrentTextColor());assertEquals(Typeface.BOLD_ITALIC,first.getTypeface().getStyle());assertEquals(80,first.getWidth());assertEquals(0,first.getPaddingLeft());assertEquals("Original",first.getText().toString());assertTrue(preview.warnings.toString().contains("unsupported textAppearance item"));
    }
    @Test public void hintFontCapsSpacingAndExplicitFalseRenderNatively()throws Exception{
        styles(style("Appearance",item("textColorHint","#882244")+item("fontFamily","monospace")+item("typeface","serif")+item("textAllCaps","true")+item("letterSpacing","0.08")+item("textStyle","bold")));
        ViewGroup root=render("<TextView a:textAppearance='@style/Appearance' a:text='Mixed case'/><TextView a:textAppearance='@style/Appearance' a:text='Mixed case' a:textAllCaps='false' a:letterSpacing='0'/>","");
        TextView first=(TextView)root.getChildAt(0),second=(TextView)root.getChildAt(1);assertEquals(0xff882244,first.getCurrentHintTextColor());assertEquals(Typeface.create("monospace",Typeface.BOLD),first.getTypeface());assertEquals(.08f,first.getLetterSpacing(),.001f);assertEquals("MIXED CASE",first.getTransformationMethod().getTransformation(first.getText(),first).toString());assertEquals(0f,second.getLetterSpacing(),.001f);assertNull(second.getTransformationMethod());
    }
    @Test public void nullMissingCyclesAndExternalAppearancesDoNotAlterSourceOrHistory()throws Exception{
        styles(style("Appearance",item("textColor","#0000ff"))+style("Theme",item("textAppearance","@style/Appearance"))+"<style name='Cycle' parent='Cycle'/>");
        ViewGroup root=render("<TextView a:textAppearance='@null'/><TextView a:textAppearance='@style/Missing'/><TextView a:textAppearance='@style/Cycle'/><TextView a:textAppearance='@android:style/TextAppearance.Material'/>","@style/Theme");
        assertEquals(4,root.getChildCount());assertNotEquals(Color.BLUE,((TextView)root.getChildAt(0)).getCurrentTextColor());assertTrue(preview.warnings.toString().contains("missing style"));assertTrue(preview.warnings.toString().contains("style parent cycle"));assertTrue(preview.warnings.toString().contains("unsupported style"));
        String xml="<TextView"+NS+" a:textAppearance='@style/Appearance'/>";IdeLayoutDocument model=new IdeLayoutDocument(xml);model.setAttribute("","a:textAllCaps","true");String edited=model.xml();preview.render(model);assertEquals(edited,model.xml());assertTrue(model.suggestedAttributes("").contains("a:textAppearance"));assertEquals(Arrays.asList("true","false"),model.attributeChoices("","a:textAllCaps"));model.undo();assertEquals(xml,model.xml());assertFalse(model.canUndo());
    }
    @Test public void includeDoesNotReapplyAppearanceAsLayoutParameters()throws Exception{
        file("layout/panel.xml","<TextView"+NS+" a:textAppearance='@style/Appearance' a:layout_width='80dp' a:layout_height='30dp' a:layout_marginLeft='9dp'/>");
        styles(style("Appearance",item("textColor","#123456")+item("layout_marginLeft","50dp")));
        View child=render("<include layout='@layout/panel' a:layout_width='40dp' a:layout_height='20dp'/>","").getChildAt(0);assertEquals(40,child.getWidth());assertEquals(20,child.getHeight());assertEquals(0,child.getLeft());assertEquals(0xff123456,((TextView)child).getCurrentTextColor());
    }
    @Test public void xmlDimensionsRoundToPixelsAtFractionalDensity()throws Exception{
        styles("");android.util.DisplayMetrics metrics=RuntimeEnvironment.getApplication().getResources().getDisplayMetrics();float density=metrics.density,scaled=metrics.scaledDensity;
        try{metrics.density=2.625f;metrics.scaledDensity=2.625f;ViewGroup root=render("<TextView a:textSize='20sp'/><TextView a:textSize='19dp'/><TextView a:textSize='0.1px'/>","");assertEquals(53f,((TextView)root.getChildAt(0)).getTextSize(),.01f);assertEquals(50f,((TextView)root.getChildAt(1)).getTextSize(),.01f);assertEquals(1f,((TextView)root.getChildAt(2)).getTextSize(),.01f);}finally{metrics.density=density;metrics.scaledDensity=scaled;}
    }
    @Test public void invalidValuesAreBoundedAndTextSizeUnitsUseTheirOwnScale()throws Exception{
        styles(style("Bad",item("fontFamily","@font/private")+item("letterSpacing","NaN")+item("textAllCaps","maybe")+item("textSize","Infinitysp")));
        render("<TextView a:textAppearance='@style/Bad'/>","");for(String name:Arrays.asList("fontFamily=","letterSpacing=","textAllCaps=","textSize="))assertTrue(preview.warnings.toString(),preview.warnings.toString().contains(name));
        android.util.DisplayMetrics metrics=RuntimeEnvironment.getApplication().getResources().getDisplayMetrics();float previous=metrics.scaledDensity;
        try{metrics.scaledDensity=2f;ViewGroup root=render("<TextView a:textSize='12sp'/><TextView a:textSize='12dp'/><TextView a:textSize='12px'/>","");assertEquals(24f,((TextView)root.getChildAt(0)).getTextSize(),.01f);assertEquals(12f,((TextView)root.getChildAt(1)).getTextSize(),.01f);assertEquals(12f,((TextView)root.getChildAt(2)).getTextSize(),.01f);}finally{metrics.scaledDensity=previous;}
    }
}
