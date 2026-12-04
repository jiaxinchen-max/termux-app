package com.termux.ui.ide;

import android.content.*;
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
public class IdeSwitcherPluginDeviceTest {
    private static byte[] read(InputStream input)throws Exception{try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[32768];int n;while((n=in.read(b))>=0)out.write(b,0,n);return out.toByteArray();}}
    @Test(timeout=90000) public void originalSwitchersMatchNativeBothChildrenAndBoundInvalidTrees()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(10,pin.version);
        File cache=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-10.archive"),project=new File(app.getCacheDir(),"switchers-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/switchers_main.xml");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());Files.write(cache.toPath(),read(test.getAssets().open("designer-drawables.jar")));copy(test,"layout-switchers/res",res);
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},url->{throw new IOException("No candidate network");});String xml=new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8);IdeLayoutResources resources=IdeLayoutResources.read(project,layout);AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                Context themed=new ContextThemeWrapper(test,android.R.style.Theme_Material_Light);IdeLayoutDocument document=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(themed,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup actual=(ViewGroup)preview.render(document),expected=(ViewGroup)LayoutInflater.from(themed).inflate(test.getResources().getIdentifier("switchers_main","layout",test.getPackageName()),null);actual.setForeground(null);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(5,actual.getChildCount());
                for(int state=0;state<2;state++){
                    for(int i=0;i<5;i++){((ViewAnimator)actual.getChildAt(i)).setDisplayedChild(state);((ViewAnimator)expected.getChildAt(i)).setDisplayedChild(state);}
                    measure(actual);measure(expected);compare(expected,actual);
                    for(int i=0;i<5;i++)assertArrayEquals("container pixels "+i+" child "+state,pixels(expected.getChildAt(i)),pixels(actual.getChildAt(i)));
                }
                assertEquals(xml,document.xml());assertFalse(((ViewFlipper)actual.getChildAt(4)).isAutoStart());assertFalse(((ViewFlipper)actual.getChildAt(4)).isFlipping());assertFalse(preview.requiresDrawablePlugin);
                String ns=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
                for(String bad:new String[]{"<ViewSwitcher"+ns+"><View/><View/><View/></ViewSwitcher>","<TextSwitcher"+ns+"><View/><TextView/></TextSwitcher>","<ImageSwitcher"+ns+"><TextView/><ImageView android:src='@drawable/switcher_first'/></ImageSwitcher>"}){
                    IdeLayoutDocument malformed=new IdeLayoutDocument(bad);IdeLayoutPreview safe=new IdeLayoutPreview(themed,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});assertNotNull(safe.render(malformed));assertFalse(safe.warnings.isEmpty());assertEquals(bad,malformed.xml());
                }
                WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String v){return Float.parseFloat(v.replace("px",""));}public int gravity(String v){return Gravity.START|Gravity.TOP;}};String[][] invalid={{"flipInterval","0"},{"flipInterval","99"},{"flipInterval","60001"},{"flipInterval","-1"},{"autoStart","maybe"},{"animateFirstView","maybe"}};
                for(String[] input:invalid)try{plugin.widgets().apply(actual.getChildAt(4),input[0],input[1],values);fail(Arrays.toString(input));}catch(IllegalArgumentException expectedError){}
                assertFalse(plugin.widgets().apply(actual.getChildAt(0),"inAnimation","@anim/project_code",values));Files.write(new File(app.getCacheDir(),"ide-switchers-metrics.json").toPath(),("{\"version\":10,\"native_containers\":5,\"displayed_children\":2,\"strict_pixels_and_subtree_geometry\":true,\"invalid_hierarchies\":3,\"invalid_attributes\":"+invalid.length+",\"source_unchanged\":true}").getBytes(StandardCharsets.UTF_8));
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{if(cache.exists())assertTrue(cache.delete());delete(project);}
    }
    private static void copy(Context test,String path,File target)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){assertTrue(target.isDirectory()||target.mkdirs());for(String name:children)copy(test,path+"/"+name,new File(target,name));}else{assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),read(test.getAssets().open(path)));}}
    private static void delete(File file){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);file.delete();}
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));v.layout(0,0,300,600);}
    private static void compare(View expected,View actual){
        String name=expected.getClass().getSimpleName();assertEquals(name,actual.getClass().getSimpleName());assertEquals(name+" geometry",Arrays.asList(expected.getLeft(),expected.getTop(),expected.getRight(),expected.getBottom()),Arrays.asList(actual.getLeft(),actual.getTop(),actual.getRight(),actual.getBottom()));assertEquals(name+" visibility",expected.getVisibility(),actual.getVisibility());
        if(expected instanceof TextView)assertEquals(((TextView)expected).getText().toString(),((TextView)actual).getText().toString());
        if(expected instanceof ViewAnimator){ViewAnimator e=(ViewAnimator)expected,a=(ViewAnimator)actual;assertEquals(e.getAnimateFirstView(),a.getAnimateFirstView());assertEquals(e.getMeasureAllChildren(),a.getMeasureAllChildren());assertEquals(e.getDisplayedChild(),a.getDisplayedChild());assertEquals(e.getChildCount(),a.getChildCount());}
        if(expected instanceof ViewGroup){ViewGroup e=(ViewGroup)expected,a=(ViewGroup)actual;assertEquals(e.getChildCount(),a.getChildCount());for(int i=0;i<e.getChildCount();i++)compare(e.getChildAt(i),a.getChildAt(i));}
    }
    private static int[] pixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] result=new int[bitmap.getWidth()*bitmap.getHeight()];bitmap.getPixels(result,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());bitmap.recycle();return result;}
}
