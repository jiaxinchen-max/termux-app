package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaConstructorTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis analysis(File file,String text)throws Exception {return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaConstructor.Result generate(String text,String marker,String unit,Set<String> fields)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");JavaConstructor.Result result;
        try(JavaAnalysis service=analysis(file,text)){result=service.constructor(file,text.indexOf(marker),unit,fields);}
        try(JavaAnalysis service=analysis(file,result.formatted)) {assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));}
        return result;
    }
    private void rejects(String text,Set<String> fields)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)) {
            try{service.constructor(file,text.indexOf("Demo"),"    ",fields);fail(text);}catch(IOException expected){}
        }
    }
    @Test public void constructorParametersFollowDeclarationOrderAndOnlyAssignSelectedFields()throws Exception {
        String text="class Demo{private String name;private int count;private int ignored;}";
        JavaConstructor.Result result=generate(text,"class Demo","    ",new LinkedHashSet<>(List.of("count","name")));
        assertTrue(result.formatted.contains("public Demo(java.lang.String name, int count)"));assertTrue(result.formatted.contains("super();"));
        assertTrue(result.formatted.contains("this.name = name;"));assertTrue(result.formatted.contains("this.count = count;"));assertFalse(result.formatted.contains("this.ignored"));assertEquals(1,result.generatedMethods.size());
    }
    @Test public void blankFinalIsRequiredWhileInitializedFinalAndStaticAreExcluded()throws Exception {
        String text="class Demo{private final int id;private final int fixed=7;static int shared;private String name;}";
        File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)) {
            JavaConstructor.Result query=service.constructor(file,8,"  ",null);assertEquals(2,query.fields.size());assertEquals("id",query.fields.get(0).name);assertTrue(query.fields.get(0).required);assertFalse(query.fields.get(1).required);assertEquals(text,query.formatted);
        }
        rejects(text,Set.of("name"));JavaConstructor.Result result=generate(text,"class Demo","  ",Set.of("id","name"));assertFalse(result.formatted.contains("this.fixed"));assertFalse(result.formatted.contains("this.shared"));
    }
    @Test public void existingGenericErasureAndVarargsSignaturesAreNotDuplicated()throws Exception {
        rejects("class Demo{java.util.List<String> names;Demo(java.util.List<Integer> other){}}",Set.of("names"));
        rejects("class Demo{String[] names;Demo(String... other){}}",Set.of("names"));
        assertTrue(generate("class Demo{int id;Demo(String other){}}","class Demo","    ",Set.of("id")).formatted.contains("public Demo(int id)"));
    }
    @Test public void protectedNoArgSuperclassCheckedThrowsAreSubstituted()throws Exception {
        String text="class Base<E extends Exception>{protected Base()throws E{}} class Demo extends Base<java.io.IOException>{int id;}";
        JavaConstructor.Result result=generate(text,"class Demo","    ",Set.of("id"));assertTrue(result.formatted.contains("public Demo(int id) throws java.io.IOException"));
    }
    @Test public void privateNestmateSuperclassConstructorIsAccessibleButOtherPrivateAndRequiredArgsAreRejected()throws Exception {
        String text="class Outer {static class Base{private Base(){}}static class Demo extends Base{int id;}}";
        assertTrue(generate(text,"class Demo","    ",Set.of("id")).formatted.contains("public Demo(int id)"));
        rejects("class Base{private Base(){}} class Demo extends Base{int id;}",null);
        rejects("class Base{Base(int x){}} class Demo extends Base{int id;}",null);
    }
    @Test public void nestedGenericsQualifiedTypesCrLfAndTabsRemainValid()throws Exception {
        String text="/* 😀 */\r\nclass Outer<T>{\r\n\tclass Demo {\r\n\t\tprivate final java.util.List<? extends T>[] values;\r\n\t\tclass String {}\r\n\t\tprivate java.lang.String title;\r\n\t}\r\n}\r\n";
        JavaConstructor.Result result=generate(text,"class Demo","\t",Set.of("values","title"));assertTrue(result.formatted.contains("\t\tpublic Demo(java.util.List<? extends T>[] values, java.lang.String title)"));assertFalse(result.formatted.replace("\r\n","").contains("\n"));
        assertTrue(result.formatted.startsWith(text.substring(0,text.indexOf("\t}\r\n"))));
    }
    @Test public void unsupportedTargetsInitializersAndStaleSelectionsAreRejected()throws Exception {
        for(String text:List.of("interface Demo{}","enum Demo{A}","record Demo(int x){}","class Demo extends Missing {int x;}","class Demo{final int id;{id=1;}}"))rejects(text,null);
        rejects("class Demo{int id;}",Collections.emptySet());rejects("class Demo{int id;}",Set.of("old"));
        String text="class Outer{Object x=new Object(){int id;};}";File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)) {try{service.constructor(file,text.indexOf("int id"),"    ",null);fail();}catch(IOException expected){}}
    }
    @Test public void generationRejectsBreakingImplicitDefaultConstructorCallersIncludingUnsavedFiles()throws Exception {
        rejects("class Demo{int id;}class Use{Demo d=new Demo();}",Set.of("id"));
        File root=temporary.newFolder(),demo=new File(root,"Demo.java"),use=new File(root,"Use.java");String text="class Demo{int id;}";
        try(JavaAnalysis service=new JavaAnalysis(List.of(new JavaAnalysis.Input(demo,text),new JavaAnalysis.Input(use,"class Use{Demo d=new Demo();}")),List.of(),List.of(),"17",false)) {
            try{service.constructor(demo,8,"    ",Set.of("id"));fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("introduce a Java error"));}
        }
    }
    @Test public void protocolReportsRequiredDraftFieldAndCarriesGenerationReceipt()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java");String disk="class Demo{}",text="class Demo{private final String name;}";Files.writeString(file.toPath(),disk);
        JsonObject module=new JsonObject();module.addProperty("type","Java");module.addProperty("sourceVersion","17");JsonArray roots=new JsonArray();roots.add(root.getCanonicalPath());module.add("sources",roots);module.add("classpaths",new JsonArray());module.add("bootClasspaths",new JsonArray());
        JsonObject params=new JsonObject();params.add("module",module);params.addProperty("file",file.getCanonicalPath());params.addProperty("text",text);params.addProperty("offset",8);params.addProperty("version",11);params.addProperty("projectIdentity","synced-draft");JsonArray fields=new JsonArray();fields.add("name");params.add("selectedFields",fields);
        ByteArrayOutputStream input=new ByteArrayOutputStream(),output=new ByteArrayOutputStream();for(String method:List.of("language/metadata","language/constructor-fields","language/generate-constructor")) {
            JsonObject request=new JsonObject();request.addProperty("id",method);request.addProperty("method",method);request.add("params",params);Main.writeFrame(input,request.toString().getBytes(StandardCharsets.UTF_8));
        }
        Main.serve(new ByteArrayInputStream(input.toByteArray()),output);ByteArrayInputStream responses=new ByteArrayInputStream(output.toByteArray());
        assertEquals("fields-v1",reply(responses).get("constructors").getAsString());JsonObject query=reply(responses);assertTrue(query.getAsJsonArray("fields").get(0).getAsJsonObject().get("required").getAsBoolean());assertEquals(text,query.get("formatted").getAsString());
        JsonObject generated=reply(responses);assertEquals(11,generated.get("version").getAsInt());assertEquals("synced-draft",generated.get("projectIdentity").getAsString());assertEquals(file.getCanonicalPath(),generated.get("file").getAsString());assertTrue(generated.get("formatted").getAsString().contains("public Demo(java.lang.String name)"));assertEquals(disk,Files.readString(file.toPath()));
    }
    private JsonObject reply(InputStream input)throws Exception {JsonObject reply=JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject();assertFalse(reply.toString(),reply.has("error"));return reply.getAsJsonObject("result");}
}
