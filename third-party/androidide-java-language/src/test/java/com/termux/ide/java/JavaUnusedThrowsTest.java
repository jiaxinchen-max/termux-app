package com.termux.ide.java;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaUnusedThrowsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis service(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private List<JavaAnalysis.Problem> hints(JavaAnalysis service){List<JavaAnalysis.Problem> list=new ArrayList<>();for(JavaAnalysis.Problem p:service.diagnostics(true))if(p.code.equals(JavaUnusedThrows.CODE))list.add(p);return list;}
    private String fix(File file,String text,int which)throws Exception{try(JavaAnalysis service=service(file,text)){JavaAnalysis.Problem p=hints(service).get(which);return service.removeUnusedThrows(file,p.start,p.end,p.code,p.message);}}
    @Test public void optInHintRemovesSingleThrowsAndPreservesCrLfAndComments()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="/*😀*/\r\nclass Demo { void work() throws java./* type */io.IOException /* tail */ { } }\r\n";
        try(JavaAnalysis service=service(file,text)){assertTrue(service.diagnostics().isEmpty());JavaAnalysis.Problem p=hints(service).get(0);assertEquals("INFO",p.severity);assertTrue(p.message.contains("java.io.IOException"));}
        String after=fix(file,text,0);assertFalse(after.contains("throws"));assertTrue(after.contains("/* type */"));assertTrue(after.contains("/* tail */"));assertTrue(after.startsWith("/*😀*/\r\n"));assertFalse(file.exists());
        try(JavaAnalysis service=service(file,after)){assertTrue(service.diagnostics(true).toString(),service.diagnostics(true).isEmpty());}
    }
    @Test public void firstMiddleAndLastExceptionsKeepOtherTypesAndCommaComments()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() throws java.io.IOException /* a */, /* b */ java.sql.SQLException, /* c */ java.text.ParseException {} }";
        for(int index=0;index<3;index++) {
            String after=fix(file,text,index);assertTrue(after.contains("/* a */"));assertTrue(after.contains("/* b */"));assertTrue(after.contains("/* c */"));
            try(JavaAnalysis service=service(file,after)){assertFalse(service.diagnostics().toString(),service.diagnostics().stream().anyMatch(p->p.severity.equals("ERROR")));assertEquals(2,hints(service).size());}
        }
    }
    @Test public void subtypeThrowsCallsAndConstructorThrowsRemainObserved()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        for(String body:new String[]{"throw new java.io.FileNotFoundException();","new java.io.FileInputStream(\"x\");","helper();"}) {
            String text="class Demo { void work() throws java.io.IOException { "+body+" } void helper() throws java.io.FileNotFoundException {throw new java.io.FileNotFoundException();} }";
            try(JavaAnalysis service=service(file,text)){assertTrue(hints(service).toString(),hints(service).isEmpty());}
        }
    }
    @Test public void lambdaAndNestedMethodThrowsDoNotMarkOuterDeclarationUsed()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void outer() throws java.io.IOException { java.util.concurrent.Callable<Object> c=()->{throw new java.io.IOException();}; class Inner {void work() throws java.io.IOException {throw new java.io.IOException();}} } }";
        try(JavaAnalysis service=service(file,text)){assertEquals(1,hints(service).size());assertEquals(text.indexOf("java.io.IOException"),hints(service).get(0).start);}
        assertFalse(fix(file,text,0).contains("outer() throws"));
    }
    @Test public void uncertainResourcesTypeVariablesAndErrorsSuppressHints()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        for(String text:new String[]{
            "class Demo { void work() throws java.io.IOException {try(java.io.InputStream i=new java.io.ByteArrayInputStream(new byte[0])){}} }",
            "class Demo { <E extends Exception> void work(E e) throws java.io.IOException, E {throw e;} }",
            "class Demo { void work() throws java.io.IOException {unknown();} }",
            "abstract class Demo { abstract void work() throws java.io.IOException; native void other() throws java.io.IOException; }",
            "class Demo { void work() throws RuntimeException, Error {} }"}) {
            try(JavaAnalysis service=service(file,text)){assertTrue(text,hints(service).isEmpty());}
        }
    }
    @Test public void callerCatchAndStaleOrForgedIdentityAreRejected()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void caller() {try{work();}catch(java.io.IOException e){}} void work() throws java.io.IOException {} }";
        try(JavaAnalysis service=service(file,text)) {
            JavaAnalysis.Problem p=hints(service).get(0);
            for(int variation=0;variation<5;variation++)try{
                service.removeUnusedThrows(file,variation==0?p.start+1:p.start,variation==1?p.end+1:p.end,variation==2?"other":p.code,variation==3?"changed":p.message);fail("Must reject "+variation);
            }catch(IOException expected){}
        }
    }
    @Test public void otherDraftCallsAndBoundedInfosAndCancellationWork()throws Exception {
        File dir=temporary.newFolder(),file=new File(dir,"Demo.java"),helper=new File(dir,"Helper.java");String text="class Demo { void used() throws java.io.IOException {Helper.work();} void unused() throws java.sql.SQLException {} }";
        try(JavaAnalysis service=new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text),new JavaAnalysis.Input(helper,"class Helper {static void work() throws java.io.IOException {throw new java.io.IOException();}}")),List.of(),List.of(),"17",false)){
            assertEquals(1,hints(service).size());JavaAnalysis.Problem p=hints(service).get(0);assertTrue(p.message.contains("java.sql.SQLException"));
            String after=service.removeUnusedThrows(file,p.start,p.end,p.code,p.message);assertTrue(after.contains("used() throws java.io.IOException"));
            Thread.currentThread().interrupt();try{service.removeUnusedThrows(file,p.start,p.end,p.code,p.message);fail();}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
        }
        StringBuilder many=new StringBuilder("class Demo {");for(int i=0;i<110;i++)many.append("void m").append(i).append("() throws java.io.IOException {} ");many.append('}');
        try(JavaAnalysis service=service(file,many.toString())){assertEquals(100,hints(service).size());}assertFalse(file.exists());assertFalse(helper.exists());
    }
    @Test public void explicitConstructorAndEscapedThrowsKeywordUseCompilerTokens()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { Demo() thr"+'\\'+"u006fws java.io.IOException {} }";
        String after=fix(file,text,0);assertFalse(after.contains("u006fws"));
        try(JavaAnalysis service=service(file,after)){assertTrue(service.diagnostics().toString(),service.diagnostics().isEmpty());}
    }
}
