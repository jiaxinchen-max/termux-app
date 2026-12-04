package com.termux.ide.java;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaThrowsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis service(File file,String text)throws Exception {return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private JavaAnalysis.Problem problem(JavaAnalysis service){return service.diagnostics().stream().filter(p->p.code.equals(JavaThrows.CODE)).findFirst().orElseThrow(()->new AssertionError(service.diagnostics()));}
    private String fix(File file,String text)throws Exception {
        try(JavaAnalysis service=service(file,text)){JavaAnalysis.Problem p=problem(service);return service.addThrows(file,p.start,p.end,p.code,p.message);}
    }
    private void rejects(File file,String text)throws Exception {try{fix(file,text);fail("Expected rejection");}catch(IOException expected){}}
    @Test public void addsQualifiedExceptionWithoutImportsAndResultCompiles()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work(){ throw new java.io.IOException(); } }";
        String after=fix(file,text);assertEquals("class Demo { void work() throws java.io.IOException { throw new java.io.IOException(); } }",after);
        try(JavaAnalysis checked=service(file,after)){assertTrue(checked.diagnostics().toString(),checked.diagnostics().isEmpty());}
        assertFalse(file.exists());
    }
    @Test public void appendsBeforeTrailingCommentAndKeepsCrLfUnicodeAndOtherThrows()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="/*😀*/\r\nclass Demo {\r\n void work() throws java.text.ParseException /* keep */\r\n { throw new java.io.IOException(); }\r\n}\r\n";
        String after=fix(file,text);assertEquals(text.replace("java.text.ParseException /* keep */","java.text.ParseException, java.io.IOException /* keep */"),after);
    }
    @Test public void targetsNestedOverloadAndExplicitConstructor()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() {} static class Nested { void work(int n) { throw new java.io.IOException(); } } }";
        assertEquals(text.replace("work(int n) {","work(int n) throws java.io.IOException {"),fix(file,text));
        String constructor="class Demo { Demo() { throw new java.io.IOException(); } }";
        assertEquals(constructor.replace("Demo() {","Demo() throws java.io.IOException {"),fix(file,constructor));
    }
    @Test public void diagnosticReceiptRejectsWrongCodeMessageRangeAndFile()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() { throw new java.io.IOException(); } }";
        try(JavaAnalysis service=service(file,text)){
            JavaAnalysis.Problem p=problem(service);
            for(int variation=0;variation<4;variation++)try{
                service.addThrows(file,variation==0?p.start+1:p.start,variation==1?p.end+1:p.end,
                    variation==2?"compiler.err.other":p.code,variation==3?"changed":p.message);fail("variation "+variation);
            }catch(IOException expected){}
            try{service.addThrows(new File(file.getParentFile(),"Other.java"),p.start,p.end,p.code,p.message);fail();}catch(IOException expected){}
        }
    }
    @Test public void usesOtherUnsavedSourceTypesAndPreservesUnrelatedErrors()throws Exception {
        File dir=temporary.newFolder(),file=new File(dir,"Demo.java"),helper=new File(dir,"Helper.java");
        String text="class Demo { void work() { Helper.work(); } void unrelated() { throw new java.sql.SQLException(); } }";
        String other="class Helper { static void work() throws java.io.IOException {} }";
        try(JavaAnalysis service=new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text),new JavaAnalysis.Input(helper,other)),List.of(),List.of(),"17",false)){
            JavaAnalysis.Problem p=problem(service);String after=service.addThrows(file,p.start,p.end,p.code,p.message);
            assertEquals(text.replace("work() {","work() throws java.io.IOException {"),after);
        }
        assertFalse(file.exists());assertFalse(helper.exists());
    }
    @Test public void rejectsOverrideAndCallerErrorsRatherThanReturningBrokenCode()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        rejects(file,"class Base { void work() {} } class Demo extends Base { void work() { throw new java.io.IOException(); } }");
        rejects(file,"class Demo { void caller() { work(); } void work() { throw new java.io.IOException(); } }");
    }
    @Test public void refusesLambdaAndInitializerPropagationButAllowsAnonymousMethods()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        rejects(file,"class Demo { void work() { Runnable r=()->{ throw new java.io.IOException(); }; } }");
        rejects(file,"class Demo { void work() { Object a=new Object() { Object value=fail(); }; } static Object fail() throws java.io.IOException {return null;} }");
        rejects(file,"class Demo { Object value=fail(); static Object fail() throws java.io.IOException {return null;} }");
        String text="class Demo { Object o=new Object(){ void work() { throw new java.io.IOException(); } }; }";
        assertTrue(fix(file,text).contains("work() throws java.io.IOException {"));
    }
    @Test public void missingOrResolvedDiagnosticAndCancellationLeaveSourcesUntouched()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() { throw new java.io.IOException(); } }";
        JavaAnalysis.Problem original;
        try(JavaAnalysis service=service(file,text)){original=problem(service);Thread.currentThread().interrupt();try{service.addThrows(file,original.start,original.end,original.code,original.message);fail();}catch(InterruptedIOException expected){assertTrue(Thread.currentThread().isInterrupted());}finally{Thread.interrupted();}}
        try(JavaAnalysis service=service(file,text.replace("work() {","work() throws java.io.IOException {"))){try{service.addThrows(file,original.start,original.end,original.code,original.message);fail();}catch(IOException expected){}}
        assertFalse(file.exists());
    }
}
