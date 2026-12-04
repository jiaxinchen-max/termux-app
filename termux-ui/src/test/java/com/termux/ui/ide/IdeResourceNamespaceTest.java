package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE)
public class IdeResourceNamespaceTest {
 @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
 private JSONObject model(File project,File res,String namespace)throws Exception{return new JSONObject().put("configurationFingerprint","fixed").put("syncedAt",4).put("modules",new JSONArray().put(new JSONObject().put("type","Android").put("variant","freeDebug").put("metadata",new JSONObject().put("projectPath",":app").put("projectDir",project.getPath()).put("namespace",namespace).put("applicationId","different.install.debug")).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("resDirectories",new JSONArray().put(res.getPath()))))));}
 @Test public void selectedNamespaceComesFromOriginalMetadataNotApplicationId()throws Exception{File project=temp.newFolder(),res=new File(project,"res"),layout=new File(res,"layout/main.xml");layout.getParentFile().mkdirs();Files.write(layout.toPath(),"<View/>".getBytes());JSONObject input=model(project,res,"test.real.resources");assertEquals("test.real.resources",new IdeModuleContexts(input).forResourceFile(layout).namespace);assertEquals("test.real.resources",IdeLayoutSourceSets.fromModel(project,layout,input).namespace);assertEquals("test.real.resources",new IdeModuleContexts(input).toJson().getJSONObject(0).getString("namespace"));}
 @Test public void oldMissingNamespaceRemainsUnnamedAndReservedMetadataIsRejected()throws Exception{File project=temp.newFolder(),res=new File(project,"res"),layout=new File(res,"layout/main.xml");layout.getParentFile().mkdirs();Files.write(layout.toPath(),"<View/>".getBytes());JSONObject old=model(project,res,"unused");old.getJSONArray("modules").getJSONObject(0).getJSONObject("metadata").remove("namespace");assertEquals("",new IdeModuleContexts(old).forResourceFile(layout).namespace);assertEquals("",IdeLayoutSourceSets.fromModel(project,layout,old).namespace);for(String bad:new String[]{"android","bad/package","bad..name"})try{new IdeModuleContexts(model(project,res,bad));fail(bad);}catch(IOException expected){assertTrue(expected.getMessage().contains("namespace"));}}
}
