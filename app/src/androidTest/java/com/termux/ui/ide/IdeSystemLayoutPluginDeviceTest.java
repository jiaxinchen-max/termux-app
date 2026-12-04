package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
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
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class IdeSystemLayoutPluginDeviceTest {
    @Test(timeout=180000) public void nativeDeviceCompileOriginalInflaterPixelsAndRejectedInputs()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(11,pin.version);
        File download=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-11.archive"),task=new File(app.getCacheDir(),"system-layout-engine-"+UUID.randomUUID());assertFalse(download.exists());assertTrue(download.getParentFile().isDirectory()||download.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.copy(in,download.toPath());}assertTrue(task.mkdir());
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},u->{throw new IOException("Candidate is offline");});LayoutArchivePlugin engine=plugin.layouts();assertNotNull(engine);assertTrue(engine.getClass().getClassLoader() instanceof dalvik.system.DexClassLoader);Map<String,String> files=fixture(test);files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",files.get("layout/ra_main.xml"));IdeToolchain tools=new IdeToolchain(app);
            long start=android.os.SystemClock.uptimeMillis();File apk=engine.compile(task,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));long nativeMs=android.os.SystemClock.uptimeMillis()-start;assertTrue(apk.isFile());String hostName=app.getString(com.termux.R.string.application_name);Configuration original=new Configuration(app.getResources().getConfiguration());AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{for(boolean land:new boolean[]{false,true,false}){
                Configuration profile=new Configuration(original);profile.orientation=land?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT;profile.screenWidthDp=land?640:360;profile.screenHeightDp=land?360:640;
                ViewGroup actual=(ViewGroup)engine.inflate(app,apk,"@style/ArchiveTheme",profile);Context c=new ContextThemeWrapper(test.createConfigurationContext(profile),test.getResources().getIdentifier("ArchiveTheme","style",test.getPackageName()));FrameLayout expected=new FrameLayout(c);expected.setBackgroundColor(Color.WHITE);LayoutInflater.from(c).inflate(test.getResources().getIdentifier("ra_main","layout",test.getPackageName()),expected,true);
                TextView text=(TextView)((ViewGroup)actual.getChildAt(0)).getChildAt(0),reference=(TextView)((ViewGroup)expected.getChildAt(0)).getChildAt(0);assertEquals(land?"archive-landscape":"archive-portrait",text.getText().toString());assertFalse(text.isSaveEnabled());assertEquals(0,actual.getResources().getIdentifier("application_name","string",app.getPackageName()));
                for(boolean enabled:new boolean[]{true,false}){text.setEnabled(enabled);reference.setEnabled(enabled);measure(actual);measure(expected);assertEquals(enabled?0xff1255aa:0xffbb2211,text.getCurrentTextColor());assertArrayEquals("native land="+land+" enabled="+enabled,pixels(expected),pixels(actual));}
                assertEquals(original,app.getResources().getConfiguration());assertEquals(hostName,app.getString(com.termux.R.string.application_name));
            }}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());
            int bad=0;for(String xml:new String[]{"<fragment/>","<view class='com.termux.ui.activity.IdeActivity'/>","<WebView/>","<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:onClick='finish'/>","<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:inputMethod='com.termux.ui.activity.IdeActivity'/>","<include layout='@layout/"+LayoutArchivePlugin.ROOT+"'/>","<!DOCTYPE TextView><TextView/>"}){Map<String,String> invalid=new TreeMap<>(files);invalid.put("layout/"+LayoutArchivePlugin.ROOT+".xml",xml);reject(engine,task,invalid);bad++;}
            Map<String,String> invalid=new TreeMap<>(files);invalid.put("values/trap.xml","<resources><style name='Trap'><item name='android:onClick'>finish</item></style></resources>");reject(engine,task,invalid);bad++;
            invalid=new TreeMap<>(files);invalid.put("drawable/trap.xml","<drawable class='com.termux.ui.activity.IdeActivity'/>");reject(engine,task,invalid);bad++;
            Thread.currentThread().interrupt();try{engine.compile(task,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));fail("Interrupted compile accepted");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
            JSONObject metrics=new JSONObject().put("plugin_version",11).put("native_device_aapt2_compile_link_ms",nativeMs).put("native_resource_apk_bytes",apk.length()).put("external_dex_engine",true).put("strict_pixel_comparisons",6).put("profiles",3).put("rejected_source_cases",bad).put("interrupted_compile_rejected",true).put("host_resources_unchanged",true).put("archive_installed",false).put("project_code_loaded",false);Files.write(new File(app.getCacheDir(),"ide-system-layout-engine-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{Files.deleteIfExists(download.toPath());delete(task);}
    }
    private static void reject(LayoutArchivePlugin engine,File task,Map<String,String> files)throws Exception{try{engine.compile(task,files,new File("/missing-aapt"),new File("/missing-platform"),Collections.emptyMap());fail("Unsafe source accepted");}catch(IOException expected){assertFalse(expected.getMessage(),expected.getMessage().contains("Prepare native"));}}
    public static Map<String,String> fixture(Context test)throws Exception{JSONObject json;try(InputStream in=test.getAssets().open("resource-inflater-files.json")){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))!=-1)b.write(bytes,0,n);json=new JSONObject(b.toString("UTF-8"));}Map<String,String> files=new TreeMap<>();for(Iterator<String> i=json.keys();i.hasNext();){String key=i.next();files.put(key,json.getString(key));}return files;}
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY));v.layout(0,0,240,200);}
    private static int[] pixels(View v){Bitmap b=Bitmap.createBitmap(240,200,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));int[] p=new int[48000];b.getPixels(p,0,240,0,0,240,200);b.recycle();return p;}
    private static void delete(File f){if(f.isDirectory())for(File c:Optional.ofNullable(f.listFiles()).orElse(new File[0]))delete(c);f.delete();}
}
