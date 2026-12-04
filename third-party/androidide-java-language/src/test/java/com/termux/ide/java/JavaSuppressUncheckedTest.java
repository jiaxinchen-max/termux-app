package com.termux.ide.java;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaSuppressUncheckedTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String CALL="new java.util.ArrayList().add(1);";
    private JavaAnalysis service(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"8",false);}
    private JavaAnalysis.Problem warning(JavaAnalysis service){return service.diagnostics().stream().filter(p->JavaSuppressUnchecked.supports(p.code)).findFirst().orElseThrow(()->new AssertionError(service.diagnostics()));}
    private String fix(File file,String text)throws Exception{try(JavaAnalysis service=service(file,text)){JavaAnalysis.Problem p=warning(service);return service.suppressUnchecked(file,p.start,p.end,p.code,p.message);}}
    @Test public void addsQualifiedAnnotationAtMethodWithTabsCrLfAndJavadoc()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo {\r\n\t/** keep 😀 */\r\n\tvoid work() { "+CALL+" }\r\n}\r\n";
        String after=fix(file,text);assertEquals(text.replace("\tvoid work()","\t@java.lang.SuppressWarnings(\"unchecked\")\r\n\tvoid work()"),after);
        try(JavaAnalysis service=service(file,after)){assertTrue(service.diagnostics().toString(),service.diagnostics().stream().allMatch(p->p.code.equals("compiler.warn.source.no.bootclasspath")&&p.file.isEmpty()));}assertFalse(file.exists());
    }
    @Test public void mergesScalarNamedConstantAndKeepsOtherAnnotations()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        for(String value:new String[]{"\"deprecation\"","value = \"deprecation\"","value = NOTE"}) {
            String text="class Demo { static final String NOTE=\"deprecation\"; @Deprecated @SuppressWarnings("+value+") void work() { "+CALL+" } }";
            String after=fix(file,text);String expression=value.startsWith("value = ")?value.substring(8):value;
            assertEquals(text.replace(value+")",(value.startsWith("value = ")?"value = ":"")+"{"+expression+", \"unchecked\"})"),after);
        }
    }
    @Test public void appendsToArraysWithoutDroppingCommentsOrTrailingComma()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        for(String value:new String[]{"{\"deprecation\" /* ,keep */}","{\"deprecation\", /* keep */}","{/* keep */}","{\"deprecation\" // keep,\r\n}"}) {
            String text="class Demo { @java.lang.SuppressWarnings(value = "+value+") void work() { "+CALL+" } }";
            String after=fix(file,text);assertTrue(after,after.contains("\"unchecked\""));assertTrue(after,after.contains("keep"));
            try(JavaAnalysis service=service(file,after)){assertTrue(service.diagnostics().toString(),service.diagnostics().stream().allMatch(p->p.code.equals("compiler.warn.source.no.bootclasspath")&&p.file.isEmpty()));}
        }
    }
    @Test public void resolvesAnnotationSymbolAndDoesNotOverwriteCustomNamesake()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="@interface SuppressWarnings { String value(); } class Demo { @SuppressWarnings(\"custom\") void work() { "+CALL+" } }";
        String after=fix(file,text);assertTrue(after,after.contains("@java.lang.SuppressWarnings(\"unchecked\") @SuppressWarnings(\"custom\")"));
    }
    @Test public void supportsConstructorsAndLambdaMethodScopeButRejectsInitializers()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        for(String member:new String[]{"Demo() { "+CALL+" }","void work() { Runnable r=()->{ "+CALL+" }; }"})assertTrue(fix(file,"class Demo { "+member+" }").contains("@java.lang.SuppressWarnings(\"unchecked\") "+member));
        for(String member:new String[]{"{ "+CALL+" }","Object value=new java.util.ArrayList().set(0,1);"})try{fix(file,"class Demo { "+member+" }");fail();}catch(IOException expected){}
    }
    @Test public void rejectsForgedAndAlreadyResolvedDiagnostics()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() { "+CALL+" } }";JavaAnalysis.Problem original;
        try(JavaAnalysis service=service(file,text)) {
            original=warning(service);
            for(int v=0;v<4;v++)try{service.suppressUnchecked(file,v==0?original.start+1:original.start,v==1?original.end+1:original.end,v==2?"compiler.warn.other":original.code,v==3?"changed":original.message);fail();}catch(IOException expected){}
        }
        try(JavaAnalysis service=service(file,text.replace("void work()","@SuppressWarnings(\"unchecked\") void work()"))){try{service.suppressUnchecked(file,original.start,original.end,original.code,original.message);fail();}catch(IOException expected){}}
    }
    @Test public void allDraftsContributeAndOtherMethodsWarningsRemain()throws Exception {
        File dir=temporary.newFolder(),file=new File(dir,"Demo.java"),helper=new File(dir,"Helper.java");
        String text="class Demo { void first() { Helper.raw().add(1); } void other() { "+CALL+" } }";
        String other="class Helper { static java.util.List raw(){return null;} }";
        try(JavaAnalysis service=new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text),new JavaAnalysis.Input(helper,other)),List.of(),List.of(),"8",false)) {
            JavaAnalysis.Problem p=warning(service);String after=service.suppressUnchecked(file,p.start,p.end,p.code,p.message);
            assertTrue(after,after.contains("@java.lang.SuppressWarnings(\"unchecked\") void first()"));
            assertTrue(after.contains("void other() { "+CALL+" }"));
        }
        assertFalse(file.exists());assertFalse(helper.exists());
    }
    @Test public void capacityCancellationAndSharedErrorFixVerificationStayStrict()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { void work() { "+CALL+" } }";
        String full=text+" ".repeat(128*1024-text.length()-5);try{fix(file,full);fail();}catch(IOException expected){}
        try(JavaAnalysis service=service(file,text)) {
            JavaAnalysis.Problem p=warning(service);Thread.currentThread().interrupt();try{service.suppressUnchecked(file,p.start,p.end,p.code,p.message);fail();}catch(InterruptedIOException expected){assertTrue(Thread.currentThread().isInterrupted());}finally{Thread.interrupted();}
        }
        String throwing="class Demo { void work() { throw new java.io.IOException(); } }";
        try(JavaAnalysis service=service(file,throwing)){JavaAnalysis.Problem p=service.diagnostics().stream().filter(d->d.code.equals(JavaThrows.CODE)).findFirst().get();assertTrue(service.addThrows(file,p.start,p.end,p.code,p.message).contains("throws java.io.IOException"));}
    }
}
