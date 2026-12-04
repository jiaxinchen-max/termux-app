package com.termux.ui.ide;

import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.res.*;
import android.util.Xml;
import android.view.ContextThemeWrapper;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** SDK feasibility probe only; this does not add a production package loader. */
@RunWith(AndroidJUnit4.class)
public class IdeNativePackageProbeTest {
 @Test(timeout=30000) public void publicSplitResourcesCanResolveRealIndependentSourceAndAarPackages()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"ide-native-package-probe");File main=new File(root,"main.apk"),source=new File(root,"source.apk"),external=new File(root,"external.apk");
  for(File file:new File[]{main,source,external}){assertTrue(file.isFile());try(ZipFile zip=new ZipFile(file)){assertNotNull(zip.getEntry("resources.arsc"));assertFalse(zip.stream().anyMatch(e->e.getName().endsWith(".dex")));}}
  ApplicationInfo info=new ApplicationInfo();info.packageName="app.code";info.sourceDir=main.getPath();info.publicSourceDir=main.getPath();info.splitSourceDirs=new String[]{source.getPath(),external.getPath()};info.splitPublicSourceDirs=info.splitSourceDirs.clone();info.uid=android.os.Process.myUid();info.enabled=true;info.minSdkVersion=26;info.targetSdkVersion=34;info.dataDir=app.getApplicationInfo().dataDir;
  Resources res=app.getPackageManager().getResourcesForApplication(info,new Configuration(app.getResources().getConfiguration()));int a=res.getIdentifier("title","string","app.code"),s=res.getIdentifier("title","string","source.code"),e=res.getIdentifier("title","string","external.code");assertEquals(0x7f,a>>>24);assertEquals(0x7d,s>>>24);assertEquals(0x7e,e>>>24);assertEquals("APP",res.getString(a));assertEquals("SOURCE",res.getString(s));assertEquals("EXTERNAL",res.getString(e));assertEquals(0,res.getIdentifier("title","string","unknown.code"));
  AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try(XmlResourceParser parser=res.getLayout(res.getIdentifier("main","layout","app.code"))){while(parser.next()!=org.xmlpull.v1.XmlPullParser.START_TAG){}Context base=new ContextWrapper(app){@Override public Resources getResources(){return res;}@Override public AssetManager getAssets(){return res.getAssets();}};Context theme=new ContextThemeWrapper(base,android.R.style.Theme_Material_Light_NoActionBar);TextView view=new TextView(theme,Xml.asAttributeSet(parser));assertEquals("SOURCE",view.getText().toString());assertEquals(0xffcc00dd,view.getCurrentTextColor());}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
  IdeManifestSourcesUiTest.cache(app,"ide-native-package-probe.json",new JSONObject().put("status","sdk-runtime-probe-passed-not-delivered").put("public_package_manager_split_resource_loading",true).put("separate_package_ids_and_same_name_values",true).put("platform_textview_resolves_cross_package_binary_attributes",true).put("no_resource_apk_installed",true).put("private_snapshot_ids_not_application_R",true).toString(2));
 }
}
