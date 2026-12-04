package com.termux.ide.java;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaAnalysisTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private JavaAnalysis analysis(JavaAnalysis.Input... inputs) throws Exception {
        return new JavaAnalysis(Arrays.asList(inputs), Collections.emptyList(), Collections.emptyList(), "17", false);
    }
    @Test public void compilerResolvesOverloadsAcrossSourceModulesAndReferencesUseSymbolIdentity() throws Exception {
        File root = temporary.newFolder(), api = new File(root, "library/Api.java"), app = new File(root, "app/Use.java");
        String library = "package library; public class Api { public int value(int n) {return n;} public String value(String s) {return s;} }";
        String source = "package app; import library.Api; public class Use { int run() { Api api = new Api(); return api.value(42); } String other(){return new Api().value(\"x\");} }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(api, library), new JavaAnalysis.Input(app, source))) {
            List<JavaAnalysis.Location> definition = service.definition(app, source.indexOf("value(42)") + 2);
            assertEquals(1, definition.size()); assertEquals(api.getCanonicalPath(), definition.get(0).file);
            String declaration = library.substring((int) definition.get(0).start, (int) definition.get(0).end);
            assertTrue(declaration, declaration.contains("value(int n)"));
            List<JavaAnalysis.Location> references = service.references(app, source.indexOf("value(42)") + 2);
            assertEquals(1, references.size()); assertEquals(app.getCanonicalPath(), references.get(0).file);
            List<JavaAnalysis.Signature> signatures = service.signatures(app, source.indexOf("42") + 1);
            assertEquals(2, signatures.size()); assertTrue(signatures.get(0).label.contains("value(int)"));
            assertTrue(signatures.get(0).active); assertFalse(signatures.get(1).active);
            assertEquals(0, signatures.get(0).activeParameter);
            assertFalse(service.diagnostics().toString(), service.diagnostics().stream().anyMatch(p -> p.severity.equals("ERROR")));
        }
    }
    @Test public void completionHandlesDefaultSwitchAndDefinitionIgnoresWhitespace() throws Exception {
        File file = new File(temporary.newFolder(), "Demo.java");
        String source = "class Demo { void method(int i){ switch(i){ default: break; } String text=\"\"; text.sub; } }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(file, source))) {
            assertTrue(service.complete(file, source.indexOf("text.sub") + 8).stream().anyMatch(item -> item.name.equals("substring")));
            assertTrue(service.definition(file, source.indexOf("switch") - 1).isEmpty());
        }
    }
    @Test public void genericCompletionSubstitutesTypeArgumentsAndSupportsTypeVariableBounds() throws Exception {
        File file = new File(temporary.newFolder(), "Demo.java");
        String source = "class Demo<T extends CharSequence> { void method(java.util.List<String> list, T text){ list.ge; text.len; } }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(file, source))) {
            assertTrue(service.complete(file, source.indexOf("list.ge") + 7).stream()
                .anyMatch(item -> item.name.equals("get") && item.detail.contains("java.lang.String")));
            assertTrue(service.complete(file, source.indexOf("text.len") + 8).stream().anyMatch(item -> item.name.equals("length")));
        }
    }
    @Test public void staticScopeCompletionKeepsLocalsAndExcludesInstanceMembers() throws Exception {
        File file = new File(temporary.newFolder(), "Demo.java");
        String source = "class Demo { int field; static int factory; static void method(){ int first=0; fi; } }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(file, source))) {
            List<String> names = service.complete(file, source.indexOf("fi;") + 2).stream().map(item -> item.name).collect(Collectors.toList());
            assertTrue(names.toString(), names.contains("first")); assertFalse(names.toString(), names.contains("field"));
        }
    }
    @Test public void completionUsesAttributedReceiverAndFiltersPrivateAndInstanceMembers() throws Exception {
        File root = temporary.newFolder(), api = new File(root, "Api.java"), app = new File(root, "Use.java");
        String library = "package example; public class Api { public void transmit(){} private void trap(){} public static void trace(){} }";
        String source = "package example; class Use { void run(){ Api api=new Api(); api.tr; } }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(api, library), new JavaAnalysis.Input(app, source))) {
            List<String> names = service.complete(app, source.indexOf("api.tr") + 6).stream().map(i -> i.name).collect(Collectors.toList());
            assertTrue(names.toString(), names.contains("transmit")); assertTrue(names.contains("trace")); assertFalse(names.contains("trap"));
        }
        String staticSource = source.replace("api.tr;", "Api.tr;");
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(api, library), new JavaAnalysis.Input(app, staticSource))) {
            List<String> names = service.complete(app, staticSource.indexOf("Api.tr") + 6).stream().map(i -> i.name).collect(Collectors.toList());
            assertEquals(Collections.singletonList("trace"), names);
        }
    }
    @Test public void diagnosticsAnalyzeUnsavedDocumentAndNeverRunAnnotationProcessingOrEmitClasses() throws Exception {
        File root = temporary.newFolder(), file = new File(root, "Demo.java");
        String source = "class Demo { int number = \"not an int\"; }";
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(file, source))) {
            List<JavaAnalysis.Problem> problems = service.diagnostics();
            assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.severity.equals("ERROR") && p.message.contains("cannot be converted to int")));
            assertTrue(problems.stream().filter(p -> p.severity.equals("ERROR")).allMatch(p -> p.start >= 0 && p.end > p.start));
        }
        assertEquals(0, Objects.requireNonNull(root.list()).length);
        try (JavaAnalysis service = analysis(new JavaAnalysis.Input(file, source.replace("\"not an int\"", "42")))) {
            assertFalse(service.diagnostics().stream().anyMatch(p -> p.severity.equals("ERROR")));
        }
    }
    @Test public void androidAnalysisUsesActualPlatformInsteadOfHostJdkClasses() throws Exception {
        org.junit.Assume.assumeTrue(System.getProperty("ide.android.jar") != null);
        File platform = new File(System.getProperty("ide.android.jar")); assertTrue(platform.isFile());
        File file = new File(temporary.newFolder(), "MainActivity.java");
        String source = "package example; public class MainActivity extends android.app.Activity { android.view.View view; }";
        try (JavaAnalysis service = new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(file, source)),
                Collections.emptyList(), Collections.singletonList(platform), "1.8", true)) {
            assertFalse(service.diagnostics().stream().map(p -> p.message).collect(Collectors.joining("\n")),
                service.diagnostics().stream().anyMatch(p -> p.severity.equals("ERROR")));
        }
    }
}
