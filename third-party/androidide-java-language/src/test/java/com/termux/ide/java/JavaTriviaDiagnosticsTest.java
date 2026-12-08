package com.termux.ide.java;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.jar.JarOutputStream;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaTriviaDiagnosticsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private static final File DOCUMENT = new File("/test/probe/Use.java");
    private static final String SOURCE = "package probe;\r\n// 😀\r\nclass Use {\r\n    int n = missing;\r\n}\r\n";
    private static final String EDITED = "\r\n" + SOURCE.replace("    int", "\r\n\t\tint").replace("n = ", "n    =   ");

    private static List<JavaAnalysis.Input> input(String text) throws IOException {
        return List.of(new JavaAnalysis.Input(DOCUMENT, text));
    }

    @Test public void relocatedDiagnosticsMatchColdJavacAfterSeparateWhitespaceEdits() throws Exception {
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            try (JavaCompilationCache.Lease before = cache.borrow("scope", input(SOURCE), List.of(), List.of(), "17", false)) {
                assertFalse(before.hit);
            }
            List<JavaAnalysis.Problem> relocated = cache.whitespaceDiagnostics("scope", input(EDITED),
                List.of(), List.of(), DOCUMENT, true, true);
            assertNotNull(relocated);
            try (JavaAnalysis fresh = new JavaAnalysis(input(EDITED), List.of(), List.of(), "17", false)) {
                List<JavaAnalysis.Problem> cold = fresh.diagnostics(DOCUMENT, true, true);
                assertEquals(cold.size(), relocated.size());
                assertFalse(cold.isEmpty());
                for (int i = 0; i < cold.size(); i++) {
                    JavaAnalysis.Problem expected = cold.get(i), actual = relocated.get(i);
                    assertEquals(expected.toString(), actual.toString());
                    assertEquals(expected.file, actual.file);
                    assertEquals(expected.start, actual.start);
                    assertEquals(expected.end, actual.end);
                    assertEquals(expected.line, actual.line);
                    assertEquals(expected.column, actual.column);
                }
            }
            try (JavaCompilationCache.Lease original = cache.borrow("scope", input(SOURCE), List.of(), List.of(), "17", false)) {
                assertTrue(original.hit);
            }
            String fix = EDITED.replace("missing", "1");
            assertNull(cache.whitespaceDiagnostics("scope", input(fix), List.of(), List.of(), DOCUMENT, true, true));
            try (JavaCompilationCache.Lease changed = cache.borrow("scope", input(fix), List.of(), List.of(), "17", false)) {
                assertFalse(changed.hit);
                assertTrue(changed.compiler.diagnostics().isEmpty());
            }
        }
    }

    @Test public void rejectsChangedCommentsLiteralsTokensAndClasspath() throws Exception {
        assertNull(JavaTriviaEdit.between("class A { String s=\"a b\"; }",
            "class A { String s=\"a  b\"; }"));
        assertNull(JavaTriviaEdit.between("/** A */ class A {}", "/**  A */ class A {}"));
        assertNull(JavaTriviaEdit.between("class A {}", "class B {}"));
        File jar = temporary.newFile("classpath.jar");
        try (JarOutputStream stream = new JarOutputStream(new FileOutputStream(jar))) { }
        List<File> classpath = List.of(jar);
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            try (JavaCompilationCache.Lease before = cache.borrow("scope", input(SOURCE), classpath, List.of(), "17", false)) {
                assertFalse(before.hit);
            }
            assertNotNull(cache.whitespaceDiagnostics("scope", input(EDITED), classpath, List.of(), DOCUMENT, false, false));
            Files.setLastModifiedTime(jar.toPath(), FileTime.fromMillis(jar.lastModified() - 5000));
            assertNull(cache.whitespaceDiagnostics("scope", input(EDITED), classpath, List.of(), DOCUMENT, false, false));
        }
    }
}
