package com.termux.ui.ide;
import android.content.Context;
import android.view.View;
import android.webkit.WebView;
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
/** SDK-only feasibility probe before connecting the remaining original WebView adapter. */
@RunWith(AndroidJUnit4.class)
@androidx.test.filters.SdkSuppress(minSdkVersion=31)
public class IdeWebViewContextProbeTest {
 @Test(timeout=120000) public void ordinaryApplicationContextCanConstructBlankSdkWebView()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{WebView web=null;try{web=new WebView(app);web.getSettings().setBlockNetworkLoads(true);web.getSettings().setJavaScriptEnabled(false);assertNull(web.getUrl());}catch(Throwable error){failure.set(error);}finally{if(web!=null)web.destroy();}});if(failure.get()!=null)throw new AssertionError(failure.get());
 }
 @Test(timeout=120000) public void configuredResourcesWithoutArchivePackageParserCanConstructWebView()throws Exception{configured(true);}
 @Test(timeout=120000) public void legacyResourcesWithoutArchivePackageParserCanConstructWebView()throws Exception{configured(false);}
 private void configured(boolean publicApi)throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File work=new File(app.getCacheDir(),"web-context-probe-"+UUID.randomUUID());assertTrue(work.mkdir());
  try{IdeToolchain tools=new IdeToolchain(app);Map<String,String> files=Collections.singletonMap("layout/"+LayoutArchivePlugin.ROOT+".xml","<FrameLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='160dp' android:layout_height='120dp'/>");File archive=plugin.layouts().compile(work,files,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));AtomicReference<Throwable> failure=new AtomicReference<>();AtomicReference<String> result=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{WebView web=null;try{android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo();info.packageName=LayoutArchivePlugin.PACKAGE;info.targetSdkVersion=34;info.minSdkVersion=26;info.enabled=true;info.dataDir=app.getApplicationInfo().dataDir;info.sourceDir=archive.getPath();info.publicSourceDir=archive.getPath();info.uid=android.os.Process.myUid();android.content.res.Resources resources=publicApi?app.getPackageManager().getResourcesForApplication(info,IdeLayoutConfigurations.profile(app)):new android.content.res.Resources(app.getPackageManager().getResourcesForApplication(info).getAssets(),app.getResources().getDisplayMetrics(),IdeLayoutConfigurations.profile(app));assertEquals(LayoutArchivePlugin.PACKAGE,resources.getResourcePackageName(resources.getIdentifier(LayoutArchivePlugin.ROOT,"layout",LayoutArchivePlugin.PACKAGE)));android.content.res.Resources.Theme theme=resources.newTheme();theme.applyStyle(android.R.style.Theme_Material_Light_NoActionBar,true);Context context=new android.content.ContextWrapper(app){@Override public android.content.res.Resources getResources(){return resources;}@Override public android.content.res.AssetManager getAssets(){return resources.getAssets();}@Override public android.content.res.Resources.Theme getTheme(){return theme;}@Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}@Override public String getPackageName(){return LayoutArchivePlugin.PACKAGE;}@Override public ClassLoader getClassLoader(){return View.class.getClassLoader();}@Override public Context getApplicationContext(){return this;}@Override public boolean isRestricted(){return true;}};web=new WebView(context);web.getSettings().setBlockNetworkLoads(true);web.getSettings().setAllowContentAccess(false);web.getSettings().setAllowFileAccess(false);web.getSettings().setJavaScriptEnabled(false);assertNull(web.getUrl());result.set(new JSONObject().put("status","passed").put("resource_api",publicApi?"public-configured":"legacy-copy").put("package_archive_parser_called",false).put("archive_context_constructed_webview",true).put("url_is_null_no_page_requested",true).put("context_package",context.getPackageName()).put("no_cache_cookie_history_or_user_data_cleared",true).toString(2));}catch(Throwable error){failure.set(error);}finally{if(web!=null)web.destroy();}});if(failure.get()!=null)throw new AssertionError(failure.get());Files.write(new File(app.getCacheDir(),"ide-web-context-probe.json").toPath(),result.get().getBytes(StandardCharsets.UTF_8));}
  finally{delete(work);}
 }
 private static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
}
