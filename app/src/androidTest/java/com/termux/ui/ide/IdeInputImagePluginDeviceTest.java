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
public class IdeInputImagePluginDeviceTest {
    private static byte[] read(InputStream input)throws Exception{try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[32768];int n;while((n=in.read(b))>=0)out.write(b,0,n);return out.toByteArray();}}
    @Test(timeout=90000) public void originalInputImageAdaptersMatchNativeAndRejectInvalidInput()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;
        try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(9,pin.version);
        File cache=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-9.archive"),project=new File(app.getCacheDir(),"input-image-"+UUID.randomUUID()),res=new File(project,"app/src/main/res"),layout=new File(res,"layout/input_image_main.xml");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());Files.write(cache.toPath(),read(test.getAssets().open("designer-drawables.jar")));copy(test,"layout-input-image/res",res);
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},url->{throw new IOException("No candidate network");});assertNotNull(plugin.widgets());String xml=new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8);IdeLayoutResources resources=IdeLayoutResources.read(project,layout);AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                Context themed=new ContextThemeWrapper(test,android.R.style.Theme_Material_Light);IdeLayoutDocument document=new IdeLayoutDocument(xml);IdeLayoutPreview preview=new IdeLayoutPreview(themed,resources,"",plugin,p->{},(p,v)->{},(p,i)->{});
                ViewGroup actual=(ViewGroup)preview.render(document),expected=(ViewGroup)LayoutInflater.from(themed).inflate(test.getResources().getIdentifier("input_image_main","layout",test.getPackageName()),null);actual.setForeground(null);disableFocus(expected);measure(actual);measure(expected);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertFalse(preview.requiresDrawablePlugin);assertEquals(xml,document.xml());assertEquals(7,actual.getChildCount());compare(expected,actual);
                for(int state=0;state<2;state++){
                    ((CheckedTextView)actual.getChildAt(3)).setChecked(state==1);((CheckedTextView)expected.getChildAt(3)).setChecked(state==1);
                    for(int i=0;i<6;i++){expected.getChildAt(i).jumpDrawablesToCurrentState();actual.getChildAt(i).jumpDrawablesToCurrentState();assertArrayEquals("native pixels "+i+" state "+state,pixels(expected.getChildAt(i)),pixels(actual.getChildAt(i)));}
                }
                for(int i=0;i<3;i++){assertFalse(actual.getChildAt(i).isFocusable());assertFalse(actual.getChildAt(i).isSaveEnabled());}assertEquals(3,((AutoCompleteTextView)actual.getChildAt(1)).getThreshold());assertEquals(2,((AutoCompleteTextView)actual.getChildAt(2)).getThreshold());
                WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String v){return Float.parseFloat(v.replace("px",""));}public int gravity(String v){return Gravity.START|Gravity.TOP;}};
                String[][] invalid={{"1","completionThreshold","0"},{"1","completionThreshold","-1"},{"1","completionThreshold","1001"},{"1","dropDownWidth","-4px"},{"1","dropDownHeight","NaNpx"},{"1","completionHint","@string/unresolved"},{"4","maxWidth","-1px"},{"4","maxHeight","Infinitypx"},{"4","cropToPadding","maybe"},{"4","tint","@color/unresolved"},{"4","tint","#oops"},{"4","tintMode","src"},{"3","checkMarkTintMode","unknown"}};
                for(String[] input:invalid){try{plugin.widgets().apply(actual.getChildAt(Integer.parseInt(input[0])),input[1],input[2],values);fail(Arrays.toString(input));}catch(IllegalArgumentException expectedError){}}
                assertFalse(plugin.widgets().apply(actual.getChildAt(1),"dropDownAnchor","@id/private",values));assertFalse(plugin.widgets().apply(actual.getChildAt(4),"src","@drawable/private",values));
                assertTrue(plugin.widgets().apply(actual.getChildAt(4),"tint","@null",values));assertNull(((ImageView)actual.getChildAt(4)).getImageTintList());assertTrue(plugin.widgets().apply(actual.getChildAt(3),"checkMarkTint","@null",values));assertNull(((CheckedTextView)actual.getChildAt(3)).getCheckMarkTintList());
                Files.write(new File(app.getCacheDir(),"ide-input-image-metrics.json").toPath(),("{\"version\":9,\"native_widgets\":7,\"native_pixel_widgets\":6,\"checked_states\":2,\"popup_sizes_and_positive_thresholds\":true,\"tint_clear\":true,\"focus_and_view_state_disabled\":true,\"invalid_inputs\":"+invalid.length+",\"source_unchanged\":true}").getBytes(StandardCharsets.UTF_8));
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{if(cache.exists())assertTrue(cache.delete());delete(project);}
    }
    private static void copy(Context test,String path,File target)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){assertTrue(target.isDirectory()||target.mkdirs());for(String name:children)copy(test,path+"/"+name,new File(target,name));}else{assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),read(test.getAssets().open(path)));}}
    private static void delete(File file){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);file.delete();}
    private static void disableFocus(View view){if(view instanceof EditText){view.setFocusable(false);view.setFocusableInTouchMode(false);view.setSaveEnabled(false);}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)disableFocus(((ViewGroup)view).getChildAt(i));}
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));v.layout(0,0,300,600);}
    private static void compare(View expected,View actual){
        String name=expected.getClass().getSimpleName();assertEquals(name,actual.getClass().getSimpleName());assertEquals(name+" geometry",Arrays.asList(expected.getLeft(),expected.getTop(),expected.getRight(),expected.getBottom()),Arrays.asList(actual.getLeft(),actual.getTop(),actual.getRight(),actual.getBottom()));assertEquals(name+" padding",Arrays.asList(expected.getPaddingLeft(),expected.getPaddingTop(),expected.getPaddingRight(),expected.getPaddingBottom()),Arrays.asList(actual.getPaddingLeft(),actual.getPaddingTop(),actual.getPaddingRight(),actual.getPaddingBottom()));
        if(expected instanceof TextView){TextView e=(TextView)expected,a=(TextView)actual;assertEquals(name,e.getText().toString(),a.getText().toString());assertEquals(name,e.getGravity(),a.getGravity());}
        if(expected instanceof AutoCompleteTextView){AutoCompleteTextView e=(AutoCompleteTextView)expected,a=(AutoCompleteTextView)actual;assertEquals(name,e.getThreshold(),a.getThreshold());assertEquals(name,e.getDropDownWidth(),a.getDropDownWidth());assertEquals(name,e.getDropDownHeight(),a.getDropDownHeight());}
        if(expected instanceof CheckedTextView){CheckedTextView e=(CheckedTextView)expected,a=(CheckedTextView)actual;assertEquals(e.isChecked(),a.isChecked());assertEquals(e.getCheckMarkTintList().getDefaultColor(),a.getCheckMarkTintList().getDefaultColor());assertEquals(e.getCheckMarkTintMode(),a.getCheckMarkTintMode());}
        if(expected instanceof ImageView){ImageView e=(ImageView)expected,a=(ImageView)actual;assertEquals(e.getBaseline(),a.getBaseline());assertEquals(e.getBaselineAlignBottom(),a.getBaselineAlignBottom());assertEquals(e.getCropToPadding(),a.getCropToPadding());assertEquals(e.getMaxWidth(),a.getMaxWidth());assertEquals(e.getMaxHeight(),a.getMaxHeight());assertEquals(e.getScaleType(),a.getScaleType());assertEquals(e.getImageTintList().getDefaultColor(),a.getImageTintList().getDefaultColor());assertEquals(e.getImageTintMode(),a.getImageTintMode());}
        if(expected instanceof ViewGroup){ViewGroup e=(ViewGroup)expected,a=(ViewGroup)actual;assertEquals(e.getChildCount(),a.getChildCount());for(int i=0;i<e.getChildCount();i++)compare(e.getChildAt(i),a.getChildAt(i));}
    }
    private static int[] pixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] result=new int[bitmap.getWidth()*bitmap.getHeight()];bitmap.getPixels(result,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());bitmap.recycle();return result;}
}
