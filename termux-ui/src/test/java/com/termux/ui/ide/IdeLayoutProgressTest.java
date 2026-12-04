package com.termux.ui.ide;

import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import com.termux.ide.plugin.api.DrawablePlugin;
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
@Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutProgressTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    private File project,res,layout;private IdeLayoutPreview preview;
    @Before public void setup()throws Exception{project=temporary.newFolder();res=new File(project,"res");layout=new File(res,"layout/main.xml");for(String dir:Arrays.asList("values","layout","drawable"))assertTrue(new File(res,dir).mkdirs());}
    private void file(String path,String xml)throws Exception{Files.write(new File(res,path).toPath(),xml.getBytes(StandardCharsets.UTF_8));}
    private ViewGroup render(String xml,String theme,DrawablePlugin plugin)throws Exception{preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),IdeLayoutResources.read(project,layout),theme,plugin,p->{},(p,v)->{},(p,i)->{});return(ViewGroup)preview.render(new IdeLayoutDocument(xml));}
    @Test public void frameworkAndInheritedNativeStylesPreserveSourceAndRangePrecedence()throws Exception{
        String styles="<resources><integer name='value'>120</integer><style name='Range' parent='@android:style/Widget.Material.ProgressBar.Horizontal'><item name='android:min'>20</item><item name='android:max'>220</item><item name='android:progress'>@integer/value</item><item name='android:secondaryProgress'>190</item><item name='android:progressTint'>#234</item></style><style name='Theme'><item name='android:progressBarStyle'>@style/Range</item></style></resources>";file("values/styles.xml",styles);
        ViewGroup root=render("<LinearLayout"+NS+"><ProgressBar style='@style/Range' android:progress='170'/><ProgressBar/><SeekBar style='@android:style/Widget.Material.SeekBar' android:max='200' android:progress='80'/></LinearLayout>","@style/Theme",null);
        ProgressBar first=(ProgressBar)root.getChildAt(0),fallback=(ProgressBar)root.getChildAt(1);assertFalse(first.isIndeterminate());assertEquals(20,first.getMin());assertEquals(220,first.getMax());assertEquals(170,first.getProgress());assertEquals(190,first.getSecondaryProgress());assertEquals(0xff223344,first.getProgressTintList().getDefaultColor());assertEquals(120,fallback.getProgress());assertFalse(fallback.isIndeterminate());assertEquals(80,((SeekBar)root.getChildAt(2)).getProgress());assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(styles,new String(Files.readAllBytes(new File(res,"values/styles.xml").toPath()),StandardCharsets.UTF_8));
    }
    @Test public void progressDrawablesReceiveWidgetThemeAndAreOnlyPreparedOnDemand()throws Exception{
        file("values/theme.xml","<resources><style name='Blue'><item name='ink'>#2468ac</item></style><style name='Red'><item name='ink'>#ac3424</item></style></resources>");
        file("drawable/level.xml","<clip"+NS+" android:drawable='@drawable/solid'/>");file("drawable/solid.xml","<shape"+NS+"><solid android:color='?attr/ink'/></shape>");
        List<Map<String,String>> inputs=new ArrayList<>();DrawablePlugin plugin=new DrawablePlugin(){public int protocol(){return 1;}public Drawable vector(String xml){throw new AssertionError();}public Drawable drawable(android.content.Context c,String xml,Map<String,String> graph){inputs.add(graph);return new ClipDrawable(new ColorDrawable(0xff2468ac),Gravity.LEFT,ClipDrawable.HORIZONTAL);}};
        String xml="<LinearLayout"+NS+"><ProgressBar style='@android:style/Widget.Material.ProgressBar.Horizontal' android:progressDrawable='@drawable/level' android:progressTint='@null' android:max='200' android:progress='50'/><SeekBar android:theme='@style/Red' android:thumb='@drawable/solid'/></LinearLayout>";
        render(xml,"@style/Blue",null);assertTrue(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString().contains("plugin"));
        ViewGroup root=render(xml,"@style/Blue",plugin);assertEquals(2,inputs.size());assertTrue(inputs.get(0).get("@drawable/solid").contains("#2468ac"));assertTrue(inputs.get(1).get("@drawable/solid").contains("#ac3424"));assertNotSame(inputs.get(0),inputs.get(1));assertFalse(preview.requiresDrawablePlugin);assertEquals(2500,((ProgressBar)root.getChildAt(0)).getProgressDrawable().getLevel());assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void negativeRangesClampingAndInvalidAttributesKeepNativeWidgetsUsable()throws Exception{
        ViewGroup root=render("<LinearLayout"+NS+"><ProgressBar style='@android:style/Widget.ProgressBar.Horizontal' android:min='-10' android:max='-5' android:progress='100' android:secondaryProgress='-99'/><SeekBar android:max='bad' android:progress='1000001' android:enabled='maybe' android:thumbTint='@color/missing' android:progressTintMode='unknown'/><ProgressBar android:indeterminate='false'/></LinearLayout>","",null);
        ProgressBar range=(ProgressBar)root.getChildAt(0);assertEquals(-10,range.getMin());assertEquals(-5,range.getMax());assertEquals(-5,range.getProgress());assertEquals(-10,range.getSecondaryProgress());assertEquals(100,((SeekBar)root.getChildAt(1)).getMax());String warnings=preview.warnings.toString();for(String part:Arrays.asList("max=bad","progress=1000001","enabled=maybe","thumbTint=","progressTintMode=","horizontal style"))assertTrue(warnings,warnings.contains(part));
    }
    @Test public void progressPaddingPreservesRelativeSdkStyleAndResolvesExplicitLogicalOverrides()throws Exception{
        ViewGroup root=render("<LinearLayout"+NS+"><SeekBar style='@android:style/Widget.Material.SeekBar' android:background='@null' android:paddingLeft='8dp' android:paddingRight='9dp' android:paddingTop='2dp'/><SeekBar style='@android:style/Widget.Material.SeekBar' android:background='@null' android:layoutDirection='rtl' android:paddingStart='3dp' android:paddingEnd='7dp' android:padding='10dp'/></LinearLayout>","",null);
        SeekBar plain=new SeekBar(RuntimeEnvironment.getApplication(),null,0,android.R.style.Widget_Material_SeekBar),first=(SeekBar)root.getChildAt(0),logical=(SeekBar)root.getChildAt(1);
        assertEquals(plain.getPaddingStart(),first.getPaddingStart());assertEquals(plain.getPaddingEnd(),first.getPaddingEnd());assertEquals(2,first.getPaddingTop());assertEquals(3,logical.getPaddingStart());assertEquals(7,logical.getPaddingEnd());assertEquals(10,logical.getPaddingTop());assertEquals(10,logical.getPaddingBottom());assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void palettePropertiesAndUndoKeepStandardCompilableXml()throws Exception{
        IdeLayoutDocument document=new IdeLayoutDocument("<LinearLayout"+NS+"/>");document.add("","ProgressBar");assertEquals("@android:style/Widget.Material.ProgressBar.Horizontal",document.element("0").getAttribute("style"));assertEquals("50",document.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"progress"));document.add("","SeekBar");List<String> properties=document.suggestedAttributes("1");assertTrue(properties.contains("android:progressDrawable"));assertTrue(properties.contains("android:thumb"));assertTrue(properties.contains("android:thumbOffset"));assertEquals(Arrays.asList("true","false"),document.attributeChoices("1","android:splitTrack"));String added=document.xml();document.undo();assertEquals(1,IdeLayoutDocument.children(document.element("")).size());document.redo();assertEquals(added,document.xml());
    }
}
