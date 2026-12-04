package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeJavaSelectionTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test(timeout=60000) public void nativeRpcExpandsDraftSelectionAndPreservesIdentity()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java");String disk="class Demo {}",text="class Demo { int n = 1 + 2; }";Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));int offset=text.indexOf("1");
        JSONObject params=new JSONObject().put("module",new JSONObject().put("type","Java").put("sourceVersion","17").put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray()))
            .put("file",file.getCanonicalPath()).put("text",text).put("offset",offset).put("selectionEnd",offset+1).put("version",7).put("projectIdentity","actual-model").put("documents",new JSONArray());
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar")).redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object value)throws IOException{throw new IOException(method);}public void notification(String method,Object value){}
        })) {
            assertEquals("ast-v1",((JSONObject)rpc.call("language/metadata",null,10)).getString("selectionExpansion"));
            JSONObject result=(JSONObject)rpc.call("language/expand-selection",params,30),range=result.getJSONObject("selection");
            assertEquals("1 + 2",text.substring(range.getInt("start"),range.getInt("end")));assertEquals(7,result.getInt("version"));assertEquals("actual-model",result.getString("projectIdentity"));assertEquals(file.getCanonicalPath(),result.getString("file"));
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
    }
}
