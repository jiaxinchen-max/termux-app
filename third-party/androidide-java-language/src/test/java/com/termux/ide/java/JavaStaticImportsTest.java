package com.termux.ide.java;

import java.io.File;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class JavaStaticImportsTest {
    private static final String HELPERS = "package fixtures; public class Helpers {"
        + " public static int exact(int n){return n;} public static final int EXACT=1;"
        + " private static int hidden(int n){return n;} public int instance(int n){return n;}"
        + " public static class Nested { public static int nested(int n){return n;} } }";
    private static final String OTHER = "package other; public class Other { public static int exact(String s){return 0;} }";

    private List<JavaAnalysis.Item> choices(String expression, String name) throws Exception {
        File file = new File("/test/p/Use.java");
        String source = "package p;\r\n/** Keep this comment. */\r\nclass Use { int run(){ return " + expression + "; } }";
        try (JavaAnalysis analysis = new JavaAnalysis(List.of(
                new JavaAnalysis.Input(file, source),
                new JavaAnalysis.Input(new File("/test/fixtures/Helpers.java"), HELPERS),
                new JavaAnalysis.Input(new File("/test/other/Other.java"), OTHER)),
                List.of(), List.of(), "17", false)) {
            JavaAnalysis.Problem problem = analysis.diagnostics().stream()
                .filter(p -> p.start == source.indexOf(name) && p.severity.equals("ERROR")).findFirst().orElseThrow();
            return analysis.addImport(file, problem.start, problem.end, problem.code, true);
        }
    }

    @Test public void importsOnlyApplicableOverloadsAndPreservesNewline() throws Exception {
        List<JavaAnalysis.Item> items = choices("exact(1)", "exact");
        assertEquals(1, items.size());
        JavaAnalysis.ImportEdit edit = items.get(0).importEdit;
        assertTrue(edit.staticImport);
        assertEquals("fixtures.Helpers.exact", edit.name);
        assertEquals("\r\nimport static fixtures.Helpers.exact;\r\n\r\n", edit.text);
        assertEquals("package p;".length(), edit.offset);
    }

    @Test public void includesStaticFieldsAndNestedOwners() throws Exception {
        assertEquals("fixtures.Helpers.EXACT", choices("EXACT", "EXACT").get(0).importEdit.name);
        assertEquals("fixtures.Helpers.Nested.nested", choices("nested(1)", "nested").get(0).importEdit.name);
    }

    @Test public void findsPlatformStaticMethodsAndRejectsInstanceAndPrivateMembers() throws Exception {
        assertTrue(choices("requireNonNull(\"ok\").length()", "requireNonNull").stream()
            .anyMatch(item -> item.importEdit.name.equals("java.util.Objects.requireNonNull")));
        assertTrue(choices("hidden(1)", "hidden").isEmpty());
        assertTrue(choices("instance(1)", "instance").isEmpty());
    }
}
