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

/** Focused native-generation and actual editor transaction checks; no unrelated IDE regression. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeJavaCodeGenerationTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test(timeout=60000) public void nativeGenerationUsesUnsavedInterfaceAndPreservesRequestIdentity()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),work=new File(root,"Work.java");
        String text="class Demo implements Work<String> {}\n";Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));
        JSONObject params=new JSONObject().put("module",new JSONObject().put("type","Java").put("sourceVersion","17")
            .put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray()))
            .put("file",file.getCanonicalPath()).put("text",text).put("offset",text.indexOf("Demo")).put("version",3).put("projectIdentity","actual-project")
            .put("tabWidth",2).put("softTabs",true).put("documents",new JSONArray().put(new JSONObject().put("file",work.getCanonicalPath()).put("text","public interface Work<T>{T get();}")));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar")).redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object value)throws IOException{throw new IOException(method);}public void notification(String method,Object value){}
        })) {
            assertEquals("abstract-methods-v1",((JSONObject)rpc.call("language/metadata",null,10)).getString("codeGeneration"));
            JSONObject generated=(JSONObject)rpc.call("language/implement-methods",params,30);assertEquals(3,generated.getInt("version"));assertEquals("actual-project",generated.getString("projectIdentity"));assertEquals(file.getCanonicalPath(),generated.getString("file"));
            assertEquals(1,generated.getJSONArray("generatedMethods").length());assertTrue(generated.getString("formatted").contains("java.lang.String get()"));
            params.put("text",generated.getString("formatted"));assertEquals(0,((JSONObject)rpc.call("language/diagnostics",params,30)).getJSONArray("diagnostics").length());
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals(text,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertFalse(work.exists());
    }
    @Test public void generatedInsertionPreservesBodySelectionAndIsOneUndoTransaction()throws Exception {
        String before="/* 😀 */\r\nclass Demo {\r\n  int field=7;\r\n}\r\n";
        String after=before.replace("}\r\n","\r\n  @java.lang.Override\r\n  public void run() {throw new java.lang.UnsupportedOperationException();}\r\n}\r\n");
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication());editor.setText(before);
        for(int i=0;i<300&&!editor.isEditable();i++){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();Thread.sleep(10);}
        assertTrue(editor.isEditable());int start=before.indexOf("field");editor.restoreSelection(start,start+5);
        IdeImportAction.Plan plan=IdeImportAction.plan(before,after);editor.applyImportAction(plan);
        assertEquals(after,editor.getText().toString());assertEquals(start,editor.getSelectionStart());assertEquals(start+5,editor.getCursor().getRight());
        assertFalse(plan.matches(editor.getText()));editor.undo();assertEquals(before,editor.getText().toString());editor.redo();assertEquals(after,editor.getText().toString());editor.release();
    }
}
