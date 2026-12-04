package com.termux.ui.ide;

import android.content.Context;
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
public class IdeLayoutIncludeTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private Context context;private IdeLayoutPreview preview;
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    @Before public void setUp(){context=RuntimeEnvironment.getApplication();}
    private View render(String xml,Map<String,String> layouts)throws Exception {
        preview=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),layouts,"@layout/main"),p->{},(p,v)->{},(p,i)->{});
        View root=preview.render(new IdeLayoutDocument(xml));
        root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY));root.layout(0,0,300,200);return root;
    }
    private static String text(String attrs){return "<TextView a:layout_width='40dp' a:layout_height='20dp' "+attrs+"/>";}
    @Test public void includeOverridesDimensionsAndIdButNotViewProperties()throws Exception {
        String panel="<TextView"+NS+" a:id='@+id/original' a:layout_width='80dp' a:layout_height='30dp' a:text='Panel' a:layout_marginLeft='3dp'/>";
        Map<String,String> layouts=Collections.singletonMap("@layout/panel",panel);
        String source="<RelativeLayout"+NS+"><include layout='@layout/panel' a:id='@+id/slot' a:layout_width='50dp' a:layout_height='25dp' a:layout_marginLeft='7dp' a:text='ignored'/>"+text("a:layout_below='@id/slot'")+"</RelativeLayout>";
        RelativeLayout root=(RelativeLayout)render(source,layouts);View included=root.getChildAt(0);
        assertEquals(50,included.getWidth());assertEquals(25,included.getHeight());assertEquals(7,included.getLeft());
        assertEquals("Panel",((TextView)included).getText().toString());assertEquals(included.getBottom(),root.getChildAt(1).getTop());
        assertTrue(preview.warnings.toString().contains("include/a:text"));assertEquals(panel,layouts.get("@layout/panel"));
    }
    @Test public void partialDimensionsFallBackToAllOriginalLayoutParams()throws Exception {
        String panel="<TextView"+NS+" a:layout_width='80dp' a:layout_height='30dp' a:layout_marginLeft='3dp'/>";
        FrameLayout root=(FrameLayout)render("<FrameLayout"+NS+"><include layout='@layout/panel' a:layout_width='120dp' a:layout_marginLeft='40dp'/><include layout='@layout/panel' a:layout_width='50dp' a:layout_height='20dp'/></FrameLayout>",Collections.singletonMap("@layout/panel",panel));
        assertEquals(80,root.getChildAt(0).getWidth());assertEquals(30,root.getChildAt(0).getHeight());assertEquals(3,root.getChildAt(0).getLeft());
        assertEquals(50,root.getChildAt(1).getWidth());assertEquals(0,root.getChildAt(1).getLeft());
    }
    @Test public void mergeFlattensIntoRelativeParentAndKeepsIncludeSelectionIdentity()throws Exception {
        String merged="<merge"+NS+">"+text("a:id='@+id/first'")+text("a:id='@+id/second' a:layout_below='@id/first'")+"</merge>";
        String source="<RelativeLayout"+NS+"><include layout='@layout/rows' a:id='@+id/ignored'/>"+text("a:layout_below='@id/second'")+"</RelativeLayout>";
        RelativeLayout root=(RelativeLayout)render(source,Collections.singletonMap("@layout/rows",merged));
        assertEquals(3,root.getChildCount());assertEquals(20,root.getChildAt(1).getTop());assertEquals(40,root.getChildAt(2).getTop());
        assertEquals("0",root.getChildAt(0).getTag());assertEquals("0",root.getChildAt(1).getTag());assertEquals("1",root.getChildAt(2).getTag());
        assertTrue(root.getChildAt(0).getLayoutParams() instanceof RelativeLayout.LayoutParams);
        assertTrue(preview.warnings.toString().contains("include/a:id"));
    }
    @Test public void repeatedIncludesDoNotShareNativeIdsAndNestedContentSelectsOnlyOwner()throws Exception {
        Map<String,String> layouts=new LinkedHashMap<>();layouts.put("@layout/panel","<LinearLayout"+NS+" a:layout_width='80dp' a:layout_height='30dp'>"+text("a:text='Nested'")+"</LinearLayout>");
        RelativeLayout root=(RelativeLayout)render("<RelativeLayout"+NS+"><include layout='@layout/panel' a:id='@+id/one'/><include layout='@layout/panel' a:id='@+id/two' a:layout_width='80dp' a:layout_height='30dp' a:layout_below='@id/one'/></RelativeLayout>",layouts);
        assertNotEquals(root.getChildAt(0).getId(),root.getChildAt(1).getId());assertEquals(root.getChildAt(0).getBottom(),root.getChildAt(1).getTop());
        List<String> selected=new ArrayList<>(),dragged=new ArrayList<>();
        IdeLayoutPreview interactive=new IdeLayoutPreview(context,new IdeLayoutResources(Collections.emptyMap(),layouts,"@layout/main"),selected::add,(p,v)->dragged.add(p),(p,i)->{});
        ViewGroup owner=(ViewGroup)((ViewGroup)interactive.render(new IdeLayoutDocument("<FrameLayout"+NS+"><include layout='@layout/panel'/></FrameLayout>"))).getChildAt(0);
        View child=owner.getChildAt(0);
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(1000,action==MotionEvent.ACTION_DOWN?1000:1500,action,30,1,0);try{child.dispatchTouchEvent(event);}finally{event.recycle();}
        }
        assertEquals(Collections.singletonList("0"),selected);assertTrue(dragged.isEmpty());
    }
    @Test public void missingInvalidAndCyclicLayoutsAreBoundedPlaceholders()throws Exception {
        Map<String,String> layouts=new LinkedHashMap<>();
        layouts.put("@layout/bad","<!DOCTYPE View [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><View>&x;</View>");
        layouts.put("@layout/one","<LinearLayout><include layout='@layout/two'/></LinearLayout>");
        layouts.put("@layout/two","<LinearLayout><include layout='@layout/one'/></LinearLayout>");
        for(String reference:new String[]{"@layout/missing","@layout/../../escape","@layout/main","@layout/bad","@layout/one"}){
            String source="<FrameLayout><include layout='"+reference+"'/></FrameLayout>";IdeLayoutDocument document=new IdeLayoutDocument(source);
            render(source,layouts);assertFalse(reference,preview.warnings.isEmpty());assertEquals(source,document.xml());assertFalse(document.canUndo());
        }
    }
    @Test public void expansionFanoutAndReferenceDepthCannotGrowWithoutLimit()throws Exception {
        StringBuilder rows=new StringBuilder("<merge"+NS+">");for(int i=0;i<40;i++)rows.append(text(""));rows.append("</merge>");
        StringBuilder source=new StringBuilder("<LinearLayout>");for(int i=0;i<16;i++)source.append("<include layout='@layout/rows'/>");source.append("</LinearLayout>");
        ViewGroup root=(ViewGroup)render(source.toString(),Collections.singletonMap("@layout/rows",rows.toString()));
        assertTrue(root.getChildCount()<=IdeLayoutExpansion.NODE_LIMIT);assertTrue(preview.warnings.toString().contains("limit"));
        Map<String,String> chain=new LinkedHashMap<>();for(int i=0;i<12;i++)chain.put("@layout/l"+i,"<FrameLayout><include layout='@layout/l"+(i+1)+"'/></FrameLayout>");
        render("<FrameLayout><include layout='@layout/l0'/></FrameLayout>",chain);assertTrue(preview.warnings.toString().contains("include depth limit"));
    }
    @Test public void rootMergeAndIncludeCreationRetainXmlAndAtomicHistory()throws Exception {
        String source="<merge"+NS+"><!-- keep 😀 -->"+text("a:text='own'")+"</merge>";IdeLayoutDocument document=new IdeLayoutDocument(source);
        ViewGroup root=(ViewGroup)render(source,Collections.emptyMap());assertTrue(root instanceof FrameLayout);assertEquals(1,root.getChildCount());
        document.addInclude("","@layout/panel",1);assertEquals("include",document.element("1").getTagName());assertFalse(document.element("1").hasAttributeNS(IdeLayoutDocument.ANDROID,"layout_width"));
        assertEquals("layout",document.suggestedAttributes("1").get(0));document.undo();assertEquals(source,document.xml());
        for(String ref:new String[]{"../escape","@layout/a/b","@android:layout/simple_list_item_1"})try{document.addInclude("",ref,0);fail();}catch(IOException expected){}
        assertEquals(source,document.xml());
        IdeLayoutDocument invalid=new IdeLayoutDocument("<LinearLayout><merge/></LinearLayout>");try{invalid.add("0","TextView");fail();}catch(IOException expected){}assertFalse(invalid.canUndo());
        IdeLayoutDocument scroll=new IdeLayoutDocument("<ScrollView><View/></ScrollView>");try{scroll.addInclude("","@layout/panel",1);fail();}catch(IOException expected){}assertFalse(scroll.canUndo());
    }
    @Test public void snapshotLoadsWithoutValuesAndSkipsSymlinksOversizeAndInvalidUtf8()throws Exception {
        File project=temporary.newFolder(),dir=new File(project,"res/layout");assertTrue(dir.mkdirs());File main=new File(dir,"main.xml");Files.write(main.toPath(),"<FrameLayout/>".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir,"panel.xml").toPath(),("<TextView"+NS+"/>").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir,"large.xml").toPath(),new byte[IdeLayoutResources.FILE_LIMIT+1]);Files.write(new File(dir,"bad.xml").toPath(),new byte[]{(byte)0xc3,0x28});
        Files.createSymbolicLink(new File(dir,"escape.xml").toPath(),temporary.newFile().toPath());
        IdeLayoutResources resources=IdeLayoutResources.read(project,main);
        assertTrue(resources.values.isEmpty());assertEquals(Collections.singleton("@layout/panel"),resources.layouts.keySet());assertEquals("@layout/main",resources.currentLayout);assertEquals(3,resources.warnings.size());
        try{resources.layouts.put("x","y");fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void snapshotFileAndByteBudgetsAreEnforced()throws Exception {
        for(boolean large:new boolean[]{false,true}){
            File project=temporary.newFolder(),dir=new File(project,"res/layout");assertTrue(dir.mkdirs());File main=new File(dir,"main.xml");
            String content=large?"<View/>"+" ".repeat(63*1024):"<View/>";
            for(int i=0;i<(large?12:35);i++)Files.write(new File(dir,String.format(Locale.ROOT,"l%02d.xml",i)).toPath(),content.getBytes(StandardCharsets.UTF_8));
            IdeLayoutResources resources=IdeLayoutResources.read(project,main);
            assertTrue(resources.layouts.size()<=32);assertTrue(resources.layouts.values().stream().mapToInt(v->v.getBytes(StandardCharsets.UTF_8).length).sum()<=IdeLayoutResources.TOTAL_LIMIT);
            assertTrue(resources.warnings.toString().contains(large?"snapshot byte limit":"snapshot file limit"));
        }
    }
}
