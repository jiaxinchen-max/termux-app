package com.termux.ui.ide;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** SDK engine preflight only. The separate integration case supplies actual JVM/AGP output. */
@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=29)
public final class IdeBinaryResourcePluginDeviceTest {
    @Test(timeout=120000) public void platformImagesAndStaticInputChecksBeforeRealProjectSync()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();IdeToolingRuntime.Pin pin;try(InputStream in=test.getAssets().open("component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}assertEquals(12,pin.version);
        File archive=new File(app.getFilesDir(),"ide-components/downloads/ide-designer-drawables-12.archive"),project=new File(app.getCacheDir(),"binary-sdk-preflight-"+UUID.randomUUID());assertFalse(archive.exists());assertTrue(archive.getParentFile().isDirectory()||archive.getParentFile().mkdirs());try(InputStream in=test.getAssets().open("designer-drawables.jar")){Files.copy(in,archive.toPath());}assertTrue(project.mkdir());
        try{
            copy(test,"layout-source-sets/project",new File(project,"app/src"),null);JSONObject expected=new JSONObject();copy(test,"layout-source-sets/expected/res",null,expected);
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,pin,DownloadControl.CONTINUE,(a,b)->{},u->{throw new IOException("Candidate SDK preflight is offline");});String xml=new String(Files.readAllBytes(new File(project,"app/src/main/res/layout/ss_main.xml").toPath()),StandardCharsets.UTF_8);
            JSONObject result=IdeBinarySourceSetDeviceChecks.verify(app,test,project,plugin,expected,xml).put("scope","SDK engine with preselected fixture inputs; no Gradle model or JVM merge");Files.write(new File(app.getCacheDir(),"ide-binary-sdk-preflight-metrics.json").toPath(),result.toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{Files.deleteIfExists(archive.toPath());delete(project);}
    }
    private static void copy(Context test,String path,File destination,JSONObject files)throws Exception{String[] children=test.getAssets().list(path);if(children.length>0){if(destination!=null)assertTrue(destination.isDirectory()||destination.mkdirs());for(String child:children)copy(test,path+"/"+child,destination==null?null:new File(destination,child),files);}else{byte[] raw;try(InputStream in=test.getAssets().open(path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);raw=out.toByteArray();}if(destination!=null)Files.write(destination.toPath(),raw);if(files!=null){String name=path.substring("layout-source-sets/expected/res/".length());files.put(name,name.endsWith(".xml")?new String(raw,StandardCharsets.UTF_8):new JSONObject().put("base64",Base64.getEncoder().encodeToString(raw)));}}}
    private static void delete(File file){if(file.isDirectory())for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);file.delete();}
}
