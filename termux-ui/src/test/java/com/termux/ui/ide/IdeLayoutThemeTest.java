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
public class IdeLayoutThemeTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res;private IdeLayoutResources resources;private IdeLayoutPreview preview;
    @Before public void setUp()throws Exception{project=temporary.newFolder();res=new File(project,"res");assertTrue(new File(res,"values").mkdirs());assertTrue(new File(res,"layout").mkdir());}
    private void file(String path,String text)throws Exception{Files.write(new File(res,path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private void styles(String text)throws Exception{file("values/styles.xml","<resources>"+text+"</resources>");resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));}
    private static String item(String name,String value){return "<item name='"+name+"'>"+value+"</item>";}
    private static String style(String name,String items){return "<style name='"+name+"' parent=''>"+items+"</style>";}
    private ViewGroup render(String children,String theme)throws Exception{
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,theme,p->{},(p,v)->{},(p,i)->{});
        ViewGroup root=(ViewGroup)preview.render(new IdeLayoutDocument("<LinearLayout"+NS+" a:orientation='vertical'>"+children+"</LinearLayout>"));
        root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));root.layout(0,0,300,300);return root;
    }
    private IdeLayoutTheme environment(List<String> warnings){return IdeLayoutTheme.create(resources,"@style/Theme",new IdeLayoutStyles.Resolver(resources.styles,warnings::add),warnings::add);}
    @Test public void namespaceShorthandAndMixedScalarReferences()throws Exception{
        styles("<color name='alias'>?attr/local</color>"+style("Theme",item("local","#123456")+item("android:local","#abcdef")+item("chain","@color/alias")));
        List<String> warnings=new ArrayList<>();IdeLayoutTheme env=environment(warnings);
        assertEquals("#123456",env.resolve("?attr/local"));assertEquals("#123456",env.resolve("?local"));assertEquals("#abcdef",env.resolve("?android:attr/local"));assertEquals("#abcdef",env.resolve("?android:local"));assertEquals("#123456",env.resolve("?attr/chain"));
        assertEquals("?other:attr/local",env.resolve("?other:attr/local"));assertTrue(warnings.toString().contains("missing theme attribute"));
    }
    @Test public void cyclesMissingAndDepthLimitKeepOriginalReference()throws Exception{
        StringBuilder items=new StringBuilder(item("loop","@color/loop"));for(int i=0;i<18;i++)items.append(item("a"+i,i==17?"#123456":"?attr/a"+(i+1)));
        styles("<color name='loop'>?attr/loop</color>"+style("Theme",items.toString()));List<String> warnings=new ArrayList<>();IdeLayoutTheme env=environment(warnings);
        assertEquals("?attr/loop",env.resolve("?attr/loop"));assertEquals("?attr/missing",env.resolve("?attr/missing"));assertEquals("?attr/a0",env.resolve("?attr/a0"));assertEquals("#123456",env.resolve("?attr/a2"));
        assertTrue(warnings.toString().contains("cycle"));assertTrue(warnings.toString().contains("missing theme attribute"));assertTrue(warnings.toString().contains("depth limit"));
    }
    @Test public void xmlStyleDefaultWidgetAndThemeBasePrecedence()throws Exception{
        styles(style("Theme",item("android:textViewStyle","@style/Default")+item("android:buttonStyle","@style/ButtonDefault")+item("android:textColorPrimary","#112233")+item("widgetStyle","@style/Explicit"))
            +style("Default",item("android:textColor","#ff0000")+item("android:textSize","19sp"))+style("ButtonDefault",item("android:textColor","#00ff00"))+style("Explicit",item("android:textColor","#0000ff")));
        ViewGroup root=render("<TextView a:textColor='#abcdef' style='?attr/widgetStyle'/><TextView style='?attr/widgetStyle'/><TextView/><Button/><EditText/>","@style/Theme");
        int[] expected={0xffabcdef,Color.BLUE,Color.RED,Color.GREEN,0xff112233};for(int i=0;i<expected.length;i++)assertEquals(expected[i],((TextView)root.getChildAt(i)).getCurrentTextColor());
        assertEquals(19f,((TextView)root.getChildAt(1)).getTextSize(),.01f);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void siblingOverlaysResolveSharedCachedStyleWithoutLeaking()throws Exception{
        styles(style("Theme",item("tone","#ff0000"))+style("Blue",item("tone","#0000ff"))+style("Shared",item("android:textColor","?attr/tone")));
        ViewGroup root=render("<LinearLayout a:theme='@style/Blue'><TextView style='@style/Shared'/></LinearLayout><TextView style='@style/Shared'/><TextView a:theme='@style/Blue' style='@style/Shared'/>","@style/Theme");
        assertEquals(Color.BLUE,((TextView)((ViewGroup)root.getChildAt(0)).getChildAt(0)).getCurrentTextColor());assertEquals(Color.RED,((TextView)root.getChildAt(1)).getCurrentTextColor());assertEquals(Color.BLUE,((TextView)root.getChildAt(2)).getCurrentTextColor());
    }
    @Test public void includeOverlayWinsRootAndMergePropagatesWithoutRestoringParams()throws Exception{
        file("layout/panel.xml","<TextView"+NS+" a:theme='@style/Blue' a:layout_width='80dp' a:layout_height='20dp' a:layout_marginLeft='9dp'/>");file("layout/rows.xml","<merge"+NS+" a:theme='@style/Blue'><TextView/></merge>");
        styles(style("Theme",item("tone","#ff0000")+item("android:textViewStyle","@style/Default")+item("header","@layout/panel"))+style("Blue",item("tone","#0000ff"))+style("Green",item("tone","#00ff00"))
            +style("Default",item("android:textColor","?attr/tone")+item("android:layout_width","80dp")+item("android:layout_height","20dp")+item("android:layout_marginLeft","9dp")));
        ViewGroup root=render("<include layout='?attr/header' a:theme='@style/Green' a:layout_width='40dp' a:layout_height='30dp'/><include layout='@layout/panel'/><include layout='@layout/rows' a:theme='@style/Green'/><TextView/>","@style/Theme");
        assertEquals(Color.GREEN,((TextView)root.getChildAt(0)).getCurrentTextColor());assertEquals(40,root.getChildAt(0).getWidth());assertEquals(30,root.getChildAt(0).getHeight());assertEquals(0,root.getChildAt(0).getLeft());
        assertEquals(Color.BLUE,((TextView)root.getChildAt(1)).getCurrentTextColor());assertEquals(9,root.getChildAt(1).getLeft());assertEquals(Color.GREEN,((TextView)root.getChildAt(2)).getCurrentTextColor());assertEquals(Color.RED,((TextView)root.getChildAt(3)).getCurrentTextColor());
        assertTrue(preview.warnings.toString().contains("merge/a:theme"));assertFalse(preview.warnings.toString().contains("include/a:theme"));
    }
    @Test public void selectedWindowBackgroundOnlyAndNoneRestoresHostDefaults()throws Exception{
        styles(style("Theme",item("android:windowBackground","#123456")+item("android:textColorPrimary","#765432"))+style("Overlay",item("android:windowBackground","#abcdef")));
        render("<TextView a:theme='@style/Overlay'/>","@style/Theme");assertEquals(0xff123456,preview.canvasColor);
        TextView empty=(TextView)render("<TextView/>","").getChildAt(0);assertEquals(Color.WHITE,preview.canvasColor);assertNotEquals(0xff765432,empty.getCurrentTextColor());
    }
    @Test public void previewPreservesXmlAndHistoryAndReportsUnsupportedExternalOverlay()throws Exception{
        styles(style("Theme",item("tone","#123456"))+style("Shared",item("android:textColor","?attr/tone")+item("android:theme","@style/Theme")));
        String xml="<TextView"+NS+" style='@style/Shared' a:theme='@style/Theme' a:text='Original'/>";IdeLayoutDocument model=new IdeLayoutDocument(xml);model.setAttribute("","a:text","Edited");String edited=model.xml();
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"@style/Theme",p->{},(p,v)->{},(p,i)->{});TextView text=(TextView)preview.render(model);
        assertEquals(0xff123456,text.getCurrentTextColor());assertEquals(edited,model.xml());assertFalse(preview.warnings.toString().contains("style-provided overlay unsupported"));model.undo();assertEquals(xml,model.xml());assertFalse(model.canUndo());
        render("<TextView a:theme='@android:style/Theme.Material'/>","");assertTrue(preview.warnings.toString().contains("unsupported preview theme"));
    }
}
