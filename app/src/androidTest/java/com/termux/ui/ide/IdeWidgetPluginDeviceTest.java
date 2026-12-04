package com.termux.ui.ide;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeWidgetPluginDeviceTest {
    private static byte[] read(InputStream in)throws Exception{try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[32768];int n;while((n=input.read(b))>=0)out.write(b,0,n);return out.toByteArray();}}
    @Test(timeout=90000) public void originalAdaptersNativeGeometryPixelsAndRejectedValues()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();
        IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(6,pin.version);
        File cache=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-6.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());Files.write(cache.toPath(),read(test.getAssets().open("designer-drawables.jar")));
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},url->{throw new IOException("No network needed for candidate test");});assertNotNull(plugin.widgets());
            assertTrue(plugin.widgets().getClass().getClassLoader() instanceof dalvik.system.DexClassLoader);
            String xml=new String(read(test.getAssets().open("layout-widgets/res/layout/widgets_main.xml")),StandardCharsets.UTF_8);
            AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(test.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;Context rtl=new android.content.ContextWrapper(test){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}};Context themed=new ContextThemeWrapper(rtl,android.R.style.Theme_Material_Light);
                IdeLayoutDocument document=new IdeLayoutDocument(xml);String before=document.xml();
                IdeLayoutPreview preview=new IdeLayoutPreview(themed,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin,p->{},(p,v)->{},(p,i)->{});
                ViewGroup actual=(ViewGroup)preview.render(document),expected=(ViewGroup)LayoutInflater.from(themed).inflate(test.getResources().getIdentifier("widgets_main","layout",test.getPackageName()),null);
                actual.setForeground(null);measure(actual);measure(expected);assertEquals(before,document.xml());assertFalse(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(6,actual.getChildCount());
                compareTree(expected,actual);
                FrameLayout frame=(FrameLayout)actual.getChildAt(0);assertEquals(143,frame.getMinimumWidth());assertEquals(31,frame.getMinimumHeight());assertEquals(-2.25f,frame.getTranslationY(),0f);assertEquals(3.25f,frame.getElevation(),0f);
                assertTrue(((ScrollView)actual.getChildAt(2)).isFillViewport());assertTrue(((HorizontalScrollView)actual.getChildAt(3)).isFillViewport());assertEquals(1,((LinearLayout)actual.getChildAt(1)).getBaselineAlignedChildIndex());
                GridLayout grid=(GridLayout)actual.getChildAt(5);assertEquals(2,grid.getColumnCount());assertEquals(2,grid.getRowCount());assertEquals(4,grid.getChildCount());assertEquals(GridLayout.ALIGN_BOUNDS,grid.getAlignmentMode());assertFalse(grid.isColumnOrderPreserved());assertFalse(grid.isRowOrderPreserved());assertFalse(grid.getUseDefaultMargins());assertEquals(3f,((LinearLayout)actual.getChildAt(1)).getWeightSum(),0f);assertTrue(((LinearLayout)actual.getChildAt(1)).isMeasureWithLargestChildEnabled());assertFalse(((LinearLayout)actual.getChildAt(1)).isBaselineAligned());assertTrue(frame.getMeasureAllChildren());
                for(int i=0;i<6;i++)assertArrayEquals("native pixels child "+i,pixels(expected.getChildAt(i)),pixels(actual.getChildAt(i)));
                WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String v){return Float.parseFloat(v.replace("px",""));}public int gravity(String v){return Gravity.START|Gravity.TOP;}};
                String[][] bad={{"alpha","NaN"},{"alpha","1.5"},{"rotation","Infinity"},{"scaleX","101"},{"minWidth","-1px"},{"elevation","70000px"},{"clipChildren","maybe"},{"textDirection","wrong"},{"rowCount","129"},{"columnCount","0"},{"columnCount","@integer/missing"},{"columnCount","999999999999"},{"baselineAlignedChildIndex","9"}};
                for(String[] pair:bad){View target=pair[0].endsWith("Count")?grid:pair[0].equals("baselineAlignedChildIndex")?actual.getChildAt(1):actual;try{assertTrue(plugin.widgets().apply(target,pair[0],pair[1],values));fail("accepted "+Arrays.toString(pair));}catch(IllegalArgumentException expectedError){}}
                assertFalse(plugin.widgets().apply(frame,"onClick","java.method",values));assertNull(plugin.widgets().create(themed,"com.example.UntrustedView"));
                assertNull(actual.getLayoutTransition());
                assertTrue(plugin.widgets().apply(actual,"animateLayoutChanges","true",values));assertNotNull(actual.getLayoutTransition());assertTrue(plugin.widgets().apply(actual,"animateLayoutChanges","false",values));assertNull(actual.getLayoutTransition());
                String invalid="<GridLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:columnCount='0' android:rowCount='2'/>";preview.render(new IdeLayoutDocument(invalid));assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("columnCount=0"));
                ViewGroup limited=(ViewGroup)preview.render(new IdeLayoutDocument("<GridLayout xmlns:android='"+IdeLayoutDocument.ANDROID+"' android:columnCount='1' android:rowCount='1'><View/><View/></GridLayout>"));measure(limited);assertEquals(1,limited.getChildCount());assertTrue(preview.warnings.toString(),preview.warnings.toString().contains("children exceed"));
                Files.write(new File(app.getCacheDir(),"ide-widgets-metrics.json").toPath(),("{\"version\":6,\"original_adapters\":8,\"native_geometry_tree\":true,\"native_pixel_widgets\":6,\"rejected_values\":"+bad.length+",\"no_project_code\":true,\"source_unchanged\":true,\"animate_false_fixed\":true}").getBytes(StandardCharsets.UTF_8));
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{if(cache.exists())assertTrue(cache.delete());}
    }
    private static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY));view.layout(0,0,300,400);}
    private static void compareTree(View expected,View actual){
        String name=expected.getClass().getSimpleName();assertEquals(name,actual.getClass().getSimpleName());assertEquals(name+" bounds",Arrays.asList(expected.getLeft(),expected.getTop(),expected.getRight(),expected.getBottom()),Arrays.asList(actual.getLeft(),actual.getTop(),actual.getRight(),actual.getBottom()));
        assertEquals(name,expected.getMinimumWidth(),actual.getMinimumWidth());assertEquals(name,expected.getMinimumHeight(),actual.getMinimumHeight());
        assertEquals(name+" getAlpha",expected.getAlpha(),actual.getAlpha(),0f);assertEquals(name+" getRotation",expected.getRotation(),actual.getRotation(),0f);assertEquals(name+" getScaleX",expected.getScaleX(),actual.getScaleX(),0f);assertEquals(name+" getScaleY",expected.getScaleY(),actual.getScaleY(),0f);assertEquals(name+" getTranslationX",expected.getTranslationX(),actual.getTranslationX(),0f);assertEquals(name+" getTranslationY",expected.getTranslationY(),actual.getTranslationY(),0f);assertEquals(name+" getTranslationZ",expected.getTranslationZ(),actual.getTranslationZ(),0f);assertEquals(name+" getPivotX",expected.getPivotX(),actual.getPivotX(),0f);assertEquals(name+" getPivotY",expected.getPivotY(),actual.getPivotY(),0f);assertEquals(name+" getElevation",expected.getElevation(),actual.getElevation(),0f);assertEquals(name+" getTextAlignment",expected.getTextAlignment(),actual.getTextAlignment());assertEquals(name+" getTextDirection",expected.getTextDirection(),actual.getTextDirection());assertEquals(name+" getClipToOutline",expected.getClipToOutline(),actual.getClipToOutline());
        if(expected instanceof ViewGroup){ViewGroup e=(ViewGroup)expected,a=(ViewGroup)actual;assertEquals(e.getChildCount(),a.getChildCount());assertEquals(e.getClipChildren(),a.getClipChildren());assertEquals(e.getClipToPadding(),a.getClipToPadding());assertEquals(e.getLayoutMode(),a.getLayoutMode());assertEquals(e.getDescendantFocusability(),a.getDescendantFocusability());for(int i=0;i<e.getChildCount();i++)compareTree(e.getChildAt(i),a.getChildAt(i));}
    }
    private static int[] pixels(View view){Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));int[] result=new int[image.getWidth()*image.getHeight()];image.getPixels(result,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());image.recycle();return result;}
}
