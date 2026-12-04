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
public class IdeLayoutParamsThemeTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res;private IdeLayoutResources resources;private IdeLayoutPreview preview;
    @Before public void setUp()throws Exception{project=temporary.newFolder();res=new File(project,"res");assertTrue(new File(res,"values").mkdirs());assertTrue(new File(res,"layout").mkdir());}
    private void file(String path,String text)throws Exception{Files.write(new File(res,path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private void styles(String xml)throws Exception{file("values/styles.xml","<resources>"+xml+"</resources>");resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));}
    private static String item(String name,String value){return "<item name='"+name+"'>"+value+"</item>";}
    private static String style(String name,String items){return "<style name='"+name+"' parent=''>"+items+"</style>";}
    private static String themes(){return style("Base",item("width","96dp")+item("height","28dp")+item("gap","5dp")+item("tone","#0000ff"))+style("Child",item("width","156dp")+item("height","40dp")+item("gap","17dp")+item("tone","#00ff00"));}
    private ViewGroup render(String xml)throws Exception{
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"@style/Base",p->{},(p,v)->{},(p,i)->{});ViewGroup root=(ViewGroup)preview.render(new IdeLayoutDocument(xml));root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));root.layout(0,0,300,600);return root;
    }
    private static String linear(String children){return "<LinearLayout"+NS+" a:orientation='vertical'>"+children+"</LinearLayout>";}
    private static String text(String attrs){return "<TextView a:layout_width='?attr/width' a:layout_height='?attr/height' a:layout_marginLeft='?attr/gap' "+attrs+"/>";}
    @Test public void viewUsesOwnOverlayButDimensionsAndMarginsUseParent()throws Exception{
        styles(themes());TextView child=(TextView)render(linear(text("a:theme='@style/Child' a:padding='?attr/gap' a:textColor='?attr/tone'"))).getChildAt(0);assertEquals(96,child.getWidth());assertEquals(28,child.getHeight());assertEquals(5,child.getLeft());assertEquals(17,child.getPaddingLeft());assertEquals(Color.GREEN,child.getCurrentTextColor());
    }
    @Test public void dynamicStyleHasIndependentParentAndViewResolution()throws Exception{
        styles(style("Base",item("widgetStyle","@style/Before"))+style("Child",item("widgetStyle","@style/After"))+style("Before",item("android:layout_width","88dp")+item("android:layout_height","24dp")+item("android:layout_marginLeft","4dp")+item("android:text","before"))+style("After",item("android:layout_width","156dp")+item("android:layout_height","40dp")+item("android:layout_marginLeft","17dp")+item("android:text","after")));
        TextView child=(TextView)render(linear("<TextView a:theme='@style/Child' style='?attr/widgetStyle'/>" )).getChildAt(0);assertEquals(88,child.getWidth());assertEquals(24,child.getHeight());assertEquals(4,child.getLeft());assertEquals("after",child.getText().toString());
    }
    @Test public void widgetDefaultsCannotSupplyLayoutButParentThemeCan()throws Exception{
        styles(style("Base",item("android:textViewStyle","@style/Widget")+item("android:layout_width","72dp")+item("android:layout_height","18dp")+item("android:layout_marginLeft","3dp"))+style("Widget",item("android:layout_width","777dp")+item("android:layout_height","99dp")+item("android:layout_marginLeft","55dp")));
        TextView child=(TextView)render(linear("<TextView/>" )).getChildAt(0);assertEquals(72,child.getWidth());assertEquals(18,child.getHeight());assertEquals(3,child.getLeft());
    }
    @Test public void includeOverrideAndFallbackUseSameActualParentContext()throws Exception{
        file("layout/panel.xml","<TextView"+NS+" a:theme='@style/Child' a:layout_width='?attr/width' a:layout_height='?attr/height' a:layout_marginLeft='?attr/gap' a:padding='?attr/gap'/>");styles(themes());
        ViewGroup root=render(linear("<include layout='@layout/panel' a:theme='@style/Child' a:layout_width='?attr/width' a:layout_height='?attr/height' a:layout_marginLeft='?attr/gap'/><include layout='@layout/panel' a:layout_width='200dp' a:layout_marginLeft='80dp'/><include layout='@layout/panel' a:layout_width='?attr/missing' a:layout_height='40dp' a:layout_marginLeft='80dp'/>"));
        for(int i=0;i<3;i++){assertEquals(96,root.getChildAt(i).getWidth());assertEquals(28,root.getChildAt(i).getHeight());assertEquals(5,root.getChildAt(i).getLeft());assertEquals(17,root.getChildAt(i).getPaddingLeft());}
    }
    @Test public void mergeKeepsInflaterContextSeparateFromActualParent()throws Exception{
        file("layout/rows.xml","<merge"+NS+">"+text("a:padding='?attr/gap' a:textColor='?attr/tone'")+"</merge>");styles(themes());TextView child=(TextView)render(linear("<include layout='@layout/rows' a:theme='@style/Child'/>" )).getChildAt(0);assertEquals(96,child.getWidth());assertEquals(28,child.getHeight());assertEquals(5,child.getLeft());assertEquals(17,child.getPaddingLeft());assertEquals(Color.GREEN,child.getCurrentTextColor());
    }
    @Test public void nestedContainerChangesParentContextAndRelativeIdsStayWidgetScoped()throws Exception{
        styles(themes()+style("Red",item("width","120dp")+item("gap","11dp")+item("anchor","@id/missing")+item("viewId","@id/target"))+style("Relative",item("width","156dp")+item("gap","17dp")+item("anchor","@id/anchor")));
        ViewGroup root=render(linear("<FrameLayout a:theme='@style/Child' a:layout_width='260dp' a:layout_height='80dp'>"+text("a:theme='@style/Red' a:padding='?attr/gap'")+"</FrameLayout><RelativeLayout a:theme='@style/Relative' a:layout_width='260dp' a:layout_height='80dp'><TextView a:id='@+id/anchor' a:layout_width='40dp' a:layout_height='20dp'/><TextView a:theme='@style/Red' a:id='?attr/viewId' a:layout_width='?attr/width' a:layout_height='20dp' a:layout_toRightOf='?attr/anchor' a:layout_marginLeft='?attr/gap'/></RelativeLayout>"));
        View nested=((ViewGroup)root.getChildAt(0)).getChildAt(0);assertEquals(156,nested.getWidth());assertEquals(17,nested.getLeft());assertEquals(11,nested.getPaddingLeft());ViewGroup relative=(ViewGroup)root.getChildAt(1);assertEquals(57,relative.getChildAt(1).getLeft());assertEquals(156,relative.getChildAt(1).getWidth());assertEquals(relative.getChildAt(0).getId(),((RelativeLayout.LayoutParams)relative.getChildAt(1).getLayoutParams()).getRule(RelativeLayout.RIGHT_OF));assertFalse(preview.warnings.toString().contains("missing sibling"));
    }
    @Test public void scalarChainsAndSpUnitsAreResolvedWithoutChangingXmlOrUndo()throws Exception{
        styles("<dimen name='width'>?attr/width</dimen><integer name='pixels'>25</integer>"+themes());String xml=linear("<TextView a:theme='@style/Child' a:layout_width='@dimen/width' a:layout_height='@integer/pixels'/>");IdeLayoutDocument model=new IdeLayoutDocument(xml);model.setAttribute("0","a:text","Edited");String edited=model.xml();preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"@style/Base",p->{},(p,v)->{},(p,i)->{});ViewGroup root=(ViewGroup)preview.render(model);assertEquals(edited,model.xml());assertEquals(25,root.getChildAt(0).getLayoutParams().height);assertEquals(96,root.getChildAt(0).getLayoutParams().width);model.undo();assertEquals(xml,model.xml());
        android.util.DisplayMetrics metrics=RuntimeEnvironment.getApplication().getResources().getDisplayMetrics();float saved=metrics.scaledDensity;try{metrics.scaledDensity=2;View small=render(linear("<TextView a:layout_width='12sp' a:layout_height='0.1px'/>" )).getChildAt(0);assertEquals(24,small.getWidth());assertEquals(1,small.getHeight());}finally{metrics.scaledDensity=saved;}
    }
}
