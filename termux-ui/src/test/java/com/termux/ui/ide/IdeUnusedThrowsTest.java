package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeUnusedThrowsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test(timeout=60000) public void realOptionalHintsAndRemovalUseAllDraftsAndPreserveIdentityAndDisk()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),helper=new File(root,"Helper.java");
        String disk="class Demo {}",text="/*😀*/\r\nclass Demo { void used() throws java.io.IOException { Helper.work(); } void unused() throws java.sql.SQLException /* keep */ {} }\r\n";
        Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));
        JSONObject params=new JSONObject().put("module",new JSONObject().put("type","Java").put("sourceVersion","17")
            .put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray()))
            .put("file",file.getCanonicalPath()).put("text",text).put("offset",0).put("version",8).put("projectIdentity","actual-model")
            .put("documents",new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath())
                .put("text","class Helper { static void work() throws java.io.FileNotFoundException {throw new java.io.FileNotFoundException();} }")));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar"))
            .redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object value)throws IOException{throw new IOException(method);}public void notification(String method,Object value){}
        })) {
            assertEquals("checked-v1",((JSONObject)rpc.call("language/metadata",null,10)).getString("unusedThrows"));
            assertEquals(0,((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics").length());
            params.put("includeUnusedThrows",true);
            JSONArray problems=((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics");
            assertEquals(1,problems.length());JSONObject problem=problems.getJSONObject(0);
            params.put("diagnostic",IdeUnusedThrowsFix.forDiagnostic(problem,file,text));
            JSONObject result=(JSONObject)rpc.call("language/remove-unused-throws",params,30);
            assertEquals(8,result.getInt("version"));assertEquals("actual-model",result.getString("projectIdentity"));assertEquals(file.getCanonicalPath(),result.getString("file"));
            String after=result.getString("formatted");assertTrue(after.contains("used() throws java.io.IOException"));assertFalse(after.contains("java.sql.SQLException"));assertTrue(after.contains("/* keep */"));
            params.put("text",after);assertEquals(0,((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics").length());
            try{rpc.call("language/remove-unused-throws",params,30);fail("Old diagnostic must be rejected");}catch(IOException expected){}
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertFalse(helper.exists());
    }
    @Test public void infoEntryAndSeverityMappingRejectOtherCodesFilesAndRanges()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo {}";
        JSONObject problem=new JSONObject().put("file",file.getCanonicalPath()).put("start",2).put("end",4)
            .put("code","ide.java.unused.throws").put("message","actual diagnostic").put("severity","INFO");
        assertNotNull(IdeUnusedThrowsFix.forDiagnostic(problem,file,text));
        java.util.List<io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion> regions=new java.util.ArrayList<>();
        new IdeDiagnosticRegions(new JSONArray().put(problem),file.getCanonicalPath(),text.length()).regions.queryInRegion(regions,0,text.length());
        assertEquals(1,regions.size());assertEquals(io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion.SEVERITY_TYPO,regions.get(0).severity);

        for(int variation=0;variation<5;variation++) {
            JSONObject other=new JSONObject(problem.toString());
            if(variation==0)other.put("file",file.getParent()+"/Other.java");
            if(variation==1)other.put("code","compiler.err.other");
            if(variation==2)other.put("severity","ERROR");
            if(variation==3)other.put("start",-1);
            if(variation==4)other.put("end",text.length()+1);
            assertNull(IdeUnusedThrowsFix.forDiagnostic(other,file,text));
        }
        JSONObject copy=IdeUnusedThrowsFix.forDiagnostic(problem,file,text);problem.put("message","changed");assertEquals("actual diagnostic",copy.getString("message"));
    }
}
