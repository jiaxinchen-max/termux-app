package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaToStringTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis analysis(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaToString.Result generate(String text,String marker,String unit,Set<String> fields)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");JavaToString.Result result;
        try(JavaAnalysis service=analysis(file,text)){result=service.toStringMethod(file,text.indexOf(marker),unit,fields);}
        try(JavaAnalysis service=analysis(file,result.formatted)){assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));}
        return result;
    }
    private void rejects(String text,Set<String> fields)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)){
            try{service.toStringMethod(file,text.indexOf("Demo"),"    ",fields);fail(text);}catch(IOException expected){}
        }
    }
    @Test public void runtimeValuesNullsAndArraysMatchUpstreamConcatenationAndDeclarationOrder()throws Exception {
        String text="public class Demo{public String name=\"O'Reilly\";public int count=4;public boolean ready=true;public char[] letters={'x','y'};public Object absent=null;public int ignored=99;}";
        JavaToString.Result result=generate(text,"class Demo","    ",new LinkedHashSet<>(List.of("absent","letters","ready","count","name")));
        File directory=temporary.newFolder(),file=new File(directory,"Demo.java");Files.writeString(file.toPath(),result.formatted);
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-d",directory.getPath(),file.getPath()));
        try(URLClassLoader loader=new URLClassLoader(new URL[]{directory.toURI().toURL()},null)) {
            Class<?> type=loader.loadClass("Demo");Object value=type.getDeclaredConstructor().newInstance();String actual=value.toString();
            assertTrue(actual,actual.startsWith("Demo[name=O'Reilly, count=4, ready=true, letters=[C@"));assertTrue(actual,actual.endsWith(", absent=null]"));assertFalse(actual.contains("ignored"));
            type.getField("name").set(value,null);assertTrue(value.toString().startsWith("Demo[name=null, count=4"));
        }
    }
    @Test public void finalFieldsAreIncludedButStaticAndInheritedFieldsAreNotCandidates()throws Exception {
        String text="class Base{protected int inherited;}class Demo extends Base{private final int id=7;static int shared;private String name;}";
        JavaToString.Result result=generate(text,"class Demo","  ",Set.of("id","name"));assertEquals(2,result.fields.size());assertEquals("id",result.fields.get(0).name);assertTrue(result.formatted.contains("this.id"));assertFalse(result.formatted.contains("this.shared"));assertFalse(result.formatted.contains("this.inherited"));
    }
    @Test public void existingZeroArgAndFinalInheritedMethodsAreRejectedButOverloadsAndAbstractParentsWork()throws Exception {
        rejects("class Demo{int id;public String toString(){return \"old\";}}",null);
        rejects("abstract class Demo{int id;public abstract String toString();}",null);
        rejects("class Base{public final String toString(){return \"old\";}}class Demo extends Base{int id;}",null);
        assertTrue(generate("abstract class Base{public abstract String toString();}class Demo extends Base{int id;public String toString(int x){return \"old\";}}","class Demo","    ",Set.of("id")).formatted.contains("java.lang.String toString()"));
    }
    @Test public void nestedGenericsShadowedJavaLangNamesCrLfAndTabsArePreserved()throws Exception {
        String text="/* 😀 */\r\nclass Outer<T>{\r\n\tclass Demo {\r\n\t\tprivate java.util.List<? extends T>[] values;\r\n\t\tclass String {}\r\n\t\t@interface Override {}\r\n\t\tprivate java.lang.String title;\r\n\t}\r\n}\r\n";
        JavaToString.Result result=generate(text,"class Demo","\t",Set.of("values","title"));assertTrue(result.formatted.contains("\t\t@java.lang.Override\r\n\t\tpublic java.lang.String toString()"));assertFalse(result.formatted.replace("\r\n","").contains("\n"));assertTrue(result.formatted.startsWith(text.substring(0,text.indexOf("\t}\r\n"))));
    }
    @Test public void unsupportedTargetsUnresolvedTypesAndStaleEmptySelectionsDoNotReturnEdits()throws Exception {
        for(String text:List.of("interface Demo{}","enum Demo{A}","record Demo(int x){}","class Demo{Missing value;}","class Demo extends Missing{int id;}"))rejects(text,null);
        rejects("class Demo{int id;}",Collections.emptySet());rejects("class Demo{int id;}",Set.of("old"));
        String text="class Outer{Object x=new Object(){int id;};}";File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)){try{service.toStringMethod(file,text.indexOf("int id"),"    ",null);fail();}catch(IOException expected){}}
    }
    @Test public void protocolListsDraftFieldsAndReturnsBoundGenerationReceiptWithoutWritingDisk()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java");String disk="class Demo{}",text="class Demo{private String draft;}";Files.writeString(file.toPath(),disk);
        JsonObject module=new JsonObject();module.addProperty("type","Java");module.addProperty("sourceVersion","17");JsonArray roots=new JsonArray();roots.add(root.getCanonicalPath());module.add("sources",roots);module.add("classpaths",new JsonArray());module.add("bootClasspaths",new JsonArray());
        JsonObject params=new JsonObject();params.add("module",module);params.addProperty("file",file.getCanonicalPath());params.addProperty("text",text);params.addProperty("offset",8);params.addProperty("version",12);params.addProperty("projectIdentity","synced-draft");JsonArray fields=new JsonArray();fields.add("draft");params.add("selectedFields",fields);
        ByteArrayOutputStream input=new ByteArrayOutputStream(),output=new ByteArrayOutputStream();for(String method:List.of("language/metadata","language/to-string-fields","language/generate-to-string")){
            JsonObject request=new JsonObject();request.addProperty("id",method);request.addProperty("method",method);request.add("params",params);Main.writeFrame(input,request.toString().getBytes(StandardCharsets.UTF_8));
        }
        Main.serve(new ByteArrayInputStream(input.toByteArray()),output);ByteArrayInputStream responses=new ByteArrayInputStream(output.toByteArray());assertEquals("fields-v1",reply(responses).get("toStringGeneration").getAsString());JsonObject query=reply(responses);assertEquals("draft",query.getAsJsonArray("fields").get(0).getAsJsonObject().get("name").getAsString());assertEquals(text,query.get("formatted").getAsString());
        JsonObject result=reply(responses);assertEquals(12,result.get("version").getAsInt());assertEquals("synced-draft",result.get("projectIdentity").getAsString());assertEquals(file.getCanonicalPath(),result.get("file").getAsString());assertEquals(1,result.getAsJsonArray("generatedMethods").size());assertTrue(result.get("formatted").getAsString().contains("this.draft"));assertEquals(disk,Files.readString(file.toPath()));
    }
    private JsonObject reply(InputStream input)throws Exception{JsonObject result=JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject();assertFalse(result.toString(),result.has("error"));return result.getAsJsonObject("result");}
}
