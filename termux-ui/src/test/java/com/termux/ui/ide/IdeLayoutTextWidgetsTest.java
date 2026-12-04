package com.termux.ui.ide;

import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutTextWidgetsTest {
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    @Test public void paletteUsesStandardRatingToggleAndRadioXmlWithAtomicHistory()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"/>");document.add("","RadioGroup");document.add("0","RadioButton");document.add("","ToggleButton");document.add("","RatingBar");
        assertTrue(IdeLayoutDocument.container("RadioGroup"));assertEquals("3.5",document.element("2").getAttributeNS(IdeLayoutDocument.ANDROID,"rating"));assertEquals("true",document.element("2").getAttributeNS(IdeLayoutDocument.ANDROID,"isIndicator"));assertEquals("ON",document.element("1").getAttributeNS(IdeLayoutDocument.ANDROID,"textOn"));String added=document.xml();document.undo();assertEquals(2,IdeLayoutDocument.children(document.element("")).size());document.redo();assertEquals(added,document.xml());
    }
    @Test public void absentOptionalWidgetsShowEnableRequirementWithoutModifyingSource()throws Exception{
        for(String tag:Arrays.asList("RadioGroup","ToggleButton","RatingBar")){
            IdeLayoutDocument document=new IdeLayoutDocument("<"+tag+NS+"/>");String before=document.xml();IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});assertNotNull(preview.render(document));assertTrue(tag,preview.requiresDrawablePlugin);assertFalse(preview.warnings.isEmpty());assertEquals(before,document.xml());
        }
    }
    @Test public void textAndControlPropertyHintsAreContextualAndUseStandardEnums()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"><TextView/><Switch/><RatingBar/></LinearLayout>");assertTrue(document.suggestedAttributes("0").contains("android:lineHeight"));assertFalse(document.suggestedAttributes("0").contains("android:numStars"));assertTrue(document.suggestedAttributes("1").contains("android:thumbTextPadding"));assertTrue(document.suggestedAttributes("2").contains("android:stepSize"));assertEquals(Arrays.asList("true","false"),document.attributeChoices("2","android:isIndicator"));assertTrue(document.attributeChoices("0","android:ellipsize").contains("middle"));
    }
}
