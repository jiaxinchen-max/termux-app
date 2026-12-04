package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import static org.junit.Assert.*;

/** Calls the actual Termux JVM; compares its selected sources against independent AAPT resources. */
public final class IdeSourceSetDeviceChecks {
    public static JSONObject verify(Context app,Context test,File project,File layout)throws Exception{
        IdeLayoutSourceSets sets=IdeLayoutSourceSets.detect(app,project,layout);assertNotNull(sets);assertTrue(sets.needed);JSONArray groups=sets.snapshot();assertEquals(2,groups.getJSONObject(0).getJSONArray("roots").length());String xml=new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8);
        JSONObject result=new IdeNativeLanguageClient().request(app,project,layout,xml,19,0,new JSONArray(),"resources-merge",groups);assertEquals("agp-sdk-common-31.6.1",result.getString("engine"));assertTrue(result.getInt("roots")>=3);DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});IdeLayoutResources base=IdeLayoutResources.read(project,layout);AtomicReference<Throwable> failure=new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
            for(boolean land:new boolean[]{false,true}){
                Configuration profile=IdeLayoutConfigurations.profile(app);if(land){profile.orientation=Configuration.ORIENTATION_LANDSCAPE;profile.screenWidthDp=640;profile.screenHeightDp=360;}
                Context nativeContext=new ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutResources merged=IdeLayoutResources.merged(base,result.getJSONObject("files"),plugin.resources(),profile);IdeLayoutPreview preview=new IdeLayoutPreview(nativeContext,merged,"",plugin,p->{},(p,v)->{},(p,i)->{});ViewGroup actual=(ViewGroup)preview.render(new IdeLayoutDocument(xml)),expected=(ViewGroup)LayoutInflater.from(nativeContext).inflate(test.getResources().getIdentifier("ss_main","layout",test.getPackageName()),null);actual.setForeground(null);measure(actual);measure(expected);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(4,actual.getChildCount());
                for(int i=0;i<4;i++){View a=actual.getChildAt(i),e=expected.getChildAt(i);assertEquals(e.getClass(),a.getClass());assertEquals(Arrays.asList(e.getLeft(),e.getTop(),e.getRight(),e.getBottom()),Arrays.asList(a.getLeft(),a.getTop(),a.getRight(),a.getBottom()));if(a instanceof TextView){assertEquals(((TextView)e).getText().toString(),((TextView)a).getText().toString());assertEquals(((TextView)e).getTextSize(),((TextView)a).getTextSize(),0f);}e.jumpDrawablesToCurrentState();a.jumpDrawablesToCurrentState();assertArrayEquals("native pixels "+land+" child "+i,pixels(e),pixels(a));}
                assertEquals(land?"land-main-title":"debug-title",((TextView)actual.getChildAt(0)).getText().toString());assertEquals(land?"land-main-part":"debug-part",((TextView)actual.getChildAt(1)).getText().toString());assertEquals("shared-root",((TextView)actual.getChildAt(3)).getText().toString());assertFalse(new IdeLayoutStyles.Resolver(merged.styles,v->fail(v)).items("@style/SourceSetCard").containsKey("android:textSize"));
            }
        }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        JSONObject binary=IdeBinarySourceSetDeviceChecks.verify(app,test,project,plugin,result.getJSONObject("files"),xml);
        assertEquals(xml,new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8));return new JSONObject().put("native_jvm_merger",true).put("profiles",2).put("widgets_per_profile",4).put("strict_native_pixels",true).put("source_set_order_and_equal_root_groups",true).put("whole_style_override",true).put("qualified_main_beats_debug_default",true).put("snapshot_files",result.getJSONObject("files").length()).put("native_system_resource_apk_from_actual_merged_sources",true).put("state_color_pixel_comparisons",4).put("qualified_main_color_beats_debug_default",true).put("binary_images",binary);
    }
    public static File resourceTask(Context context){File root=new File(context.getFilesDir(),"ide-language-tasks");for(File dir:Optional.ofNullable(root.listFiles()).orElse(new File[0])){try{File script=new File(dir,"toolchain.sh"),pid=new File(dir,"pid");if(script.isFile()&&pid.isFile()&&new String(Files.readAllBytes(script.toPath()),StandardCharsets.UTF_8).contains("resource-merger-"))return dir;}catch(IOException ignored){}}return null;}
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY));v.layout(0,0,300,400);}
    private static int[] pixels(View view){Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));int[] result=new int[bitmap.getWidth()*bitmap.getHeight()];bitmap.getPixels(result,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());bitmap.recycle();return result;}
}
