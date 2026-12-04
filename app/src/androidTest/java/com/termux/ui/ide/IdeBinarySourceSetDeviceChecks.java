package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import static org.junit.Assert.*;

/** Actual remote-built JVM output -> device AAPT2 -> platform Resources, no simulated model. */
public final class IdeBinarySourceSetDeviceChecks {
    public static JSONObject verify(Context app,Context test,File project,DrawablePlugin plugin,JSONObject selected,String xml)throws Exception{
        LayoutArchivePlugin engine=plugin.layouts();assertNotNull(engine);String before=selected.toString();int images=0;
        for(Iterator<String> keys=selected.keys();keys.hasNext();){String path=keys.next();Object value=selected.get(path);if(!(value instanceof JSONObject))continue;
            String source="main/res/"+(path.startsWith("mipmap")?"mipmap/":"drawable/")+path.substring(path.indexOf('/')+1);if(path.startsWith("drawable-mdpi"))source="debug/res/drawable-mdpi/bi_png.png";else if(path.startsWith("drawable-xhdpi"))source="main/res/drawable-xhdpi/bi_png.png";
            assertArrayEquals(path,Files.readAllBytes(new File(project,"app/src/"+source).toPath()),Base64.getDecoder().decode(((JSONObject)value).getString("base64")));images++;
        }assertEquals(6,images);
        JSONObject files=new JSONObject(before);assertTrue(files.has("color/ss_state.xml"));assertTrue(files.has("color-land/ss_state.xml"));files.put("layout/ss_main.xml",xml.replace("<TextView style=","<TextView android:textColor='@color/ss_state' style="));files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",files.getString("layout/bi_combined.xml"));
        File task=new File(app.getCacheDir(),"native-binary-source-sets-"+UUID.randomUUID());assertTrue(task.mkdir());long start=android.os.SystemClock.uptimeMillis();try{
            IdeToolchain tools=new IdeToolchain(app);File platform=new File(tools.sdk,"platforms/android-34/android.jar"),apk=engine.compileSnapshot(task,files,tools.aapt2,platform,tools.environment(app));long compileMs=android.os.SystemClock.uptimeMillis()-start;
            AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                for(int density:new int[]{160,320}){boolean land=density==320;Configuration profile=IdeLayoutConfigurations.profile(app);profile.densityDpi=density;if(land){profile.orientation=Configuration.ORIENTATION_LANDSCAPE;profile.screenWidthDp=640;profile.screenHeightDp=360;}
                    Context c=new ContextThemeWrapper(test.createConfigurationContext(profile),android.R.style.Theme_Material_Light_NoActionBar);ViewGroup actual=(ViewGroup)engine.inflate(app,apk,"",profile);assertEquals("plain-resource-name",actual.getResources().getString(actual.getResources().getIdentifier("onClick","string",LayoutArchivePlugin.PACKAGE)));FrameLayout expected=new FrameLayout(c);expected.setBackgroundColor(Color.WHITE);LayoutInflater.from(c).inflate(test.getResources().getIdentifier("bi_combined","layout",test.getPackageName()),expected,true);
                    ViewGroup actualRoot=(ViewGroup)actual.getChildAt(0),expectedRoot=(ViewGroup)expected.getChildAt(0);TextView a=(TextView)((ViewGroup)actualRoot.getChildAt(0)).getChildAt(0),e=(TextView)((ViewGroup)expectedRoot.getChildAt(0)).getChildAt(0);e.setTextColor(c.getColorStateList(test.getResources().getIdentifier("ss_state","color",test.getPackageName())));
                    ViewGroup pictures=(ViewGroup)actualRoot.getChildAt(1);assertEquals(7,pictures.getChildCount());BitmapDrawable png=(BitmapDrawable)((ImageView)pictures.getChildAt(0)).getDrawable();assertEquals(density==160?8:16,png.getIntrinsicWidth());assertEquals(density==160?0xff1155cc:0xff9922aa,png.getBitmap().getPixel(0,0));assertTrue(((ImageView)pictures.getChildAt(1)).getDrawable() instanceof BitmapDrawable);assertTrue(((ImageView)pictures.getChildAt(2)).getDrawable() instanceof NinePatchDrawable);assertTrue(((ImageView)pictures.getChildAt(3)).getDrawable() instanceof BitmapDrawable);assertTrue(((ImageView)pictures.getChildAt(4)).getDrawable() instanceof BitmapDrawable);assertTrue(((ImageView)pictures.getChildAt(5)).getDrawable() instanceof BitmapDrawable);assertTrue(((ImageView)pictures.getChildAt(6)).getDrawable() instanceof AdaptiveIconDrawable);
                    Rect padding=new Rect(),reference=new Rect();((ImageView)pictures.getChildAt(2)).getDrawable().getPadding(padding);((ImageView)((ViewGroup)expectedRoot.getChildAt(1)).getChildAt(2)).getDrawable().getPadding(reference);assertEquals(reference,padding);assertTrue(padding.left>0&&padding.top>0);
                    for(boolean enabled:new boolean[]{true,false}){a.setEnabled(enabled);e.setEnabled(enabled);measure(actual);measure(expected);assertEquals(land?(enabled?0xffee4400:0xff663399):(enabled?0xff1255aa:0xffbb2211),a.getCurrentTextColor());assertArrayEquals("image+state pixels "+density+"/"+enabled,pixels(expected),pixels(actual));}
                }
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
            int rejected=0;byte[] png=Files.readAllBytes(new File(project,"app/src/main/res/drawable-mdpi/bi_png.png").toPath());reject(engine,task,tools,"drawable/invalid.png",new byte[]{1,2,3},"image type");rejected++;reject(engine,task,tools,"drawable/wrong.jpg",png,"image type");rejected++;
            reject(engine,task,tools,"drawable/huge.png",asset(test,"binary-image-probes/oversized.png"),"pixel limit");rejected++;
            byte[] animated=asset(test,"binary-image-probes/animated.webp");Drawable decoded=ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(animated)));assertTrue("negative fixture must really be animated",decoded instanceof AnimatedImageDrawable);((AnimatedImageDrawable)decoded).stop();reject(engine,task,tools,"drawable/animated.webp",animated,"animated");rejected++;
            for(String bad:new String[]{"<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:inputMethod='com.project.Trap'/>","<resources><style name='Trap'><item name='android:onClick'>finish</item></style></resources>"}){JSONObject unsafe=new JSONObject().put("layout/"+LayoutArchivePlugin.ROOT+".xml","<View/>").put(bad.startsWith("<resources")?"values/trap.xml":"layout/trap.xml",bad);try{engine.compileSnapshot(task,unsafe,tools.aapt2,platform,Collections.emptyMap());fail("Reflective Android property accepted");}catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains("Unsupported native preview attribute"));}}assertEquals(before,selected.toString());return new JSONObject().put("source_images_byte_identical",images).put("density_profiles",new JSONArray().put(160).put(320)).put("picture_widgets_per_profile",7).put("strict_combined_image_state_pixel_comparisons",4).put("nine_patch_native_type_and_padding",true).put("mipmap_png_and_adaptive_icon_native_types",true).put("png_density_intrinsics_and_overlay_pixels",true).put("sdk_image_rejections",rejected).put("plain_onclick_resource_name_allowed",true).put("android_reflection_properties_rejected",2).put("valid_animated_webp_recognized_and_rejected",true).put("device_compile_link_ms",compileMs).put("resource_apk_bytes",apk.length());
        }finally{delete(task);}
    }
    private static void reject(LayoutArchivePlugin engine,File task,IdeToolchain tools,String path,byte[] bytes,String message)throws Exception{JSONObject snapshot=new JSONObject().put("layout/"+LayoutArchivePlugin.ROOT+".xml","<View xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='1px' android:layout_height='1px'/>").put(path,new JSONObject().put("base64",Base64.getEncoder().encodeToString(bytes)));try{engine.compileSnapshot(task,snapshot,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),Collections.emptyMap());fail(path);}catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains(message));}}
    private static byte[] asset(Context context,String name)throws IOException{try(InputStream in=context.getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);return out.toByteArray();}}
    private static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));view.layout(0,0,300,640);}
    private static int[] pixels(View view){Bitmap b=Bitmap.createBitmap(300,640,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));int[] pixels=new int[300*640];b.getPixels(pixels,0,300,0,0,300,640);b.recycle();return pixels;}
    private static void delete(File file){if(file.isDirectory())for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);file.delete();}
}
