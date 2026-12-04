package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaImplementMethodsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis analysis(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaImplementMethods.Result generate(String text,String marker,String unit)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");JavaImplementMethods.Result result;
        try(JavaAnalysis service=analysis(file,text)){result=service.implementMethods(file,text.indexOf(marker),unit);}
        try(JavaAnalysis service=analysis(file,result.formatted)) {
            assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));
            assertTrue("Generated methods must be idempotent",service.implementMethods(file,result.formatted.indexOf(marker),unit).generatedMethods.isEmpty());
        }
        return result;
    }
    @Test public void genericInterfaceAndAbstractSuperclassGenerateCompilableStubsOnly()throws Exception {
        String text="interface Work<T>{T get();void put(T value);default void ready(){}static void util(){}} abstract class Base {protected abstract int size();public void done(){}} class Demo extends Base implements Work<String>{}";
        JavaImplementMethods.Result result=generate(text,"class Demo","    ");assertEquals(3,result.generatedMethods.size());
        assertTrue(result.formatted.contains("java.lang.String get()"));assertTrue(result.formatted.contains("put(java.lang.String value)"));
        assertTrue(result.formatted.contains("java.lang.UnsupportedOperationException"));assertFalse(result.formatted.contains("public void ready()"));
    }
    @Test public void genericMethodBoundsResolveClassTypeVariables()throws Exception {
        String text="interface Work<T>{<U extends T> U copy(U item);} class Demo implements Work<Number>{}";
        JavaImplementMethods.Result result=generate(text,"class Demo","  ");assertEquals(1,result.generatedMethods.size());assertTrue(result.formatted.substring(result.formatted.indexOf("class Demo")).contains("<U extends java.lang.Number>"));
    }
    @Test public void recursiveAndIntersectionMethodBoundsRemainReferences()throws Exception {
        String text="interface Work{<U extends Number & Comparable<U>> U copy(U value);} class Demo implements Work{}";
        assertEquals(1,generate(text,"class Demo","    ").generatedMethods.size());
    }
    @Test public void diamondUsesCovariantReturnAndCommonNoThrowBody()throws Exception {
        String text="interface A{Number get() throws java.io.IOException;} interface B{Integer get() throws java.sql.SQLException;} class Demo implements A,B{}";
        JavaImplementMethods.Result result=generate(text,"class Demo","    ");assertEquals(1,result.generatedMethods.size());assertTrue(result.formatted.contains("java.lang.Integer get()"));
    }
    @Test public void overloadsVarargsAndArraysKeepDistinctSignatures()throws Exception {
        String text="interface Work{int run(int value);String run(String value);long[] many(String... values);} class Demo implements Work{}";
        JavaImplementMethods.Result result=generate(text,"class Demo","    ");assertEquals(3,result.generatedMethods.size());assertTrue(result.formatted.contains("java.lang.String... values"));
    }
    @Test public void existingMethodsDefaultsAndObjectImplementationsAreNotDuplicated()throws Exception {
        String text="interface Work{void run();String toString();default int size(){return 1;}} class Demo implements Work{public void run(){}}";
        JavaImplementMethods.Result result=generate(text,"class Demo","    ");assertEquals(text,result.formatted);assertTrue(result.generatedMethods.isEmpty());
    }
    @Test public void anonymousClassCanBeSelectedFromNewExpression()throws Exception {
        String text="class Demo {Object value=new Runnable() {}; }";
        JavaImplementMethods.Result result=generate(text,"new Runnable","    ");assertEquals(1,result.generatedMethods.size());assertTrue(result.formatted.contains("public void run()"));
    }
    @Test public void nestedClassTargetDoesNotModifyOuterClass()throws Exception {
        String text="interface Work{int run();} class Outer {class Demo implements Work{}}";
        JavaImplementMethods.Result result=generate(text,"class Demo","\t");assertEquals(1,result.generatedMethods.size());assertTrue(result.formatted.startsWith(text.substring(0,text.indexOf("class Demo"))));
    }
    @Test public void qualifiedTypesAvoidExistingSimpleNameConflictsAndPreserveCrLf()throws Exception {
        String text="/* 😀 */\r\ninterface Work {java.util.List<java.lang.String> values();}\r\nclass Demo implements Work {\r\n  class List {}\r\n  class String {}\r\n  int unchanged=7;\r\n}\r\n";
        JavaImplementMethods.Result result=generate(text,"class Demo","  ");assertTrue(result.formatted.contains("java.util.List<java.lang.String> values()"));assertTrue(result.formatted.contains("  int unchanged=7;\r\n"));
        assertFalse(result.formatted.replace("\r\n","").contains("\n"));assertTrue(result.formatted.startsWith("/* 😀 */\r\n"));
    }
    @Test public void interfaceEnumAndUnresolvedSupertypeFailWithoutEditing()throws Exception {
        for(String text:List.of("interface Demo {void run();}","enum Demo { A }","class Demo extends Missing {}")) {
            File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)) {
                try{service.implementMethods(file,text.indexOf("Demo"),"    ");fail(text);}catch(IOException expected){}
            }
        }
    }
    @Test public void protocolCarriesGenerationCapabilityIdentityAndEdit()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java");String text="interface Work{int run();} class Demo implements Work{}";Files.writeString(file.toPath(),text);
        JsonObject module=new JsonObject();module.addProperty("type","Java");module.addProperty("sourceVersion","17");
        JsonArray roots=new JsonArray();roots.add(root.getCanonicalPath());module.add("sources",roots);module.add("classpaths",new JsonArray());module.add("bootClasspaths",new JsonArray());
        JsonObject params=new JsonObject();params.add("module",module);params.addProperty("file",file.getCanonicalPath());params.addProperty("text",text);params.addProperty("offset",text.indexOf("class Demo"));params.addProperty("version",8);params.addProperty("projectIdentity","real-model");params.addProperty("tabWidth",2);params.addProperty("softTabs",true);
        ByteArrayOutputStream requests=new ByteArrayOutputStream(),responses=new ByteArrayOutputStream();
        Main.writeFrame(requests,"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"language/metadata\"}".getBytes(StandardCharsets.UTF_8));
        JsonObject request=new JsonObject();request.addProperty("id",2);request.addProperty("method","language/implement-methods");request.add("params",params);Main.writeFrame(requests,request.toString().getBytes(StandardCharsets.UTF_8));
        Main.serve(new ByteArrayInputStream(requests.toByteArray()),responses);ByteArrayInputStream input=new ByteArrayInputStream(responses.toByteArray());
        assertEquals("abstract-methods-v1",JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("result").get("codeGeneration").getAsString());
        JsonObject reply=JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject();assertFalse(reply.toString(),reply.has("error"));JsonObject result=reply.getAsJsonObject("result");assertEquals(8,result.get("version").getAsInt());assertEquals("real-model",result.get("projectIdentity").getAsString());assertEquals(1,result.getAsJsonArray("generatedMethods").size());
        try(JavaAnalysis service=analysis(file,result.get("formatted").getAsString())){assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));}
        assertEquals(text,Files.readString(file.toPath()));
    }
}
