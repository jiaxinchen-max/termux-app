package com.termux.ide.java;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.stream.Collectors;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaImportsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private JavaAnalysis service(String marked, String... peers) throws Exception {
        File dir = temporary.newFolder(); List<JavaAnalysis.Input> inputs = new ArrayList<>();
        inputs.add(new JavaAnalysis.Input(new File(dir, "Demo.java"), marked.replace("¦", "")));
        for (int i = 0; i < peers.length; i++) inputs.add(new JavaAnalysis.Input(new File(dir, "Peer"+i+".java"), peers[i]));
        return new JavaAnalysis(inputs, Collections.emptyList(), Collections.emptyList(), "17", false);
    }
    private List<JavaAnalysis.Item> complete(JavaAnalysis compiler, String marked) throws Exception {
        // The requested root is always first, independent of the temporary file's absolute name.
        java.lang.reflect.Field field = JavaAnalysis.class.getDeclaredField("roots"); field.setAccessible(true);
        openjdk.source.tree.CompilationUnitTree root = ((List<openjdk.source.tree.CompilationUnitTree>)field.get(compiler)).get(0);
        return compiler.complete(new File(root.getSourceFile().toUri()), marked.indexOf('¦'));
    }
    private List<JavaAnalysis.Item> items(String marked, String... peers) throws Exception {
        try (JavaAnalysis c = service(marked, peers)) { return complete(c, marked); }
    }
    private Set<String> names(List<JavaAnalysis.Item> items) { return items.stream().map(i -> i.name).collect(Collectors.toSet()); }
    @Test public void platformPackagesAndClassesAndMidTokenSuffix() throws Exception {
        assertTrue(names(items("import ja¦; class Demo{} ")).contains("java"));
        assertTrue(names(items("import java.ut¦Tail; class Demo{} ")).contains("util"));
        assertTrue(names(items("import java.util.Arr¦Tail; class Demo{} ")).contains("ArrayList"));
    }
    @Test public void sourcePackagesUseCompilerDeclarationsIncludingOtherDrafts() throws Exception {
        List<JavaAnalysis.Item> result = items("import project.lib.Ex¦; class Demo{}", "package project.lib; public class Extra {}");
        assertTrue(names(result).toString(), names(result).contains("Extra"));
        assertTrue(names(items("import pro¦; class Demo{}", "package project.lib; public class Extra {}")).contains("project"));
    }
    @Test public void staticMembersFilterInstanceAndPrivateAndMergeOverloads() throws Exception {
        String api="package lib; public class Api {public static void offer(){} public static void offer(int x){} private static void offLimits(){} public void offInstance(){} public static int offField; public static class OffType{} public class OffInner{}}";
        Set<String> result = names(items("import static lib.Api.off¦; class Demo{}", api));
        assertEquals(new HashSet<>(Arrays.asList("offer", "offField")), result);
        List<JavaAnalysis.Item> methods=items("import static java.lang.Math.ma¦; class Demo{}");
        assertEquals(1, methods.stream().filter(i -> i.name.equals("max")).count());
    }
    @Test public void normalImportsOfferNestedTypesButNotFieldsAndRespectAccessibility() throws Exception {
        String api="package lib; public class Api { public static class Visible{} private static class Veiled{} public class ValidInner{} public static int Value; }";
        Set<String> result=names(items("import lib.Api.V¦; class Demo{}",api));
        assertEquals(new HashSet<>(Arrays.asList("Visible","ValidInner")),result);
        assertTrue(items("import lib.Hidden¦; class Demo{}", "package lib; class Hidden{}").isEmpty());
    }
    @Test public void commentsAndCompleteStatementsDoNotLeakScopeCandidates() throws Exception {
        assertTrue(items("import java./* util¦ */util.List; class Demo{}").isEmpty());
        assertTrue(names(items("import java./* why */ut¦; class Demo{}")).contains("util"));
        assertTrue(items("// import java.ut¦\nclass Demo{}").isEmpty());
        assertTrue(items("class Demo {String s=\"import java.ut¦\";}").isEmpty());
    }
    @Test public void unimportedPlatformTypeGetsHeaderEditAndAlreadyImportedTypeDoesNot() throws Exception {
        JavaAnalysis.Item candidate=items("/** doc */\nclass Demo { Arr¦ value; }").stream().filter(i->i.name.equals("ArrayList")).findFirst().get();
        assertNotNull(candidate.importEdit); assertEquals("java.util.ArrayList",candidate.importEdit.name);
        assertEquals(0,candidate.importEdit.offset); assertTrue(candidate.importEdit.text.startsWith("import java.util.ArrayList;"));
        for(JavaAnalysis.Item item:items("import java.util.ArrayList; class Demo { Arr¦ value; }"))
            if(item.name.equals("ArrayList"))assertNull(item.importEdit);
    }
    @Test public void headerEditPreservesPackageAnnotationsLicenseJavaDocAndCrLf() throws Exception {
        String marked="/* license */\r\n@Deprecated package app; // package note\r\n/** class docs */\r\nclass Demo { Arr¦ value; }";
        JavaAnalysis.Item item=items(marked).stream().filter(i->i.name.equals("ArrayList")).findFirst().get();
        assertNotNull(item.importEdit); String before=marked.replace("¦","");
        String after=before.substring(0,item.importEdit.offset)+item.importEdit.text+before.substring(item.importEdit.offset);
        assertTrue(after.startsWith("/* license */\r\n@Deprecated package app;"));
        assertTrue(after.contains("/** class docs */\r\nclass Demo"));
        assertFalse(item.importEdit.text.replace("\r\n","").contains("\n"));
        try(JavaAnalysis c=service(after.replace("Arr value","ArrayList value")+"¦")) {
            assertFalse(c.diagnostics().stream().anyMatch(p->p.message.contains("cannot find symbol")));
        }
    }
    @Test public void competingExplicitImportsAndEnclosingTypesAreNotRebound() throws Exception {
        assertFalse(names(items("import java.awt.List; class Demo { Lis¦ x; }")).contains("List")
            && items("import java.awt.List; class Demo { Lis¦ x; }").stream().anyMatch(i->i.name.equals("List")&&i.importEdit!=null));
        assertFalse(items("class Demo {class ArrayList{} Arr¦ x;}").stream().anyMatch(i->i.name.equals("ArrayList")&&i.importEdit!=null));
    }
    @Test public void twoPublicSourceClassesWithSameSimpleNameRemainSeparateChoices() throws Exception {
        List<JavaAnalysis.Item> result=items("class Demo { Cust¦ x; }", "package one; public class Customer{}", "package two; public class Customer{}");
        Set<String> imports=result.stream().filter(i->i.name.equals("Customer")).map(i->i.importEdit.name).collect(Collectors.toSet());
        assertEquals(new HashSet<>(Arrays.asList("one.Customer","two.Customer")),imports);
    }
    @Test public void wildcardImportsDoNotDuplicateAndCompetingOnDemandTypesGetExplicitImport() throws Exception {
        for(JavaAnalysis.Item item:items("import java.util.*; class Demo { Arr¦ x; }"))
            if(item.name.equals("ArrayList"))assertNull(item.importEdit);
        List<JavaAnalysis.Item> list=items("import java.util.*; import java.awt.*; class Demo { Lis¦ x; }");
        assertTrue(list.stream().anyMatch(i->i.name.equals("List")&&i.importEdit!=null&&i.importEdit.name.equals("java.util.List")));
        List<JavaAnalysis.Item> strings=items("import lib.*; class Demo { Str¦ x; }", "package lib; public class String{}");
        assertTrue(strings.stream().anyMatch(i->i.name.equals("String")&&i.importEdit!=null&&i.importEdit.name.equals("java.lang.String")));
    }
    @Test public void unnamedPackageCannotBeImportedIntoNamedPackageAndTypeParametersAreNotShadowed() throws Exception {
        assertFalse(names(items("package app; class Demo { Cust¦ x; }", "public class Customer{}")).contains("Customer"));
        assertFalse(items("class Demo<ArrayList> { Arr¦ x; }").stream().anyMatch(i->i.name.equals("ArrayList")&&i.importEdit!=null));
    }
    @Test public void jarTypesAreAvailableToImportAndAutomaticImport() throws Exception {
        File dir=temporary.newFolder(), source=new File(dir,"RemoteType.java"), out=new File(dir,"classes"); assertTrue(out.mkdir());
        Files.writeString(source.toPath(),"package dependency; public class RemoteType{} ");
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-d",out.getPath(),source.getPath()));
        File jar=new File(dir,"dependency.jar");
        try(JarOutputStream stream=new JarOutputStream(new FileOutputStream(jar))){stream.putNextEntry(new JarEntry("dependency/RemoteType.class"));stream.write(Files.readAllBytes(new File(out,"dependency/RemoteType.class").toPath()));stream.closeEntry();}
        File file=new File(dir,"Demo.java");String marked="class Demo { Rem¦ value; }";
        try(JavaAnalysis c=new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(file,marked.replace("¦",""))),Collections.singletonList(jar),Collections.emptyList(),"17",false)){
            assertTrue(c.complete(file,marked.indexOf('¦')).stream().anyMatch(i->i.name.equals("RemoteType")&&i.importEdit.name.equals("dependency.RemoteType")));
        }
    }
}
