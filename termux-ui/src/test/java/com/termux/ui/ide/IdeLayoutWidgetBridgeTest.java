package com.termux.ui.ide;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import com.termux.ide.plugin.api.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutWidgetBridgeTest {
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    @Test public void ordinaryLayoutsStayOfflineAndOptionalGridPreservesXml()throws Exception{
        IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});
        preview.render(new IdeLayoutDocument("<LinearLayout"+NS+"><TextView android:text='ordinary'/></LinearLayout>"));assertFalse(preview.requiresDrawablePlugin);
        IdeLayoutDocument document=new IdeLayoutDocument("<GridLayout"+NS+" android:columnCount='2'><View/></GridLayout>");String before=document.xml();preview.render(document);assertTrue(preview.requiresDrawablePlugin);assertEquals(before,document.xml());assertTrue(IdeLayoutDocument.container("android.widget.GridLayout"));
    }
    @Test public void delegatesResolvedAttributesAndPostChildHandlersWithoutSaving()throws Exception{
        List<String> calls=new ArrayList<>();WidgetPlugin widgets=new WidgetPlugin(){
            public String[] attributes(String tag){return new String[]{"translationX","baselineAlignedChildIndex"};}
            public View create(Context c,String tag){return new GridLayout(c);}
            public boolean apply(View view,String name,String value,Values values){if(name.equals("translationX")){assertEquals(-1.5f,values.dimension(value),0f);assertEquals("-1.5px",value);}else assertEquals(1,((ViewGroup)view).getChildCount());calls.add(name);return true;}
        };
        DrawablePlugin plugin=new DrawablePlugin(){public int protocol(){return 1;}public Drawable vector(String xml){return null;}public WidgetPlugin widgets(){return widgets;}};
        IdeLayoutResources resources=new IdeLayoutResources(Collections.singletonMap("@dimen/shift","-1.5px"),Collections.emptyMap(),"");
        IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"",plugin,p->{},(p,v)->{},(p,i)->{});
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+" android:translationX='@dimen/shift' android:baselineAlignedChildIndex='0'><View/></LinearLayout>");String before=document.xml();preview.render(document);assertEquals(Arrays.asList("translationX","baselineAlignedChildIndex"),calls);assertFalse(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(before,document.xml());
    }
    @Test public void gridPaletteAndPropertiesParticipateInDocumentHistory()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<FrameLayout"+NS+"/>");document.add("","GridLayout");document.add("0","View");document.setAttribute("0","android:columnCount","2");String changed=document.xml();assertTrue(document.suggestedAttributes("0").contains("android:columnCount"));assertTrue(document.suggestedAttributes("0/0").contains("android:rotation"));document.undo();assertFalse(document.element("0").hasAttributeNS(IdeLayoutDocument.ANDROID,"columnCount"));document.redo();assertEquals(changed,document.xml());
    }
}
