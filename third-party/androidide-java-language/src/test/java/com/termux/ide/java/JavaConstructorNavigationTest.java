package com.termux.ide.java;

import java.io.File;
import java.util.Collections;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaConstructorNavigationTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void resolvesConstructionKeywordsReferencesAndOverloadDeclarations() throws Exception {
        String source = "class Demo { Demo() {} Demo(int value) {} "
            + "java.util.function.Supplier<Demo> zero = Demo::new; "
            + "java.util.function.IntFunction<Demo> one = Demo::new; "
            + "Demo fromCall = new Demo(1); }";
        File file = new File(temporary.newFolder(), "Demo.java");
        try (JavaAnalysis analysis = analyze(file, source)) {
            assertDeclaration(source, analysis.definition(file, source.indexOf("Demo::new") + 7), "Demo()");
            assertDeclaration(source, analysis.definition(file, source.lastIndexOf("Demo::new") + 7), "Demo(int value)");
            assertDeclaration(source, analysis.definition(file, source.indexOf("new Demo") + 1), "Demo(int value)");
            int declaration = source.indexOf("Demo(int") + 1;
            assertDeclaration(source, analysis.definition(file, declaration), "Demo(int value)");
            List<JavaAnalysis.Location> references = analysis.references(file, declaration);
            assertEquals(2, references.size());
            java.util.Set<String> expressions = new java.util.HashSet<>();
            for (JavaAnalysis.Location reference : references) {
                assertTrue(reference.start + ":" + reference.end, reference.start >= 0 && reference.end > reference.start);
                expressions.add(source.substring((int)reference.start, (int)reference.end));
            }
            assertEquals(java.util.Set.of("Demo::new", "new Demo(1)"), expressions);
        }
    }

    @Test public void implicitConstructorRevealsItsClass() throws Exception {
        String source = "class Implicit {} class Use { Implicit value = new Implicit(); }";
        File file = new File(temporary.newFolder(), "Use.java");
        try (JavaAnalysis analysis = analyze(file, source)) {
            assertDeclaration(source, analysis.definition(file, source.indexOf("new Implicit") + 1), "class Implicit");
        }
    }

    private static JavaAnalysis analyze(File file, String text) throws Exception {
        return new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(file, text)),
            Collections.emptyList(), Collections.emptyList(), "17", false);
    }
    private static void assertDeclaration(String text, List<JavaAnalysis.Location> definitions, String expected) {
        assertEquals(1, definitions.size());
        JavaAnalysis.Location definition = definitions.get(0);
        assertTrue(text.substring((int)definition.start, (int)definition.end).contains(expected));
    }
}
