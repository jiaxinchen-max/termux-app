package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaAccessorsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis analysis(File file,String text)throws Exception {return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaAccessors.Result generate(String text,String marker,String unit,Set<String> fields)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");JavaAccessors.Result result;
        try(JavaAnalysis service=analysis(file,text)){result=service.accessors(file,text.indexOf(marker),unit,fields);}
        try(JavaAnalysis service=analysis(file,result.formatted)) {
            assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));
        }
        return result;
    }
    @Test public void selectedFieldsGenerateWorkingBodiesAndBooleanUsesUpstreamGetPrefix()throws Exception {
        String text="class Demo {private String name;private boolean ready;private int ignored;}";
        JavaAccessors.Result result=generate(text,"class Demo","    ",Set.of("name","ready"));
        assertEquals(4,result.generatedMethods.size());assertTrue(result.formatted.contains("java.lang.String getName()"));
        assertTrue(result.formatted.contains("return this.name;"));assertTrue(result.formatted.contains("this.name = name;"));
        assertTrue(result.formatted.contains("boolean getReady()"));assertFalse(result.formatted.contains("getIgnored"));
    }
    @Test public void finalFieldsGetOnlyAndStaticAndInheritedFieldsAreExcluded()throws Exception {
        String text="class Base {protected int inherited;} class Demo extends Base {private final int id=1;static int shared;private int value;}";
        JavaAccessors.Result result=generate(text,"class Demo","  ",Set.of("id","value"));assertEquals(3,result.generatedMethods.size());
        assertEquals(2,result.fields.size());assertFalse(result.formatted.contains("setId("));assertFalse(result.formatted.contains("getShared("));
    }
    @Test public void existingOwnAndInheritedSignaturesAreKeptAndOtherOverloadsDoNotBlock()throws Exception {
        String text="class Base<T>{public final T getValue(){return null;}public void setValue(T v){}} class Demo extends Base<String>{private String value;private int count;public int getCount(){return 9;}public void setCount(String value){}}";
        JavaAccessors.Result result=generate(text,"class Demo","    ",Set.of("count"));
        assertEquals(1,result.fields.size());assertEquals(List.of("setCount(int)"),result.generatedMethods);
        assertTrue(result.formatted.contains("public int getCount(){return 9;}"));
    }
    @Test public void genericNestedFieldsQualifiedNamesCrLfAndTabsRemainCompilable()throws Exception {
        String text="/* 😀 */\r\nclass Outer<T>{\r\n\tclass Demo {\r\n\t\tprivate java.util.List<? extends T>[] values;\r\n\t\tclass String {}\r\n\t\tprivate java.lang.String title;\r\n\t}\r\n}\r\n";
        JavaAccessors.Result result=generate(text,"class Demo","\t",Set.of("values","title"));assertEquals(4,result.generatedMethods.size());
        assertTrue(result.formatted.contains("java.util.List<? extends T>[] getValues()"));assertTrue(result.formatted.contains("\t\tpublic java.lang.String getTitle()"));
        assertTrue(result.formatted.startsWith(text.substring(0,text.indexOf("\t}\r\n"))));assertFalse(result.formatted.replace("\r\n","").contains("\n"));
    }
    @Test public void unknownEmptyConflictingOrUnsupportedSelectionsFailBeforeReturningAnEdit()throws Exception {
        for(String text:List.of("interface Demo {}","enum Demo{ A }","record Demo(int x){}","class Demo {Missing value;}")) {
            File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)){
                try{service.accessors(file,text.indexOf("Demo"),"    ",null);fail(text);}catch(IOException expected){}
            }
        }
        for(Set<String> fields:List.of(Collections.<String>emptySet(),Set.of("missing"),Set.of("x","X"))) {
            String text="class Demo {private int x;private int X;}";File file=new File(temporary.newFolder(),"Demo.java");
            try(JavaAnalysis service=analysis(file,text)){try{service.accessors(file,8,"    ",fields);fail(fields.toString());}catch(IOException expected){}}
        }
    }
    @Test public void queryDoesNotChangeTextAndAllExistingAccessorsLeaveNoCandidates()throws Exception {
        String text="class Demo {private int value;public int getValue(){return value;}public void setValue(int value){this.value=value;}}";
        JavaAccessors.Result result=generate(text,"class Demo","    ",null);assertEquals(text,result.formatted);assertTrue(result.fields.isEmpty());
    }
    @Test public void protocolUsesDraftFieldsAndCarriesSelectionIdentity()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java");String disk="class Demo {}",text="class Demo {private java.lang.String draft;}";Files.writeString(file.toPath(),disk);
        JsonObject module=new JsonObject();module.addProperty("type","Java");module.addProperty("sourceVersion","17");JsonArray roots=new JsonArray();roots.add(root.getCanonicalPath());module.add("sources",roots);module.add("classpaths",new JsonArray());module.add("bootClasspaths",new JsonArray());
        JsonObject params=new JsonObject();params.add("module",module);params.addProperty("file",file.getCanonicalPath());params.addProperty("text",text);params.addProperty("offset",8);params.addProperty("version",7);params.addProperty("projectIdentity","synced-project");JsonArray fields=new JsonArray();fields.add("draft");params.add("selectedFields",fields);
        ByteArrayOutputStream input=new ByteArrayOutputStream(),output=new ByteArrayOutputStream();
        for(String method:List.of("language/metadata","language/accessor-fields","language/generate-accessors")) {
            JsonObject request=new JsonObject();request.addProperty("id",method);request.addProperty("method",method);request.add("params",params);Main.writeFrame(input,request.toString().getBytes(StandardCharsets.UTF_8));
        }
        Main.serve(new ByteArrayInputStream(input.toByteArray()),output);ByteArrayInputStream responses=new ByteArrayInputStream(output.toByteArray());
        assertEquals("fields-v1",reply(responses).get("accessors").getAsString());JsonObject query=reply(responses);assertEquals("draft",query.getAsJsonArray("fields").get(0).getAsJsonObject().get("name").getAsString());assertEquals(text,query.get("formatted").getAsString());
        JsonObject generated=reply(responses);assertEquals(7,generated.get("version").getAsInt());assertEquals("synced-project",generated.get("projectIdentity").getAsString());assertEquals(file.getCanonicalPath(),generated.get("file").getAsString());assertEquals(2,generated.getAsJsonArray("generatedMethods").size());
        try(JavaAnalysis service=analysis(file,generated.get("formatted").getAsString())){assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));}
        assertEquals(disk,Files.readString(file.toPath()));
    }
    private JsonObject reply(InputStream input)throws Exception {JsonObject reply=JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject();assertFalse(reply.toString(),reply.has("error"));return reply.getAsJsonObject("result");}
}
