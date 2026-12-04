package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeJavaLanguageRpcTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test(timeout=60000) public void signatureSourceNamesAndDocumentationPreserveExistingProtocolFields() throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),helper=new File(root,"Helper.java");
        String text="class Demo {void run(){Helper.call(1,\"value\");}}",draft="class Helper {/** Tracks {@code names} safely. Other sentence. */ static void call(int count,String... names){}}";
        JSONObject module=new JSONObject().put("type","Java").put("sourceVersion","17").put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray());
        JSONObject params=new JSONObject().put("module",module).put("file",file.getCanonicalPath()).put("text",text).put("version",17).put("offset",text.indexOf("value")+2).put("projectIdentity","signature-docs-model")
            .put("documents",new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath()).put("text",draft)));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar")).redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){public Object request(String method,Object input)throws IOException{throw new IOException(method);}public void notification(String method,Object input){}})){
            JSONObject metadata=(JSONObject)rpc.call("language/metadata",null,10);assertEquals("attached-first-sentence-v1",metadata.getString("signatureDocumentation"));
            JSONObject result=(JSONObject)rpc.call("language/signature",params,30);assertEquals(17,result.getInt("version"));assertEquals("signature-docs-model",result.getString("projectIdentity"));
            JSONArray rows=result.getJSONArray("signatures");assertEquals(1,rows.length());JSONObject row=rows.getJSONObject(0);assertEquals("call(int,java.lang.String...)void",row.getString("label"));assertEquals("java.lang.String...",row.getJSONArray("parameters").getString(1));
            assertEquals("count",row.getJSONArray("parameterNames").getString(0));assertEquals("names",row.getJSONArray("parameterNames").getString(1));assertTrue(row.getString("documentation").contains("`names`"));assertFalse(row.getString("documentation").contains("Other"));assertEquals(1,row.getInt("activeParameter"));
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        }finally{child.destroyForcibly();}
    }
    @Test(timeout=60000) public void exactDiagnosticImportsKeepOneLetterSeparateFromCompletion() throws Exception {
        File root=temporary.newFolder(), source=new File(root,"Demo.java"), helper=new File(root,"C.java");
        String text="package app; class Demo { C value; }", peer="package lib; public class C{}";
        JSONObject module=new JSONObject().put("type","Java").put("sourceVersion","17")
            .put("sources",new JSONArray().put(root.getCanonicalPath())).put("classpaths",new JSONArray()).put("bootClasspaths",new JSONArray());
        JSONObject params=new JSONObject().put("module",module).put("file",source.getCanonicalPath()).put("text",text)
            .put("version",42).put("offset",text.indexOf("C value")+1).put("projectIdentity","exact-import-model")
            .put("documents",new JSONArray().put(new JSONObject().put("file",helper.getCanonicalPath()).put("text",peer)));
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar"))
            .redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
            public Object request(String method,Object input)throws IOException{throw new IOException(method);} public void notification(String method,Object input){}
        })) {
            JSONObject metadata=(JSONObject)rpc.call("language/metadata",null,10);assertEquals("exact-types-v1",metadata.getString("diagnosticImports"));
            JSONObject errors=(JSONObject)rpc.call("language/diagnostics",params,30);JSONArray problems=errors.getJSONArray("diagnostics");
            IdeImportFix fix=null;
            for(int i=0;i<problems.length();i++){IdeImportFix candidate=IdeImportFix.forDiagnostic(problems.getJSONObject(i),source,text);if(candidate!=null&&candidate.name.equals("C"))fix=candidate;}
            assertNotNull(fix);params.put("diagnostic",fix.diagnostic());
            JSONObject result=(JSONObject)rpc.call("language/add-import",params,30);assertEquals(42,result.getInt("version"));assertEquals("exact-import-model",result.getString("projectIdentity"));
            JSONArray choices=result.getJSONArray("completions");assertEquals(1,choices.length());assertEquals("lib.C",choices.getJSONObject(0).getJSONObject("importEdit").getString("name"));
            JSONArray ordinary=((JSONObject)rpc.call("language/complete",params,30)).getJSONArray("completions");
            for(int i=0;i<ordinary.length();i++)assertTrue(ordinary.getJSONObject(i).isNull("importEdit"));
            params.put("text",text.replace(" C value"," Object value"));
            try{rpc.call("language/add-import",params,30);fail("Stale diagnostic accepted");}catch(IOException expected){}
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
    }
    @Test(timeout = 60000) public void nativeCompilerProtocolAnalyzesDraftsAndShutsDownWithoutLeakingAProcess() throws Exception {
        File jar = new File(System.getProperty("ide.java.jar")), root = temporary.newFolder(), source = new File(root, "Demo.java");
        assertTrue(jar.isFile());
        Files.write(source.toPath(), "class Demo { int value = 1; }".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Process child = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-jar", jar.getPath())
            .redirectError(new File(root, "stderr.log")).start();
        try {
            IdeToolingRpc rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
                public Object request(String method, Object params) throws IOException { throw new IOException(method); }
                public void notification(String method, Object params) { }
            });
            try {
                JSONObject metadata = (JSONObject) rpc.call("language/metadata", null, 10);
                assertEquals("imports-v1", metadata.getString("completion"));
                assertEquals("google-v1", metadata.getString("importActions"));
                assertEquals("attachments-v1", metadata.getString("sourceNavigation"));
                assertEquals(1, metadata.getInt("protocol")); assertEquals("overloads-v1", metadata.getString("signatureHelp"));
                JSONObject module = new JSONObject().put("type", "Java").put("sourceVersion", "17")
                    .put("sources", new JSONArray().put(root.getCanonicalPath()))
                    .put("classpaths", new JSONArray()).put("bootClasspaths", new JSONArray());
                JSONObject params = new JSONObject().put("module", module).put("file", source.getCanonicalPath())
                    .put("text", "class Demo { int value = \"draft error\"; }").put("version", 7)
                    .put("offset", 0).put("documents", new JSONArray()).put("projectIdentity", "model-42");
                JSONObject result = (JSONObject) rpc.call("language/diagnostics", params, 30);
                assertEquals(7, result.getInt("version")); assertEquals("model-42", result.getString("projectIdentity"));
                assertEquals(source.getCanonicalPath(), result.getString("file"));
                assertTrue(result.getJSONArray("diagnostics").toString().contains("cannot be converted to int"));
                params.put("text", "class Demo { int value = 1; }").put("version", 8);
                JSONObject repaired = (JSONObject) rpc.call("language/diagnostics", params, 30);
                assertEquals(8, repaired.getInt("version")); assertEquals(0, repaired.getJSONArray("diagnostics").length());
                JSONObject formatted = (JSONObject) rpc.call("language/format", params, 20);
                assertTrue(formatted.getString("formatted"), formatted.getString("formatted").contains("\n  int value = 1;\n"));
                JSONObject importParams = new JSONObject().put("file", source.getCanonicalPath()).put("version", 20)
                    .put("projectIdentity", "no-model").put("text", "import java.util.Set;\nimport java.util.List;\nclass Demo {List<?> xs;}\n");
                JSONObject ordered = (JSONObject)rpc.call("language/sort-imports", importParams, 30);
                assertEquals(20, ordered.getInt("version")); assertEquals("no-model", ordered.getString("projectIdentity"));
                assertTrue(ordered.getString("formatted").contains("import java.util.List;\nimport java.util.Set;"));
                JSONObject removed = (JSONObject)rpc.call("language/remove-unused-imports", importParams, 30);
                assertFalse(removed.getString("formatted").contains("import java.util.Set;"));
                assertTrue(removed.getString("formatted").contains("import java.util.List;"));
                String overloaded = "class Demo {void call(int i){} void call(String s){} void run(){call(42);}}";
                params.put("text", overloaded).put("offset", overloaded.indexOf("42") + 1).put("version", 9);
                JSONObject help = (JSONObject)rpc.call("language/signature", params, 30);
                assertEquals(9, help.getInt("version")); assertEquals("model-42", help.getString("projectIdentity"));
                JSONArray signatures = help.getJSONArray("signatures"); assertEquals(2, signatures.length());
                assertEquals("call(int)void", signatures.getJSONObject(0).getString("label"));
                assertTrue(signatures.getJSONObject(0).getBoolean("active"));
                assertEquals(0, signatures.getJSONObject(0).getInt("activeParameter"));
                assertEquals("int", signatures.getJSONObject(0).getJSONArray("parameters").getString(0));
                String imported="package app; class Demo { Arr value; }";
                params.put("text",imported).put("offset",imported.indexOf("Arr")+3).put("version",10);
                JSONObject choices=(JSONObject)rpc.call("language/complete",params,30);
                boolean found=false;
                for(int i=0;i<choices.getJSONArray("completions").length();i++) {
                    JSONObject choice=choices.getJSONArray("completions").getJSONObject(i);
                    if(choice.getString("name").equals("ArrayList")) {
                        assertEquals("java.util.ArrayList",choice.getJSONObject("importEdit").getString("name"));found=true;
                    }
                }
                assertTrue("Unimported class must carry an import edit through the real RPC",found);
                String unresolved = "package app; class Demo { Imported value; }";
                String helperText = "package models; public class Imported{}";
                File helper = new File(root, "Imported.java");
                params.put("text", unresolved).put("version", 11).put("documents", new JSONArray()
                    .put(new JSONObject().put("file", helper.getCanonicalPath()).put("text", helperText)));
                JSONObject errors = (JSONObject)rpc.call("language/diagnostics", params, 30);
                IdeImportFix fix = null;
                for (int i = 0; i < errors.getJSONArray("diagnostics").length(); i++) {
                    IdeImportFix candidate = IdeImportFix.forDiagnostic(errors.getJSONArray("diagnostics").getJSONObject(i), source, unresolved);
                    if (candidate != null && candidate.name.equals("Imported")) fix = candidate;
                }
                assertNotNull("Real unresolved type diagnostic must provide an exact import target", fix);
                params.put("offset", fix.end);
                JSONObject imports = (JSONObject)rpc.call("language/complete", params, 30);
                IdeEditorSession session = new IdeEditorSession();
                session.documents.put(source.getPath(), new IdeEditorSession.Document(unresolved, unresolved));
                session.documents.put(helper.getPath(), new IdeEditorSession.Document(helperText, ""));
                IdeCompletionSnapshot receipt = new IdeCompletionSnapshot(root, source, session, fix.end, false);
                java.util.List<IdeCompletionSnapshot.Edit> fixes = fix.choices(receipt, imports);
                assertEquals(1, fixes.size()); assertEquals("models.Imported", fixes.get(0).detail);
                rpc.call("language/shutdown", null, 10);
                assertTrue(child.waitFor(5, TimeUnit.SECONDS)); assertEquals(0, child.exitValue());
            } finally { child.destroyForcibly(); rpc.close(); }
        } finally { child.destroyForcibly(); }
        assertTrue(new String(Files.readAllBytes(source.toPath())).contains("value = 1"));
    }
    @Test(timeout=60000) public void verifiedNativeJarNavigatesOnlyModuleAttachedBinarySources() throws Exception {
        File root=temporary.newFolder("source with spaces"), sourceRoot=new File(root,"src");assertTrue(sourceRoot.mkdir());
        File source=new File(sourceRoot,"Demo.java"), binary=new File(root,"api-1.0.jar"), attachment=new File(root,"api-1.0-sources.jar");
        File fixture=new File("../app/src/androidTest/assets/ide/dependency-navigation.zip");assertTrue(fixture.getCanonicalPath(),fixture.isFile());
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(fixture)) {
            for(File target:new File[]{binary,attachment})try(InputStream input=zip.getInputStream(zip.getEntry(target.getName()))) {Files.copy(input,target.toPath());}
        }
        String text="/* 😀 */ class Demo {int run(){return new fixture.Api<Integer>(1).pick(42);}}";
        Files.write(source.toPath(),"class Demo {}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        JSONObject item=new JSONObject().put("binary",binary.getCanonicalPath()).put("sources",attachment.getCanonicalPath());
        JSONObject module=new JSONObject().put("type","Java").put("sourceVersion","17").put("sources",new JSONArray().put(sourceRoot.getCanonicalPath()))
            .put("classpaths",new JSONArray().put(binary.getCanonicalPath())).put("bootClasspaths",new JSONArray()).put("sourceAttachments",new JSONArray().put(item));
        JSONObject params=new JSONObject().put("module",module).put("file",source.getCanonicalPath()).put("text",text).put("version",2)
            .put("offset",text.indexOf("pick")+1).put("documents",new JSONArray()).put("projectIdentity","attached-model");
        Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar")).redirectError(new File(root,"stderr.log")).start();
        try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){public Object request(String method,Object input)throws IOException{throw new IOException(method);}public void notification(String method,Object input){}})) {
            JSONObject result=(JSONObject)rpc.call("language/definition",params,30);assertEquals(2,result.getInt("version"));assertEquals("attached-model",result.getString("projectIdentity"));
            JSONArray values=result.getJSONArray("locations");assertEquals(1,values.length());JSONObject location=values.getJSONObject(0);
            IdeDependencySource dependency=new IdeDependencySource(location.getJSONObject("source"));assertEquals("fixture/Api.java",dependency.entry);assertEquals(attachment.getCanonicalPath(),dependency.archive);
            assertTrue(dependency.text.substring(location.getInt("start"),location.getInt("end")).startsWith("public int pick(int value)"));
            item.put("sources",new File(root,"missing.jar").getPath());assertEquals(0,((JSONObject)rpc.call("language/definition",params,30)).getJSONArray("locations").length());
            item.put("sources",attachment.getCanonicalPath()).put("binary",new File(root,"unrelated.jar").getPath());
            try{rpc.call("language/definition",params,30);fail("Unbound attachment accepted");}catch(IOException expected){assertTrue(expected.getMessage().contains("outside module classpath"));}
            rpc.call("language/shutdown",null,10);assertTrue(child.waitFor(5,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        } finally {child.destroyForcibly();}
        assertEquals("class Demo {}\n",new String(Files.readAllBytes(source.toPath()),java.nio.charset.StandardCharsets.UTF_8));assertEquals(1,sourceRoot.listFiles().length);
    }

}
