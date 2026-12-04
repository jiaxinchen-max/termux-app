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
public class IdeTextWidgetPluginDeviceTest {
    private static byte[] read(InputStream in)throws Exception{try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[32768];int n;while((n=input.read(b))>=0)out.write(b,0,n);return out.toByteArray();}}
    @Test(timeout=90000) public void originalTextSelectionRatingAdaptersMatchNativeAndRejectInvalidInput()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();
        IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(7,pin.version);
        File cache=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-7.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());Files.write(cache.toPath(),read(test.getAssets().open("designer-drawables.jar")));
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},url->{throw new IOException("Candidate test does not use network");});assertNotNull(plugin.widgets());
            String xml=new String(read(test.getAssets().open("layout-text-widgets/res/layout/text_widgets_main.xml")),StandardCharsets.UTF_8);AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(test.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;Context rtl=new ContextWrapper(test){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}};Context themed=new ContextThemeWrapper(rtl,android.R.style.Theme_Material_Light);
                IdeLayoutDocument document=new IdeLayoutDocument(xml);String before=document.xml();IdeLayoutPreview preview=new IdeLayoutPreview(themed,new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),""),"",plugin,p->{},(p,v)->{},(p,i)->{});
                ViewGroup actual=(ViewGroup)preview.render(document),expected=(ViewGroup)LayoutInflater.from(themed).inflate(test.getResources().getIdentifier("text_widgets_main","layout",test.getPackageName()),null);actual.setForeground(null);measure(actual);measure(expected);assertEquals(before,document.xml());assertFalse(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(7,actual.getChildCount());compare(expected,actual);
                for(int i=0;i<7;i++){expected.getChildAt(i).jumpDrawablesToCurrentState();actual.getChildAt(i).jumpDrawablesToCurrentState();assertArrayEquals("native pixels "+i,pixels(expected.getChildAt(i)),pixels(actual.getChildAt(i)));}
                assertEquals(28,((TextView)actual.getChildAt(0)).getLineHeight());assertEquals(3,((TextView)actual.getChildAt(1)).getMinLines());assertEquals(3,((TextView)actual.getChildAt(1)).getMaxLines());assertEquals("ENABLED",((ToggleButton)actual.getChildAt(3)).getText().toString());
                RadioGroup radio=(RadioGroup)actual.getChildAt(5);assertEquals(1,radio.indexOfChild(radio.findViewById(radio.getCheckedRadioButtonId())));assertFalse(((RadioButton)radio.getChildAt(0)).isChecked());assertTrue(((RadioButton)radio.getChildAt(1)).isChecked());
                RatingBar rating=(RatingBar)actual.getChildAt(6);assertEquals(7,rating.getNumStars());assertEquals(0.25f,rating.getStepSize(),0f);assertEquals(1.25f,rating.getRating(),0f);assertTrue(rating.isIndicator());
                WidgetPlugin.Values values=new WidgetPlugin.Values(){public float dimension(String v){return Float.parseFloat(v.replace("px",""));}public int gravity(String v){return Gravity.START|Gravity.TOP;}};
                String[][] rejected={{"TextView","maxLines","-1"},{"TextView","lines","1001"},{"TextView","lineHeight","-2px"},{"TextView","ellipsize","bogus"},{"Switch","showText","maybe"},{"Switch","switchMinWidth","-1px"},{"RatingBar","numStars","0"},{"RatingBar","numStars","21"},{"RatingBar","stepSize","0"},{"RatingBar","stepSize","NaN"},{"RatingBar","rating","Infinity"},{"RatingBar","rating","-1"},{"RatingBar","isIndicator","maybe"}};
                for(String[] input:rejected){View target=input[0].equals("Switch")?actual.getChildAt(4):input[0].equals("RatingBar")?rating:actual.getChildAt(0);try{assertTrue(plugin.widgets().apply(target,input[1],input[2],values));fail("accepted "+Arrays.toString(input));}catch(IllegalArgumentException expectedError){}}
                assertFalse(plugin.widgets().apply(actual.getChildAt(3),"disabledAlpha","0.3",values));assertFalse(plugin.widgets().apply(radio,"checkedButton","@id/private",values));
                Files.write(new File(app.getCacheDir(),"ide-text-widgets-metrics.json").toPath(),("{\"version\":7,\"native_pixel_widgets\":7,\"native_geometry_and_text_control_properties\":true,\"rating_step_before_rating\":true,\"toggle_labels_before_checked\":true,\"line_height_sdk_semantics\":true,\"rejected_inputs\":"+rejected.length+",\"private_reflection_and_resource_id_handlers_unexposed\":true}").getBytes(StandardCharsets.UTF_8));
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{if(cache.exists())assertTrue(cache.delete());}
    }
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));v.layout(0,0,300,600);}
    private static void compare(View expected,View actual){
        String name=expected.getClass().getSimpleName();assertEquals(name,actual.getClass().getSimpleName());assertEquals(name+" geometry",Arrays.asList(expected.getLeft(),expected.getTop(),expected.getRight(),expected.getBottom()),Arrays.asList(actual.getLeft(),actual.getTop(),actual.getRight(),actual.getBottom()));
        if(expected instanceof TextView){TextView e=(TextView)expected,a=(TextView)actual;assertEquals(name+" text",e.getText().toString(),a.getText().toString());assertEquals(name+" minLines",e.getMinLines(),a.getMinLines());assertEquals(name+" maxLines",e.getMaxLines(),a.getMaxLines());assertEquals(name+" lineHeight",e.getLineHeight(),a.getLineHeight());assertEquals(name+" ellipsize",e.getEllipsize(),a.getEllipsize());assertEquals(name+" drawablePadding",e.getCompoundDrawablePadding(),a.getCompoundDrawablePadding());assertEquals(name+" gravity",e.getGravity(),a.getGravity());}
        if(expected instanceof Switch){Switch e=(Switch)expected,a=(Switch)actual;assertEquals(e.getShowText(),a.getShowText());assertEquals(e.getSplitTrack(),a.getSplitTrack());assertEquals(e.getSwitchMinWidth(),a.getSwitchMinWidth());assertEquals(e.getSwitchPadding(),a.getSwitchPadding());assertEquals(e.getThumbTextPadding(),a.getThumbTextPadding());assertEquals(e.getTextOn().toString(),a.getTextOn().toString());assertEquals(e.getTextOff().toString(),a.getTextOff().toString());}
        if(expected instanceof ViewGroup){ViewGroup e=(ViewGroup)expected,a=(ViewGroup)actual;assertEquals(e.getChildCount(),a.getChildCount());for(int i=0;i<e.getChildCount();i++)compare(e.getChildAt(i),a.getChildAt(i));}
    }
    private static int[] pixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] result=new int[bitmap.getWidth()*bitmap.getHeight()];bitmap.getPixels(result,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());bitmap.recycle();return result;}
}
