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

public class JavaOverrideMethodsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis analysis(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaOverrideMethods.Result generate(String text,String unit,Set<String> methods)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");JavaOverrideMethods.Result result;
        try(JavaAnalysis service=analysis(file,text)){result=service.overrideMethods(file,text.indexOf("class Demo"),unit,methods);}
        try(JavaAnalysis service=analysis(file,result.formatted)){assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));}
        return result;
    }
    private void rejects(String text,Set<String> methods)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)){try{service.overrideMethods(file,text.indexOf("Demo"),"    ",methods);fail(text);}catch(IOException expected){}}
    }
    private URLClassLoader compile(String text)throws Exception {
        File directory=temporary.newFolder(),source=new File(directory,"Demo.java");Files.writeString(source.toPath(),text);
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-d",directory.getPath(),source.getPath()));
        return new URLClassLoader(new URL[]{directory.toURI().toURL()},null);
    }
    @Test public void concreteOverridesActuallyDelegateReturnVoidVarargsAndCheckedThrows()throws Exception {
        String text="class Base{protected int total;public String echo(String value)throws java.io.IOException{return \"base:\"+value;}protected void touch(int count){total+=count;}public int sum(int... values){int sum=0;for(int value:values)sum+=value;return sum;}}public class Demo extends Base{public int readTotal(){return total;}}";
        JavaOverrideMethods.Result result=generate(text,"    ",Set.of("echo(java.lang.String)","touch(int)","sum(int[])"));assertEquals(3,result.generatedMethods.size());assertTrue(result.formatted.contains("throws java.io.IOException"));assertTrue(result.formatted.contains("int... values"));
        try(URLClassLoader loader=compile(result.formatted)){Class<?> type=loader.loadClass("Demo");Object value=type.getDeclaredConstructor().newInstance();assertEquals("base:x",type.getMethod("echo",String.class).invoke(value,"x"));type.getMethod("touch",int.class).invoke(value,9);assertEquals(9,type.getMethod("readTotal").invoke(value));assertEquals(7,type.getMethod("sum",int[].class).invoke(value,new int[]{3,4}));}
    }
    @Test public void abstractMethodsUseUpstreamDefaultBodiesForAllReturnKinds()throws Exception {
        String text="abstract class Base{public abstract void ready();public abstract boolean flag();public abstract int count();public abstract String[] names();public abstract <U extends Number & Comparable<U>> U copy(U value);}public class Demo extends Base{}";
        JavaOverrideMethods.Result result=generate(text,"    ",Set.of("ready()","flag()","count()","names()","copy(java.lang.Number)"));assertEquals(5,result.generatedMethods.size());assertTrue(result.formatted.contains("TODO: implement"));
        try(URLClassLoader loader=compile(result.formatted)){Class<?> type=loader.loadClass("Demo");Object value=type.getDeclaredConstructor().newInstance();assertEquals(false,type.getMethod("flag").invoke(value));assertEquals(0,type.getMethod("count").invoke(value));assertNull(type.getMethod("names").invoke(value));assertNull(type.getMethod("copy",Number.class).invoke(value,3));assertNull(type.getMethod("ready").invoke(value));}
    }
    @Test public void excludesFinalStaticPrivateObjectAndOwnMethodsButKeepsOverloads()throws Exception {
        String text="interface Locked{void fixed();}class Base{public final void fixed(){}public static void shared(){}private void hidden(){}public void work(int n){}public void work(String s){}protected int open(){return 1;}}class Demo extends Base implements Locked{public void work(int n){}}";
        JavaOverrideMethods.Result result=generate(text,"    ",null);Set<String> names=new TreeSet<>();for(JavaOverrideMethods.Choice choice:result.methods)names.add(choice.id);
        assertEquals(new TreeSet<>(List.of("open()","work(java.lang.String)")),names);assertEquals(text,result.formatted);
    }
    @Test public void directAndSuperclassInheritedDefaultsUseLegalDispatch()throws Exception {
        String interfaces="interface Parent<T>{default T echo(T value){return value;}}interface Child extends Parent<String>{}";
        JavaOverrideMethods.Result direct=generate(interfaces+"class Demo implements Parent<String>,Child{}","    ",Set.of("echo(java.lang.String)"));assertTrue(direct.formatted.contains("Child.super.echo(value)"));
        JavaOverrideMethods.Result inherited=generate(interfaces+"class Base implements Child{}class Demo extends Base{}","    ",Set.of("echo(java.lang.String)"));assertTrue(inherited.formatted.contains("super.echo(value)"));assertFalse(inherited.formatted.contains("Child.super.echo(value)"));
    }
    @Test public void largeSuperclassInventoryKeepsMethodsBeyondTwoHundred()throws Exception {
        StringBuilder text=new StringBuilder("class Base{");for(int i=0;i<300;i++)text.append("public int method").append(i).append("(){return ").append(i).append(";}");text.append("}class Demo extends Base{}");
        JavaOverrideMethods.Result result=generate(text.toString(),"    ",Set.of("method299()"));assertEquals(300,result.methods.size());assertEquals(List.of("method299()"),result.generatedMethods);assertTrue(result.formatted.contains("return super.method299();"));
    }
    @Test public void abstractDiamondUsesCovariantReturnWithoutIncompatibleThrows()throws Exception {
        String text="interface A{Number value()throws java.io.IOException;}interface B{Integer value()throws java.sql.SQLException;}class Demo implements A,B{}";
        JavaOverrideMethods.Result result=generate(text,"    ",Set.of("value()"));String generated=result.formatted.substring(result.formatted.indexOf("class Demo"));assertTrue(generated.contains("java.lang.Integer value()"));assertFalse(generated.contains("throws"));
    }
    @Test public void genericBoundsReceiverSubstitutionAndShadowedTypesKeepCrLfAndTabs()throws Exception {
        String text="/* 😀 */\r\nclass Base<T>{public <U extends T> U copy(U value){return value;}public <V extends Number & Comparable<V>> V same(V value){return value;}public java.util.List<String> values(String... names){return null;}}\r\nclass Outer{\r\n\tclass Demo extends Base<Number>{\r\n\t\tclass String{}\r\n\t\t@interface Override{}\r\n\t\tint kept=7;\r\n\t}\r\n}\r\n";
        JavaOverrideMethods.Result result=generate(text,"\t",Set.of("copy(java.lang.Number)","same(java.lang.Number)","values(java.lang.String[])"));assertTrue(result.formatted.contains("<U extends java.lang.Number>"));assertTrue(result.formatted.contains("super.<U>copy(value)"));assertTrue(result.formatted.contains("\t\t@java.lang.Override"));assertFalse(result.formatted.replace("\r\n","").contains("\n"));assertTrue(result.formatted.contains("\t\tint kept=7;\r\n"));
    }
    @Test public void crossPackageProtectedPublicAreAvailableButPackagePrivateIsNot()throws Exception {
        File root=temporary.newFolder(),base=new File(root,"p/Base.java"),demo=new File(root,"q/Demo.java");String text="package q;public class Demo extends p.Base{}";
        List<JavaAnalysis.Input> inputs=List.of(new JavaAnalysis.Input(base,"package p;public class Base{void hidden(){}protected int open(){return 7;}public String ping(){return \"ok\";}}"),new JavaAnalysis.Input(demo,text));
        try(JavaAnalysis service=new JavaAnalysis(inputs,List.of(),List.of(),"17",false)){JavaOverrideMethods.Result query=service.overrideMethods(demo,text.indexOf("class Demo"),"    ",null);Set<String> names=new TreeSet<>();for(JavaOverrideMethods.Choice method:query.methods)names.add(method.id);assertEquals(new TreeSet<>(List.of("open()","ping()")),names);assertEquals(2,service.overrideMethods(demo,text.indexOf("class Demo"),"    ",names).generatedMethods.size());}
    }
    @Test public void unsupportedStaleEmptyAndUnresolvedRequestsDoNotReturnEdits()throws Exception {
        for(String text:List.of("interface Demo{}","enum Demo{A}","record Demo(int x){}","class Demo extends Missing{}"))rejects(text,null);
        rejects("class Base{public void run(){}}class Demo extends Base{}",Collections.emptySet());rejects("class Base{public void run(){}}class Demo extends Base{public void run(){}}",Set.of("run()"));
        String text="class Outer{Object value=new Object(){int kept;};}";File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis service=analysis(file,text)){try{service.overrideMethods(file,text.indexOf("int kept"),"    ",null);fail();}catch(IOException expected){}}
    }
    @Test public void protocolUsesUnsavedSuperclassMethodsAndBindsSelectedErasedSignature()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"Demo.java"),base=new File(root,"Base.java");String text="class Demo extends Base<String>{}",disk="class Base<T>{}";Files.writeString(file.toPath(),text);Files.writeString(base.toPath(),disk);
        JsonObject module=new JsonObject();module.addProperty("type","Java");module.addProperty("sourceVersion","17");JsonArray roots=new JsonArray();roots.add(root.getCanonicalPath());module.add("sources",roots);module.add("classpaths",new JsonArray());module.add("bootClasspaths",new JsonArray());
        JsonObject params=new JsonObject();params.add("module",module);params.addProperty("file",file.getCanonicalPath());params.addProperty("text",text);params.addProperty("offset",8);params.addProperty("version",14);params.addProperty("projectIdentity","synced-draft");JsonArray selected=new JsonArray();selected.add("echo(java.lang.String)");params.add("selectedMethods",selected);JsonObject document=new JsonObject();document.addProperty("file",base.getCanonicalPath());document.addProperty("text","class Base<T>{public T echo(T value){return value;}public int count(){return 4;}}");JsonArray documents=new JsonArray();documents.add(document);params.add("documents",documents);
        ByteArrayOutputStream input=new ByteArrayOutputStream(),output=new ByteArrayOutputStream();for(String method:List.of("language/metadata","language/overridable-methods","language/generate-overrides")){JsonObject request=new JsonObject();request.addProperty("id",method);request.addProperty("method",method);request.add("params",params);Main.writeFrame(input,request.toString().getBytes(StandardCharsets.UTF_8));}
        Main.serve(new ByteArrayInputStream(input.toByteArray()),output);ByteArrayInputStream responses=new ByteArrayInputStream(output.toByteArray());assertEquals("methods-v1",reply(responses).get("overrideGeneration").getAsString());JsonObject query=reply(responses);assertEquals(2,query.getAsJsonArray("methods").size());assertEquals(text,query.get("formatted").getAsString());JsonObject result=reply(responses);assertEquals(14,result.get("version").getAsInt());assertEquals("synced-draft",result.get("projectIdentity").getAsString());assertEquals(file.getCanonicalPath(),result.get("file").getAsString());assertEquals(1,result.getAsJsonArray("generatedMethods").size());assertTrue(result.get("formatted").getAsString().contains("java.lang.String echo(java.lang.String value)"));assertFalse(result.get("formatted").getAsString().contains("super.count()"));assertEquals(text,Files.readString(file.toPath()));assertEquals(disk,Files.readString(base.toPath()));
    }
    private JsonObject reply(InputStream input)throws Exception{JsonObject reply=JsonParser.parseString(new String(Main.readFrame(input),StandardCharsets.UTF_8)).getAsJsonObject();assertFalse(reply.toString(),reply.has("error"));return reply.getAsJsonObject("result");}
}
