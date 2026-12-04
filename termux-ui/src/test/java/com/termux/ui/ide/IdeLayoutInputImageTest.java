package com.termux.ui.ide;

import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutInputImageTest {
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    @Test public void paletteAndContextualChoicesKeepAtomicXmlHistory()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"/>");
        for(String tag:Arrays.asList("AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","ImageButton"))document.add("",tag);
        assertTrue(document.suggestedAttributes("0").contains("android:completionThreshold"));assertFalse(document.suggestedAttributes("0").contains("android:cropToPadding"));
        assertTrue(document.suggestedAttributes("2").contains("android:checkMark"));assertTrue(document.suggestedAttributes("2").contains("android:checkMarkTint"));
        assertEquals(Arrays.asList("true","false"),document.attributeChoices("3","android:cropToPadding"));assertTrue(document.attributeChoices("3","android:tintMode").contains("multiply"));
        String before=document.xml();document.setAttribute("0","android:completionThreshold","5");document.undo();assertEquals(before,document.xml());document.redo();assertEquals("5",document.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"completionThreshold"));
    }
    @Test public void optionalControlsRequireExplicitPluginWithoutSourceMutation()throws Exception{
        for(String tag:Arrays.asList("AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","ImageButton")){
            IdeLayoutDocument document=new IdeLayoutDocument("<"+tag+NS+"/>");IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});
            assertNotNull(preview.render(document));assertTrue(tag,preview.requiresDrawablePlugin);assertEquals(document.original,document.xml());
        }
    }
    @Test public void existingEditPreviewDoesNotAcquireFocusOrPersistViewState()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<EditText"+NS+" android:text='draft'/>");IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});
        android.widget.EditText view=(android.widget.EditText)preview.render(document);assertFalse(view.isFocusable());assertFalse(view.isSaveEnabled());assertEquals("draft",view.getText().toString());assertFalse(preview.requiresDrawablePlugin);
    }
}
