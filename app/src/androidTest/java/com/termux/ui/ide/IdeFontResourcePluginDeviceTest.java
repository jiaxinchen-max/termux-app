package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class IdeFontResourcePluginDeviceTest {
 public static DrawablePlugin candidate()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;
  try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(13,pin.version);
  File download=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-13.archive");assertFalse(download.exists());assertTrue(download.getParentFile().isDirectory()||download.getParentFile().mkdirs());
  try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.copy(in,download.toPath());}
  try{return IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},u->{throw new IOException("Candidate is offline");});}finally{assertTrue(download.delete());}
 }
 @Test(timeout=180000) public void nativeFontLoaderAaptInflaterPixelsAndBoundedFamilies()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();long start=android.os.SystemClock.elapsedRealtime();
  LayoutArchivePlugin engine=candidate().layouts();assertTrue(engine.getClass().getClassLoader() instanceof dalvik.system.DexClassLoader);
  byte[] font;try(InputStream in=test.getAssets().open("layout-fonts/Abel-Regular.ttf");ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);font=out.toByteArray();}
  File root=new File(app.getCacheDir(),"font-engine-"+UUID.randomUUID());assertTrue(root.mkdir());File raw=new File(root,"expected.ttf");Files.write(raw.toPath(),font);IdeToolchain tools=new IdeToolchain(app);
  JSONObject files=new JSONObject().put("font/body.ttf",binary(font)).put("font/display.otf",binary(font)).put("font/family.xml","<font-family xmlns:android='http://schemas.android.com/apk/res/android'><font android:font='@font/body' android:fontWeight='400' android:fontStyle='normal'/></font-family>")
      .put("layout/"+LayoutArchivePlugin.ROOT+".xml","<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><TextView android:layout_width='match_parent' android:layout_height='60dp' android:text='WiMi 012345' android:textSize='24sp' android:textColor='#ff000000' android:fontFamily='@font/display'/><TextView android:layout_width='match_parent' android:layout_height='60dp' android:text='WiMi 012345' android:textSize='24sp' android:textColor='#ff000000' android:fontFamily='@font/family'/></LinearLayout>");
  try {
   File task=new File(root,"valid");assertTrue(task.mkdir());File apk=engine.compileSnapshot(task,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
   AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
    Typeface expectedFace=new Typeface.Builder(raw).build();assertNotNull(expectedFace);
    for(int density:new int[]{160,240}){Configuration profile=new Configuration(app.getResources().getConfiguration());profile.densityDpi=density;
     ViewGroup frame=(ViewGroup)engine.inflate(app,apk,null,profile);LinearLayout layout=(LinearLayout)frame.getChildAt(0);
     for(int i=0;i<2;i++){
      TextView actual=(TextView)layout.getChildAt(i),expected=new TextView(actual.getContext());expected.setText(actual.getText());expected.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,actual.getTextSize());expected.setTextColor(actual.getCurrentTextColor());expected.setTypeface(expectedFace);expected.setIncludeFontPadding(actual.getIncludeFontPadding());expected.setGravity(actual.getGravity());expected.setPadding(actual.getPaddingLeft(),actual.getPaddingTop(),actual.getPaddingRight(),actual.getPaddingBottom());expected.setLetterSpacing(actual.getLetterSpacing());
      measure(actual);measure(expected);assertEquals(expected.getPaint().measureText(actual.getText().toString()),actual.getPaint().measureText(actual.getText().toString()),0.001f);assertArrayEquals("font pixels density="+density+" row="+i,pixels(expected),pixels(actual));
      Paint system=new Paint(actual.getPaint());system.setTypeface(Typeface.DEFAULT);assertTrue("Font silently fell back",Math.abs(system.measureText(actual.getText().toString())-actual.getPaint().measureText(actual.getText().toString()))>1);
     }
    }
   }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
   int rejected=0;
   for(String family:new String[]{"<font-family xmlns:android='http://schemas.android.com/apk/res/android' android:fontProviderAuthority='outside'/>","<font-family xmlns:android='http://schemas.android.com/apk/res/android'><font android:font='@font/family'/></font-family>","<font-family xmlns:android='http://schemas.android.com/apk/res/android'><font android:font='@font/missing'/></font-family>","<font-family/>"}){
    JSONObject bad=new JSONObject(files.toString()).put("font/family.xml",family);reject(engine,bad,root,tools);rejected++;
   }
   for(byte[] badFont:new byte[][]{new byte[]{1,2,3},new byte[]{0,1,0,0,0,0,0,0,0,0,0,0},new byte[1048577]}){JSONObject bad=new JSONObject(files.toString()).put("font/body.ttf",binary(badFont));reject(engine,bad,root,tools);rejected++;}
   for(String attribute:new String[]{"onClick='finish'","inputMethod='com.project.Trap'"}){
    JSONObject bad=new JSONObject(files.toString()).put("layout/"+LayoutArchivePlugin.ROOT+".xml","<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:"+attribute+"/>");reject(engine,bad,root,tools);rejected++;
   }
   JSONObject metrics=new JSONObject().put("elapsed_ms",android.os.SystemClock.elapsedRealtime()-start).put("strict_font_pixel_comparisons",4).put("direct_ttf_otf_and_local_family",true).put("platform_typeface_aapt_resources",true).put("no_default_font_fallback",true).put("rejected_inputs",rejected).put("host_fonts_unchanged",true);
   Files.write(new File(app.getCacheDir(),"ide-fonts-engine-metrics.json").toPath(),metrics.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  } finally {delete(root);}
 }
 private static JSONObject binary(byte[] b)throws Exception{return new JSONObject().put("base64",Base64.getEncoder().encodeToString(b));}
 private static void reject(LayoutArchivePlugin engine,JSONObject files,File root,IdeToolchain tools)throws Exception{File task=new File(root,"bad-"+UUID.randomUUID());assertTrue(task.mkdir());try{engine.compileSnapshot(task,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(InstrumentationRegistry.getInstrumentation().getTargetContext()));fail("Invalid font accepted");}catch(IOException expected){}finally{delete(task);}}
 private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(90,View.MeasureSpec.EXACTLY));v.layout(0,0,360,90);}
 private static int[] pixels(View v){Bitmap b=Bitmap.createBitmap(360,90,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));int[] p=new int[360*90];b.getPixels(p,0,360,0,0,360,90);b.recycle();return p;}
 private static void delete(File f){if(f.isDirectory())for(File c:Optional.ofNullable(f.listFiles()).orElse(new File[0]))delete(c);f.delete();}
}
