package com.termux.ui.ide;

import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeLayoutCollectionsTest {
    @Test public void collectionWidgetsAreLeafXmlNodesWithIndependentHistory()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"'/>");
        for(String tag:Arrays.asList("Spinner","ListView","GridView")){document.add("",tag);assertFalse(IdeLayoutDocument.container(tag));}
        String added=document.xml();
        try{document.add("1","TextView");fail("ListView accepted an editable adapter child");}catch(java.io.IOException expected){}
        assertEquals(added,document.xml());document.setAttribute("0","android:entries","@array/options");String changed=document.xml();document.undo();assertEquals(added,document.xml());document.redo();assertEquals(changed,document.xml());
        assertEquals(3,IdeLayoutDocument.children(document.element("")).size());assertEquals("160dp",document.element("1").getAttributeNS(IdeLayoutDocument.ANDROID,"layout_height"));
    }
    @Test public void unavailableOptionalCollectionsKeepXmlAndExposePluginRequirement()throws Exception{
        for(String tag:Arrays.asList("Spinner","ListView","GridView")){
            IdeLayoutDocument document=new IdeLayoutDocument("<"+tag+" xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:layout_width='100px' android:layout_height='100px'/>");String before=document.xml();
            IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(document));assertTrue(preview.requiresDrawablePlugin);assertFalse(preview.warnings.isEmpty());assertEquals(before,document.xml());
        }
    }
}
