package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.LocaleList;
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
public class IdeResourceQualifierDeviceTest {
    private static byte[] read(InputStream in)throws Exception{try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[32768];int n;while((n=input.read(b))>=0)out.write(b,0,n);return out.toByteArray();}}
    private static void assets(Context test,String path,File target)throws Exception{
        String[] children=test.getAssets().list(path);if(children.length>0){assertTrue(target.isDirectory()||target.mkdirs());for(String child:children)assets(test,path+"/"+child,new File(target,child));}
        else {assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),read(test.getAssets().open(path)));}
    }
    @Test(timeout=120000) public void originalAaptMatcherQualifiedSnapshotsAndNativeResourcesAcrossProfiles()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(8,pin.version);
        File cache=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-8.archive");assertFalse(cache.exists());assertTrue(cache.getParentFile().isDirectory()||cache.getParentFile().mkdirs());Files.write(cache.toPath(),read(test.getAssets().open("designer-drawables.jar")));
        File project=new File(app.getCacheDir(),"qualified-probe-"+UUID.randomUUID());assertTrue(project.mkdir());assets(test,"layout-qualified/res",new File(project,"res"));File layout=new File(project,"res/layout/qualifier_main.xml");String xml=new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8);
        try{
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},url->{throw new IOException("Candidate test is offline");});assertNotNull(plugin.resources());assertTrue(plugin.resources().getClass().getClassLoader() instanceof dalvik.system.DexClassLoader);
            Configuration base=IdeLayoutConfigurations.profile(app);base.setLocales(new LocaleList(Locale.US));List<Configuration> profiles=new ArrayList<>();profiles.add(new Configuration(base));Configuration zh=new Configuration(base);zh.setLocales(new LocaleList(Locale.CHINA));profiles.add(zh);Configuration land=new Configuration(base);land.orientation=Configuration.ORIENTATION_LANDSCAPE;land.screenWidthDp=640;land.screenHeightDp=360;profiles.add(land);Configuration night=new Configuration(base);night.uiMode=Configuration.UI_MODE_TYPE_NORMAL|Configuration.UI_MODE_NIGHT_YES;profiles.add(night);Configuration tablet=new Configuration(base);tablet.screenWidthDp=800;tablet.screenHeightDp=1280;tablet.smallestScreenWidthDp=600;tablet.densityDpi=160;profiles.add(tablet);Configuration ar=new Configuration(base);ar.setLocales(new LocaleList(new Locale("ar","EG")));profiles.add(ar);Configuration hant=new Configuration(base);hant.setLocales(new LocaleList(new Locale.Builder().setLanguage("zh").setScript("Hant").setRegion("TW").build()));profiles.add(hant);Configuration hk=new Configuration(base);hk.setLocales(new LocaleList(new Locale.Builder().setLanguage("zh").setScript("Hant").setRegion("HK").build()));profiles.add(hk);
            List<IdeLayoutResources> snapshots=new ArrayList<>();for(Configuration profile:profiles){IdeLayoutResources snapshot=IdeLayoutResources.read(project,layout,plugin.resources(),profile);assertFalse(snapshot.requiresResourcePlugin);assertTrue(snapshot.warnings.toString(),snapshot.warnings.isEmpty());snapshots.add(snapshot);}
            ResourcePlugin.Selection rejected=plugin.resources().order(base,new String[]{"","night","land","unknown_qualifier","v999999999999","../escape"});assertArrayEquals(new int[]{0},rejected.order);assertArrayEquals(new int[]{3,4,5},rejected.invalid);
            AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                for(int i=0;i<profiles.size();i++){
                    Configuration profile=profiles.get(i);Context configured=test.createConfigurationContext(profile);android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(test.getApplicationInfo());info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;Context rtl=new ContextWrapper(configured){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}};Context themed=new ContextThemeWrapper(rtl,android.R.style.Theme_Material_Light_NoActionBar);IdeLayoutResources snapshot=snapshots.get(i);
                    for(String name:new String[]{"qualifier_title","qualifier_density","qualifier_api"})assertEquals("profile "+i+" "+name,themed.getString(id(test,"string",name)),snapshot.values.get("@string/"+name));assertEquals("profile "+i+" color",themed.getColor(id(test,"color","qualifier_fill")),Color.parseColor(snapshot.values.get("@color/qualifier_fill")));
                    IdeLayoutPreview preview=new IdeLayoutPreview(themed,snapshot,"",plugin,p->{},(p,v)->{},(p,n)->{});ViewGroup actual=(ViewGroup)preview.render(new IdeLayoutDocument(xml)),expected=(ViewGroup)LayoutInflater.from(themed).inflate(id(test,"layout","qualifier_main"),null);actual.setForeground(null);measure(actual);measure(expected);assertTrue("profile "+i+preview.warnings,preview.warnings.isEmpty());assertEquals(5,actual.getChildCount());
                    for(int child=0;child<5;child++){View e=expected.getChildAt(child),a=actual.getChildAt(child);assertEquals("profile "+i+" geometry "+child,Arrays.asList(e.getLeft(),e.getTop(),e.getRight(),e.getBottom()),Arrays.asList(a.getLeft(),a.getTop(),a.getRight(),a.getBottom()));if(e instanceof TextView){assertEquals(((TextView)e).getText().toString(),((TextView)a).getText().toString());assertEquals(((TextView)e).getCurrentTextColor(),((TextView)a).getCurrentTextColor());}e.jumpDrawablesToCurrentState();a.jumpDrawablesToCurrentState();assertArrayEquals("profile "+i+" pixels "+child,pixels(e),pixels(a));}
                }
            }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
            assertEquals(xml,new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8));Files.write(new File(app.getCacheDir(),"ide-resource-qualifier-metrics.json").toPath(),"{\"profiles\":8,\"native_pixel_widgets_per_profile\":5,\"native_strings_colors_styles_include_drawable\":true,\"original_aapt_match_and_better_than\":true,\"invalid_qualifiers\":3,\"source_unchanged\":true,\"no_gradle_sync\":true}".getBytes(StandardCharsets.UTF_8));
        }finally{if(cache.exists())assertTrue(cache.delete());delete(project);}
    }
    private static int id(Context context,String type,String name){int value=context.getResources().getIdentifier(name,type,context.getPackageName());assertNotEquals(0,value);return value;}
    private static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));view.layout(0,0,300,300);}
    private static int[] pixels(View view){Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));int[] result=new int[image.getWidth()*image.getHeight()];image.getPixels(result,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());image.recycle();return result;}
    private static void delete(File file){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);assertTrue(file.delete());}
}
