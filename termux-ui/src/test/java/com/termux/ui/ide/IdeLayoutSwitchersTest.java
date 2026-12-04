package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutSwitchersTest {
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    @Test public void standardSwitcherPaletteChildrenAndPropertiesUseAtomicHistory()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"/>");
        for(String tag:Arrays.asList("ViewAnimator","ViewSwitcher","TextSwitcher","ImageSwitcher","ViewFlipper")){assertTrue(IdeLayoutDocument.container(tag));document.add("",tag);}
        document.add("2","TextView");document.add("2","Button");document.add("3","ImageView");document.add("3","ImageButton");assertEquals(Arrays.asList("true","false"),document.attributeChoices("4","android:autoStart"));assertTrue(document.suggestedAttributes("4").contains("android:flipInterval"));assertFalse(document.suggestedAttributes("2").contains("android:flipInterval"));String before=document.xml();document.setAttribute("4","android:autoStart","true");document.undo();assertEquals(before,document.xml());
    }
    @Test public void rejectedAddAndMoveRetainEntireDraftAndSelection()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"><TextSwitcher><TextView/><TextView/></TextSwitcher><ImageSwitcher/><Button/><ImageView/></LinearLayout>");document.select("3");String before=document.xml();
        for(RunnableEdit edit:Arrays.<RunnableEdit>asList(()->document.add("0","TextView"),()->document.add("1","TextView"),()->document.move("3","0",1),()->document.move("2","1",0))){try{edit.run();fail();}catch(IOException expected){}assertEquals(before,document.xml());assertEquals("3",document.selected());assertFalse(document.canUndo());}
        document.move("0/1","0",0);assertTrue(document.canUndo());document.undo();assertEquals(before,document.xml());
    }
    @Test public void includesCountAsSourceNodesAndKeepTargetValidationDeferred()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<ImageSwitcher"+NS+"/>");document.addInclude("","@layout/first",0);document.addInclude("","@layout/second",1);String before=document.xml();try{document.addInclude("","@layout/third",2);fail();}catch(IOException expected){}assertEquals(before,document.xml());
    }
    @Test public void missingOptionalEnginePreservesEvenUnsupportedInput()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<TextSwitcher"+NS+"><View/><TextView/><Button/></TextSwitcher>");IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(document));assertTrue(preview.requiresDrawablePlugin);assertEquals(document.original,document.xml());
    }
    private interface RunnableEdit{void run()throws Exception;}
}
