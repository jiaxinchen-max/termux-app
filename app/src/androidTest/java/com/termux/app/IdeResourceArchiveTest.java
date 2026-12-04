package com.termux.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Process;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Feasibility only. Never installs the archive or invokes project bytecode. */
@RunWith(AndroidJUnit4.class)
public final class IdeResourceArchiveTest {
    private static final String PACKAGE="test.designer.resourcearchive";

    @Test(timeout=60000) public void uninstalledArchiveUsesPlatformInflaterAndIsolatedTheme() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();
        File apk=new File(app.getCacheDir(),"ide-resource-inflater.apk");
        String appName=app.getString(com.termux.R.string.application_name);Configuration original=new Configuration(app.getResources().getConfiguration());
        try(InputStream input=test.getAssets().open("resource-inflater.apk")){Files.copy(input,apk.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        try {
            try(ZipFile zip=new ZipFile(apk)){assertNull(zip.getEntry("classes.dex"));assertNotNull(zip.getEntry("resources.arsc"));}
            PackageInfo info=app.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(),0);assertNotNull(info);assertEquals(PACKAGE,info.packageName);assertEquals(0,info.applicationInfo.flags&ApplicationInfo.FLAG_HAS_CODE);
            ApplicationInfo application=info.applicationInfo;application.sourceDir=apk.getAbsolutePath();application.publicSourceDir=apk.getAbsolutePath();application.uid=Process.myUid();
            Resources archive=app.getPackageManager().getResourcesForApplication(application);assertEquals(0,archive.getIdentifier("application_name","string",app.getPackageName()));
            try{View.class.getClassLoader().loadClass("com.termux.ui.activity.IdeActivity");fail("Boot loader must not resolve host classes");}catch(ClassNotFoundException expected){}
            AtomicReference<Throwable> failure=new AtomicReference<>();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                for(boolean land:new boolean[]{false,true,false}){
                    Configuration profile=new Configuration(original);profile.orientation=land?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT;profile.screenWidthDp=land?640:360;profile.screenHeightDp=land?360:640;
                    Resources isolated=new Resources(archive.getAssets(),app.getResources().getDisplayMetrics(),profile);
                    Context actualContext=new ArchiveContext(app,application,isolated);
                    int theme=isolated.getIdentifier("ArchiveTheme","style",PACKAGE);assertNotEquals(0,theme);actualContext.setTheme(theme);
                    Context expectedContext=new ContextThemeWrapper(test.createConfigurationContext(profile),test.getResources().getIdentifier("ArchiveTheme","style",test.getPackageName()));
                    ViewGroup actual=(ViewGroup)LayoutInflater.from(actualContext).inflate(isolated.getIdentifier("ra_main","layout",PACKAGE),null);
                    ViewGroup expected=(ViewGroup)LayoutInflater.from(expectedContext).inflate(test.getResources().getIdentifier("ra_main","layout",test.getPackageName()),null);
                    assertEquals(3,actual.getChildCount());assertEquals(land?"archive-landscape":"archive-portrait",((TextView)actual.getChildAt(0)).getText().toString());
                    assertEquals(0xff118855,((TextView)actual.getChildAt(2)).getCurrentTextColor());
                    for(boolean enabled:new boolean[]{true,false}){
                        actual.getChildAt(0).setEnabled(enabled);expected.getChildAt(0).setEnabled(enabled);
                        measure(actual);measure(expected);assertEquals(enabled?0xff1255aa:0xffbb2211,((TextView)actual.getChildAt(0)).getCurrentTextColor());
                        assertArrayEquals("native pixels land="+land+" enabled="+enabled,pixels(expected),pixels(actual));
                    }
                    assertEquals(appName,app.getString(com.termux.R.string.application_name));assertEquals(original,app.getResources().getConfiguration());
                }
            }catch(Throwable error){failure.set(error);}});
            if(failure.get()!=null)throw new AssertionError(failure.get());
            JSONObject metrics=new JSONObject().put("api",android.os.Build.VERSION.SDK_INT).put("archive_package",PACKAGE).put("uninstalled",true).put("no_dex",true).put("public_apis_only",true).put("host_resources_theme_unchanged",true).put("boot_classloader_only",true).put("profiles_including_return_to_portrait",3).put("strict_pixel_comparisons",6).put("native_features","include, style, app theme, qualified string, state color, ring, radial/sweep gradient").put("production_renderer_changed",false);
            Files.write(new File(app.getCacheDir(),"ide-resource-inflater-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{assertTrue(!apk.exists()||apk.delete());}
    }

    /** Each archive gets a fresh theme and resource configuration; host 0x7f IDs never enter it. */
    private static final class ArchiveContext extends ContextWrapper {
        private final ApplicationInfo info;private final Resources resources;private final Resources.Theme theme;private LayoutInflater inflater;
        ArchiveContext(Context base,ApplicationInfo info,Resources resources){super(base);this.info=info;this.resources=resources;theme=resources.newTheme();}
        @Override public Resources getResources(){return resources;}
        @Override public AssetManager getAssets(){return resources.getAssets();}
        @Override public Resources.Theme getTheme(){return theme;}
        @Override public void setTheme(int id){theme.applyStyle(id,true);}
        @Override public String getPackageName(){return PACKAGE;}
        @Override public ApplicationInfo getApplicationInfo(){return info;}
        @Override public ClassLoader getClassLoader(){return View.class.getClassLoader();}
        @Override public Object getSystemService(String name){if(LAYOUT_INFLATER_SERVICE.equals(name)){if(inflater==null)inflater=LayoutInflater.from(getBaseContext()).cloneInContext(this);return inflater;}return super.getSystemService(name);}
    }
    private static void measure(View v){v.measure(View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY));v.layout(0,0,240,200);}
    private static int[] pixels(View v){Bitmap b=Bitmap.createBitmap(240,200,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));int[] p=new int[48000];b.getPixels(p,0,240,0,0,240,200);b.recycle();return p;}
}
