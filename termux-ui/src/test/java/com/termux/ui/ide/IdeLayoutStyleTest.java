package com.termux.ui.ide;

import android.content.Context;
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
public class IdeLayoutStyleTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res;private IdeLayoutPreview preview;
    @Before public void setUp()throws Exception{project=temporary.newFolder();res=new File(project,"res");assertTrue(new File(res,"values").mkdirs());assertTrue(new File(res,"layout").mkdir());}
    private void file(String path,String text)throws Exception{Files.write(new File(res,path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private IdeLayoutResources styles(String text)throws Exception{file("values/styles.xml",text);return IdeLayoutResources.read(project,new File(res,"layout/main.xml"));}
    private View render(String xml,IdeLayoutResources resources)throws Exception {
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,p->{},(p,v)->{},(p,i)->{});
        View root=preview.render(new IdeLayoutDocument(xml));root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY));root.layout(0,0,300,200);return root;
    }
    private static String item(String name,String value){return "<item name='android:"+name+"'>"+value+"</item>";}
    private static String view(String attributes){return "<FrameLayout"+NS+"><TextView "+attributes+"/></FrameLayout>";}
    @Test public void implicitParentChildAndExplicitXmlPrecedenceRenderNativeProperties()throws Exception {
        IdeLayoutResources resources=styles("<resources><color name='blue'> #123456 </color><dimen name='gap'>6dp</dimen><style name='Base'>"+item("layout_width","80dp")+item("layout_height","20dp")+item("textColor","#ff0000")+item("textSize","18sp")+item("textStyle","bold|italic")+item("padding","@dimen/gap")+"</style><style name='Base.Child'>"+item("layout_height","30dp")+item("textColor","@color/blue")+item("text","Styled")+"</style></resources>");
        String xml=view("style='@style/Base.Child' a:layout_width='100dp' a:text='Explicit'");IdeLayoutDocument document=new IdeLayoutDocument(xml);
        TextView text=(TextView)((ViewGroup)render(xml,resources)).getChildAt(0);
        assertEquals(100,text.getWidth());assertEquals(30,text.getHeight());assertEquals("Explicit",text.getText().toString());assertEquals(0xff123456,text.getCurrentTextColor());assertEquals(18f,text.getTextSize(),.01f);assertEquals(6,text.getPaddingLeft());assertEquals(Typeface.BOLD_ITALIC,text.getTypeface().getStyle());
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(xml,document.xml());assertFalse(document.canUndo());
    }
    @Test public void explicitEmptyParentAndExternalOrMissingParentsKeepLocalItems()throws Exception {
        IdeLayoutResources resources=styles("<resources><style name='Base'>"+item("textColor","#ff0000")+item("textStyle","bold")+"</style><style name='Base.Empty' parent=''>"+item("textColor","#0000ff")+"</style><style name='Bare' parent='Base'/><style name='Framework' parent='@android:style/Widget.TextView'>"+item("textColor","#00ff00")+"</style><style name='Orphan' parent='Missing'>"+item("textColor","#0000ff")+"</style></resources>");
        for(String name:new String[]{"Base.Empty","Bare","Framework","Orphan"}){
            TextView text=(TextView)((ViewGroup)render(view("style='@style/"+name+"' a:layout_width='40dp' a:layout_height='20dp'"),resources)).getChildAt(0);
            assertEquals(name.equals("Bare")?0xffff0000:name.equals("Framework")?0xff00ff00:0xff0000ff,text.getCurrentTextColor());
            if(name.equals("Base.Empty"))assertEquals(Typeface.NORMAL,text.getTypeface().getStyle());
            if(name.equals("Framework")||name.equals("Orphan"))assertFalse(preview.warnings.isEmpty());
        }
    }
    @Test public void parentCyclesAndThemeReferencesDoNotPartiallyApplyOrModifyXml()throws Exception {
        IdeLayoutResources resources=styles("<resources><style name='A' parent='B'>"+item("textColor","#ff0000")+"</style><style name='B' parent='A'>"+item("textColor","#0000ff")+"</style></resources>");
        String xml=view("style='@style/A' a:textColor='#00ff00' a:layout_width='40dp' a:layout_height='20dp'");
        TextView text=(TextView)((ViewGroup)render(xml,resources)).getChildAt(0);assertEquals(0xff00ff00,text.getCurrentTextColor());assertTrue(preview.warnings.toString().contains("style parent cycle"));
        render(view("style='?attr/widgetStyle'"),resources);assertTrue(preview.warnings.toString().contains("unsupported style"));
        assertEquals(xml,new IdeLayoutDocument(xml).xml());
    }
    @Test public void styledIncludeOverridesWholeParentParamsOnlyWhenBothDimensionsExist()throws Exception {
        file("layout/panel.xml","<TextView"+NS+" style='@style/Panel'/>");
        IdeLayoutResources resources=styles("<resources><style name='Panel'>"+item("layout_width","80dp")+item("layout_height","30dp")+item("layout_marginLeft","9dp")+item("textColor","#123456")+"</style><style name='Slot'>"+item("layout_width","40dp")+item("layout_height","20dp")+item("layout_marginTop","3dp")+item("id","@+id/slot")+"</style><style name='Partial'>"+item("layout_marginLeft","50dp")+"</style></resources>");
        RelativeLayout root=(RelativeLayout)render("<RelativeLayout"+NS+"><include layout='@layout/panel' style='@style/Slot'/><TextView a:layout_width='20dp' a:layout_height='10dp' a:layout_below='@id/slot'/></RelativeLayout>",resources);
        assertEquals(40,root.getChildAt(0).getWidth());assertEquals(20,root.getChildAt(0).getHeight());assertEquals(0,root.getChildAt(0).getLeft());assertEquals(3,root.getChildAt(0).getTop());assertEquals(23,root.getChildAt(1).getTop());assertEquals(0xff123456,((TextView)root.getChildAt(0)).getCurrentTextColor());
        View child=((ViewGroup)render("<FrameLayout"+NS+"><include layout='@layout/panel' style='@style/Partial' a:layout_width='90dp'/></FrameLayout>",resources)).getChildAt(0);
        assertEquals(80,child.getWidth());assertEquals(30,child.getHeight());assertEquals(9,child.getLeft());
    }
    @Test public void mergeIgnoresWrapperStyleAndResolvesStylesOnItsChildren()throws Exception {
        file("layout/rows.xml","<merge><TextView style='@style/Row'/><CheckBox style='@style/Row' xmlns:a='"+IdeLayoutDocument.ANDROID+"' a:checked='@bool/on'/></merge>");
        IdeLayoutResources resources=styles("<resources><bool name='on'> true </bool><style name='Row'>"+item("layout_width","80dp")+item("layout_height","20dp")+"</style><style name='Wrapper'>"+item("layout_width","10dp")+item("layout_height","10dp")+"</style></resources>");
        ViewGroup root=(ViewGroup)render("<LinearLayout"+NS+" a:orientation='vertical'><include layout='@layout/rows' style='@style/Wrapper'/></LinearLayout>",resources);
        assertEquals(2,root.getChildCount());assertEquals(80,root.getChildAt(0).getWidth());assertEquals(20,root.getChildAt(1).getTop());assertTrue(((CheckBox)root.getChildAt(1)).isChecked());assertTrue(preview.warnings.toString().contains("include/style"));
    }
    @Test public void snapshotsAndStyleEditsKeepReferencesAndUndoInsteadOfFlattening()throws Exception {
        String values="<resources><style name='Red'>"+item("textColor","#ff0000")+"</style><style name='Blue'>"+item("textColor","#0000ff")+"</style></resources>";IdeLayoutResources resources=styles(values);
        String original=view("style='@style/Red' a:layout_width='40dp' a:layout_height='20dp'");IdeLayoutDocument document=new IdeLayoutDocument(original);
        document.setAttribute("0","style","@style/Blue");assertEquals(0xff0000ff,((TextView)((ViewGroup)render(document.xml(),resources)).getChildAt(0)).getCurrentTextColor());
        assertFalse(document.xml().contains("textColor"));document.undo();assertEquals(original,document.xml());assertTrue(document.suggestedAttributes("0").contains("style"));
        file("values/styles.xml",values.replace("#ff0000","#00ff00"));
        assertEquals(0xffff0000,((TextView)((ViewGroup)render(original,resources)).getChildAt(0)).getCurrentTextColor());
        assertEquals(0xff00ff00,((TextView)((ViewGroup)render(original,IdeLayoutResources.read(project,new File(res,"layout/main.xml")))).getChildAt(0)).getCurrentTextColor());
        try{resources.styles.names.add("bad");fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void duplicateDefinitionsAndUnsafeValuesAreNotArbitrarilyBound()throws Exception {
        file("values/one.xml","<resources><style name='Duplicate'>"+item("textColor","#ff0000")+"</style></resources>");
        file("values/two.xml","<resources><style name='Duplicate'>"+item("textColor","#0000ff")+"</style></resources>");
        file("values/dtd.xml","<!DOCTYPE resources [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><resources>&x;</resources>");
        Files.createSymbolicLink(new File(res,"values/link.xml").toPath(),temporary.newFile().toPath());
        IdeLayoutResources resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));assertFalse(resources.styles.names.contains("@style/Duplicate"));
        assertTrue(resources.warnings.toString().contains("duplicate"));assertTrue(resources.warnings.toString().contains("invalid values XML"));assertTrue(resources.warnings.toString().contains("symlink"));
    }
    @Test public void styleCountAndParentDepthLimitsAreBounded()throws Exception {
        StringBuilder xml=new StringBuilder("<resources>");for(int i=0;i<129;i++)xml.append("<style name='S").append(i).append("'/>");xml.append("</resources>");
        IdeLayoutResources resources=styles(xml.toString());assertEquals(128,resources.styles.names.size());assertTrue(resources.warnings.toString().contains("style count limit"));
        xml=new StringBuilder("<resources>");for(int i=0;i<18;i++)xml.append("<style name='S").append(i).append("' parent='").append(i==17?"":"S"+(i+1)).append("'/>");xml.append("</resources>");
        render(view("style='@style/S0'"),styles(xml.toString()));assertTrue(preview.warnings.toString().contains("style parent depth limit"));
    }
    @Test public void itemBudgetAndUnsupportedCustomItemsAreReported()throws Exception {
        for(int i=0;i<17;i++){
            StringBuilder xml=new StringBuilder("<resources><style name='S"+i+"'>");for(int j=0;j<64;j++)xml.append(item("property"+j,"0"));xml.append("</style></resources>");file("values/s"+i+".xml",xml.toString());
        }
        IdeLayoutResources resources=IdeLayoutResources.read(project,new File(res,"layout/main.xml"));assertEquals(16,resources.styles.names.size());assertTrue(resources.warnings.toString().contains("style item limit"));
        for(File file:new File(res,"values").listFiles())assertTrue(file.delete());
        resources=styles("<resources><style name='Custom'><item name='customProperty'>value</item>"+item("textColor","#123456")+"</style></resources>");
        TextView text=(TextView)((ViewGroup)render(view("style='@style/Custom'"),resources)).getChildAt(0);assertEquals(0xff123456,text.getCurrentTextColor());assertTrue(preview.warnings.toString().contains("customProperty"));
    }
    @Test public void inheritedDepthDoesNotDependOnWidgetOrder()throws Exception {
        StringBuilder xml=new StringBuilder("<resources>");
        for(int i=0;i<18;i++)xml.append("<style name='S").append(i).append("' parent='").append(i==17?"":"S"+(i+1)).append("'>").append(i==17?item("layout_width","40dp")+item("layout_height","20dp")+item("padding","9dp"):"").append("</style>");
        IdeLayoutResources resources=styles(xml.append("</resources>").toString());
        String deep="<TextView style='@style/S0' a:layout_width='10dp' a:layout_height='10dp'/>",shallow="<TextView style='@style/S15'/>";
        for(boolean shallowFirst:new boolean[]{false,true}) {
            ViewGroup root=(ViewGroup)render("<FrameLayout"+NS+">"+(shallowFirst?shallow+deep:deep+shallow)+"</FrameLayout>",resources);
            View valid=root.getChildAt(shallowFirst?0:1),invalid=root.getChildAt(shallowFirst?1:0);
            assertEquals(40,valid.getWidth());assertEquals(9,valid.getPaddingLeft());assertEquals(0,invalid.getPaddingLeft());
            assertTrue(preview.warnings.toString().contains("style parent depth limit"));
        }
    }
}
