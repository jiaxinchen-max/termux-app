package com.termux.ide.java;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.stream.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaExactImportsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private JavaAnalysis service(File file, String text, String... peers) throws Exception {
        List<JavaAnalysis.Input> inputs = new ArrayList<>(); inputs.add(new JavaAnalysis.Input(file, text));
        for (int i=0;i<peers.length;i++) {
            int at=peers[i].indexOf("public class ");
            String name=at<0?"Peer"+i:peers[i].substring(at+13).split("[ <{]",2)[0];
            inputs.add(new JavaAnalysis.Input(new File(new File(file.getParentFile(),"peer"+i),name+".java"),peers[i]));
        }
        return new JavaAnalysis(inputs,Collections.emptyList(),Collections.emptyList(),"17",false);
    }
    private List<JavaAnalysis.Item> fix(JavaAnalysis c,File file,String text,String name)throws Exception {
        int at=text.indexOf(name); return c.addImport(file,at,at+name.length(),"compiler.err.cant.resolve.location");
    }
    private Set<String> imports(List<JavaAnalysis.Item> items){return items.stream().map(i->i.importEdit.name).collect(Collectors.toSet());}
    @Test public void oneLetterGetsOnlyExactAccessibleTypesFromAllDrafts()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="package app; class Demo { C value; }";
        try(JavaAnalysis c=service(file,text,"package one; public class C{}","package two; public class C{}","package three; public class Customer{}","package hidden; class C{}")){
            assertEquals(new HashSet<>(Arrays.asList("one.C","two.C")),imports(fix(c,file,text,"C")));
            assertFalse(c.complete(file,text.indexOf("C")+1).stream().anyMatch(i->i.importEdit!=null));
        }
    }
    @Test public void supplementaryOneCodePointAndCrLfHeaderKeepExactRange()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String name=new String(Character.toChars(0x10400));
        String text="/* 😀 */\r\npackage app;\r\n/** docs */\r\nclass Demo { "+name+" value; }";
        try(JavaAnalysis c=service(file,text,"package lib; public class "+name+"{}")){
            JavaAnalysis.Item item=fix(c,file,text,name).get(0);assertEquals(name,item.name);assertEquals("lib."+name,item.importEdit.name);
            assertFalse(item.importEdit.text.replace("\r\n","").contains("\n"));assertTrue(text.substring(item.importEdit.offset).contains("/** docs */"));
            int at=text.indexOf(name);try{c.addImport(file,at+1,at+2,"compiler.err.cant.resolve.location");fail();}catch(IOException expected){}
        }
    }
    @Test public void staleAndResolvedDiagnosticsCannotRequestImports()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { C value; }";
        try(JavaAnalysis c=service(file,text,"package lib; public class C{}")){
            int at=text.indexOf('C');for(long[] range:new long[][]{{at,at+2},{-1,at+1},{at,Long.MAX_VALUE}}){try{c.addImport(file,range[0],range[1],"compiler.err.cant.resolve.location");fail();}catch(IOException expected){}}
            try{c.addImport(file,at,at+1,"compiler.err.cant.resolve.location.args");fail();}catch(IOException expected){}
        }
        String resolved="import lib.C; class Demo { C value; }";
        try(JavaAnalysis c=service(file,resolved,"package lib; public class C{}")){try{fix(c,file,resolved,"C value");fail();}catch(IOException expected){}}
    }
    @Test public void typeParametersAndExistingConflictsAreNeverRebound()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo<C> { C value; }";
        try(JavaAnalysis c=service(file,text,"package lib; public class C{}")){try{fix(c,file,text,"C>");fail();}catch(IOException expected){}}
        String hidden="import inaccessible.C; class Demo { C value; }";
        try(JavaAnalysis c=service(file,hidden,"package lib; public class C{}","package inaccessible; class C{}")){
            int at=hidden.lastIndexOf("C value");try{assertTrue(c.addImport(file,at,at+1,"compiler.err.cant.resolve.location").isEmpty());}catch(IOException expected){}
        }
    }
    @Test public void samePrefixCannotConsumeTheCandidateLimit()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { C value; }";List<String> peers=new ArrayList<>();
        peers.add("package lib; public class C{}");for(int i=0;i<1100;i++)peers.add("package lib; public class C"+i+"{}");
        try(JavaAnalysis c=service(file,text,peers.toArray(new String[0]))){assertEquals(Collections.singleton("lib.C"),imports(fix(c,file,text,"C")));}
    }
    @Test public void binaryOneLetterUsesTheSameInventoryAndAccessibility()throws Exception {
        File dir=temporary.newFolder(),source=new File(dir,"C.java"),out=new File(dir,"classes");assertTrue(out.mkdir());
        Files.write(source.toPath(),"package binary; public class C{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-d",out.getPath(),source.getPath()));File jar=new File(dir,"api.jar");
        try(JarOutputStream zip=new JarOutputStream(new FileOutputStream(jar))){zip.putNextEntry(new JarEntry("binary/C.class"));zip.write(Files.readAllBytes(new File(out,"binary/C.class").toPath()));zip.closeEntry();}
        File file=new File(dir,"Demo.java");String text="class Demo { C value; }";
        try(JavaAnalysis c=new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(file,text)),Collections.singletonList(jar),Collections.emptyList(),"17",false)){
            assertEquals(Collections.singleton("binary.C"),imports(fix(c,file,text,"C")));
        }
    }
    @Test public void noExactNameReturnsEmptyAndNeverExpandsPrefix()throws Exception {
        File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo { C value; }";
        try(JavaAnalysis c=service(file,text,"package lib; public class Customer{}")){assertTrue(fix(c,file,text,"C").isEmpty());}
    }
}
