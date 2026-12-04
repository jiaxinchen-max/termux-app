package com.termux.ide.java;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaSelectionTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private JavaAnalysis service(File file,String text)throws Exception{return new JavaAnalysis(List.of(new JavaAnalysis.Input(file,text)),List.of(),List.of(),"17",false);}
    private void range(String text,int start,int end,String expected)throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");
        try(JavaAnalysis service=service(file,text)){JavaSelection.Range result=service.expandSelection(file,start,end);assertEquals(expected,text.substring(result.start,result.end));assertTrue(result.start<=start&&result.end>=end);}
        assertFalse(file.exists());
    }
    @Test public void cursorExpandsThroughLiteralExpressionAndField()throws Exception {
        String text="class Demo { int n = 1 + 2; }";int at=text.indexOf("1");
        range(text,at,at,"1");range(text,at,at+1,"1 + 2");range(text,at,at+5,"int n = 1 + 2;");
    }
    @Test public void methodBodySelectsDeclarationInsteadOfSkippingItAcrossLines()throws Exception {
        String body="{\n    int n=1;\n  }",method="void work() "+body,text="class Demo {\n  "+method+"\n}\n";
        range(text,text.indexOf(body),text.indexOf(body)+body.length(),method);
        range("interface Demo { void work(); }",17,29,"interface Demo { void work(); }");
    }
    @Test public void tryAndFinallyBodiesExpandToWholeTry()throws Exception {
        String body="try { int n=1; } catch(RuntimeException e) { } finally { int x=2; }",text="class Demo { void work() { "+body+" } }";
        int base=text.indexOf(body);range(text,base+4,text.indexOf("} catch")+1,body);
        range(text,text.lastIndexOf("{ int x"),base+body.length(),body);
    }
    @Test public void topLevelClassAndPackageExpandToCompilationUnitThenStop()throws Exception {
        String header="package p;\n\n",type="class Demo {\n  int n;\n}",text=header+type+"\n// trailing\n";
        range(text,header.length(),header.length()+type.length(),header+type);
        range(text,0,"package p;".length(),header+type);
        range(text,0,header.length()+type.length(),header+type);
        range(text,0,text.length(),text);
    }
    @Test public void utf16CrLfAndMalformedOrMissingNodesStayBounded()throws Exception {
        String text="/*😀*/\r\nclass Demo{\r\n\tString s=\"😀\";\r\n}";int start=text.indexOf('"');range(text,start+1,start+1,"\"😀\"");
        String malformed="class Demo { void work(){ int x = ; }";File file=new File(temporary.newFolder(),"Demo.java");
        try(JavaAnalysis service=service(file,malformed)){JavaSelection.Range result=service.expandSelection(file,malformed.indexOf("x"),malformed.indexOf("x"));assertTrue(result.start>=0&&result.end<=malformed.length());}
        range("class Demo {}\n\n",15,15,"");
    }
    @Test public void rejectsReversedOutsideAndSplitSurrogateSelections()throws Exception {
        String text="class Demo { String s=\"😀\"; }";File file=new File(temporary.newFolder(),"Demo.java");
        try(JavaAnalysis service=service(file,text)){
            for(int[] value:new int[][]{{-1,0},{2,1},{0,text.length()+1},{text.indexOf("😀")+1,text.indexOf("😀")+1}})
                try{service.expandSelection(file,value[0],value[1]);fail(Arrays.toString(value));}catch(IOException expected){}
        }
    }
    @Test public void cancellationLeavesInterruptVisibleToCaller()throws Exception {
        String text="class Demo {int n;}";File file=new File(temporary.newFolder(),"Demo.java");
        try(JavaAnalysis service=service(file,text)){
            Thread.currentThread().interrupt();try{service.expandSelection(file,16,16);fail();}catch(InterruptedIOException expected){assertTrue(Thread.currentThread().isInterrupted());}finally{Thread.interrupted();}
        }
    }
}
