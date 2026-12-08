package com.termux.ide.java;

import java.io.File;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class JavaInlineStaticCompletionTest {
    private static final File USE = new File("/test/p/Use.java");
    private static final File TOOLS = new File("/test/dep/Tools.java");
    private static final String HELPERS = "package dep; public class Tools { "
        + "public static int rainbowMethod(int n){return n;} "
        + "public static final int RAINBOW_FIELD=1; private static int rainbowHidden(int n){return n;} "
        + "public int rainbowInstance(int n){return n;} }";

    private List<JavaAnalysis.Item> complete(String marked, boolean enabled) throws Exception {
        int offset = marked.indexOf('|');
        String source = marked.replace("|", "");
        try (JavaAnalysis analysis = new JavaAnalysis(
                List.of(new JavaAnalysis.Input(USE, source), new JavaAnalysis.Input(TOOLS, HELPERS)),
                List.of(), List.of(), "17", false)) {
            return analysis.complete(USE, offset, false, enabled, null);
        }
    }

    private static List<String> imports(List<JavaAnalysis.Item> items) {
        List<String> actual = new ArrayList<>();
        for (JavaAnalysis.Item item : items)
            if (item.importEdit != null && item.importEdit.staticImport) actual.add(item.importEdit.name);
        return actual;
    }

    @Test public void matchesProjectMethodAndFieldInUnqualifiedExpressions() throws Exception {
        String method = "package p;\r\nclass Use { int test() {return rainbowM|Tail(2);} }";
        List<JavaAnalysis.Item> items = complete(method, true);
        assertEquals(List.of("dep.Tools.rainbowMethod"), imports(items));
        JavaAnalysis.Item item = items.stream().filter(i -> i.importEdit != null && i.importEdit.staticImport).findFirst().orElseThrow();
        assertEquals("\r\nimport static dep.Tools.rainbowMethod;\r\n\r\n", item.importEdit.text);
        assertEquals(List.of("dep.Tools.RAINBOW_FIELD"),
            imports(complete("package p; class Use { int field = RAINBOW_F|; }", true)));
        assertTrue(imports(complete(method, false)).isEmpty());
    }

    @Test public void suppressesTypeReceiverAlreadyAvailableAndInaccessibleMatches() throws Exception {
        for (String expression : List.of("dep.Tools.rainbowM|(2)", "rainbowH|(2)", "rainbowI|(2)"))
            assertTrue(expression, imports(complete("package p; class Use {int run(){return " + expression + ";}}", true)).isEmpty());
        assertTrue(imports(complete("package p; class Use { RAINBOW_F| value; }", true)).isEmpty());
        assertTrue(imports(complete("package p; import static dep.Tools.*; class Use { int n = RAINBOW_F|; }", true)).isEmpty());
        assertTrue(imports(complete("package p; class Use { int RAINBOW_FIELD=1; int n = RAINBOW_F|; }", true)).isEmpty());
    }

    @Test public void matchesPlatformMethodsAndKeepsTheIndexAcrossDraftChanges() throws Exception {
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            String prefix = "package p; class Use { String run(){return ";
            List<JavaAnalysis.Input> first = List.of(new JavaAnalysis.Input(USE, prefix + "requireNonN(\"x\");} }"));
            List<JavaAnalysis.Input> second = List.of(new JavaAnalysis.Input(USE, prefix + "requireNonNu(\"x\");} }"));
            JavaStaticMemberIndex index;
            try (JavaCompilationCache.Lease lease = cache.borrow("module", first, List.of(), List.of(), "17", false)) {
                index = cache.staticMembers(lease);
                index.awaitReady(60, java.util.concurrent.TimeUnit.SECONDS);
                List<JavaAnalysis.Item> items = lease.compiler.complete(USE, prefix.length() + 11, false, true, index);
                assertTrue(imports(items).toString(), imports(items).contains("java.util.Objects.requireNonNull"));
            }
            try (JavaCompilationCache.Lease lease = cache.borrow("module", second, List.of(), List.of(), "17", false)) {
                assertFalse(lease.hit);
                assertSame(index, cache.staticMembers(lease));
            }
            try (JavaCompilationCache.Lease lease = cache.borrow("other-module", second, List.of(), List.of(), "17", false)) {
                assertNotSame(index, cache.staticMembers(lease));
                assertTrue(index.stopped());
            }
        }
    }
}
