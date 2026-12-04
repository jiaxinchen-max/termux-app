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
public class IdeJavaConstructorTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test(timeout=60000) public void nativeConstructorUsesRequiredDraftFieldsAndResolvedSuperclassThrows()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),work=new File(root,"Work.java");
        String disk="class Demo {}",text="class Base<E extends Exception>{protected Base()throws E{}} class Demo extends Base<java.io.IOException>{private final Work<String> value;private int id;private int ignored;}";Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));
        JSONObject params=new JSONObject().put("module",new JSONObject().put("type","Java").put("sourceVersion","17")
            .put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray()))
            .put("file",file.getCanonicalPath()).put("text",text).put("offset",text.indexOf("class Demo")).put("version",5).put("projectIdentity","actual-model")
            .put("tabWidth",2).put("softTabs",true).put("documents",new JSONArray().put(new JSONObject().put("file",work.getCanonicalPath()).put("text","interface Work<T>{}")));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar")).redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object value)throws IOException{throw new IOException(method);}public void notification(String method,Object value){}
        })) {
            assertEquals("fields-v1",((JSONObject)rpc.call("language/metadata",null,10)).getString("constructors"));
            JSONObject query=(JSONObject)rpc.call("language/constructor-fields",params,30);assertEquals(text,query.getString("formatted"));assertEquals(3,query.getJSONArray("fields").length());
            assertTrue(query.getJSONArray("fields").getJSONObject(0).getBoolean("required"));
            params.put("selectedFields",new JSONArray().put("value").put("id"));JSONObject generated=(JSONObject)rpc.call("language/generate-constructor",params,30);
            assertEquals(5,generated.getInt("version"));assertEquals("actual-model",generated.getString("projectIdentity"));assertEquals(file.getCanonicalPath(),generated.getString("file"));
            assertEquals(1,generated.getJSONArray("generatedMethods").length());assertTrue(generated.getString("formatted").contains("public Demo(Work<java.lang.String> value, int id) throws java.io.IOException"));
            assertFalse(generated.getString("formatted").contains("getIgnored"));assertFalse(generated.getString("formatted").contains("setId"));
            params.put("text",generated.getString("formatted"));assertEquals(0,((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics").length());
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertFalse(work.exists());
    }
}
