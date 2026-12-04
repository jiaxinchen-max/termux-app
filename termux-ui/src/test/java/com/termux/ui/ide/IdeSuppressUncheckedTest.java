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
public class IdeSuppressUncheckedTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test(timeout=60000) public void realCompilerWarningMergeUsesAllDraftsAndPreservesIdentityAndDisk()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),helper=new File(root,"Helper.java");
        String disk="class Demo {}",text="/*😀*/\r\nclass Demo { @SuppressWarnings(\"deprecation\") void work() { Helper.raw().add(1); } }\r\n";
        Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));
        JSONObject params=new JSONObject().put("module",new JSONObject().put("type","Java").put("sourceVersion","17")
            .put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray()))
            .put("file",file.getCanonicalPath()).put("text",text).put("offset",0).put("version",8).put("projectIdentity","actual-model")
            .put("documents",new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath())
                .put("text","class Helper { static java.util.List raw(){return null;} }")));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar"))
            .redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object value)throws IOException{throw new IOException(method);}public void notification(String method,Object value){}
        })) {
            assertEquals("suppress-unchecked-v1",((JSONObject)rpc.call("language/metadata",null,10)).getString("warningFix"));
            JSONArray problems=((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics");
            assertEquals(1,problems.length());JSONObject problem=problems.getJSONObject(0);
            params.put("diagnostic",IdeUncheckedFix.forDiagnostic(problem,file,text));
            JSONObject result=(JSONObject)rpc.call("language/suppress-unchecked",params,30);
            assertEquals(8,result.getInt("version"));assertEquals("actual-model",result.getString("projectIdentity"));assertEquals(file.getCanonicalPath(),result.getString("file"));
            String after=result.getString("formatted");assertEquals(text.replace("@SuppressWarnings(\"deprecation\")","@SuppressWarnings({\"deprecation\", \"unchecked\"})"),after);
            params.put("text",after);assertEquals(0,((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics").length());
            try{rpc.call("language/suppress-unchecked",params,30);fail("Old diagnostic must be rejected");}catch(IOException expected){}
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertFalse(helper.exists());
    }
    @Test public void warningEntryRejectsOtherCodesFilesSeverityAndInvalidRanges()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo {}";
        JSONObject problem=new JSONObject().put("file",file.getCanonicalPath()).put("start",2).put("end",4)
            .put("code","compiler.warn.unchecked.call.mbr.of.raw.type").put("message","actual diagnostic").put("severity","MANDATORY_WARNING");
        assertNotNull(IdeUncheckedFix.forDiagnostic(problem,file,text));
        for(int variation=0;variation<5;variation++) {
            JSONObject other=new JSONObject(problem.toString());
            if(variation==0)other.put("file",file.getParent()+"/Other.java");
            if(variation==1)other.put("code","compiler.err.other");
            if(variation==2)other.put("severity","ERROR");
            if(variation==3)other.put("start",-1);
            if(variation==4)other.put("end",text.length()+1);
            assertNull(IdeUncheckedFix.forDiagnostic(other,file,text));
        }
        JSONObject copy=IdeUncheckedFix.forDiagnostic(problem,file,text);problem.put("message","changed");assertEquals("actual diagnostic",copy.getString("message"));
    }
}
