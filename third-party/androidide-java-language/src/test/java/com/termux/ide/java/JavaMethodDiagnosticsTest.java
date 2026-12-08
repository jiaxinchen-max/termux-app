package com.termux.ide.java;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaMethodDiagnosticsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private static final List<File> NO_PATHS = List.of();

    @Test public void editsOnlySelectedMethodAndMatchesColdCompilerWithHints() throws Exception {
        File source = temporary.newFile("Draft.java");
        String old = "import java.io.IOException;\r\nclass Draft {\r\n"
            + "\tprivate int before() { return 31; }\r\n"
            + "\tint edit(int arg) throws IOException { return arg + 2; }\r\n"
            + "\tprivate int later() { String idle = \"😺\"; return 37; }\r\n}";
        List<JavaAnalysis.Input> initial = inputs(source, old);
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, initial, NO_PATHS);
            String invalid = old.replace("return arg + 2;", "String local = \"😺\";\r\n\t\treturn arg + local;");
            List<JavaAnalysis.Problem> error = compare(cache, source, invalid, inputs(source, invalid));
            assertTrue(error.stream().anyMatch(p -> p.severity.equals("ERROR")));
            String repaired = old.replace("return arg + 2;", "int local = 4;\r\n\t\treturn arg * local;");
            List<JavaAnalysis.Problem> clean = compare(cache, source, repaired, inputs(source, repaired));
            assertFalse(JavaMethodDiagnostics.hasErrors(clean));
            assertTrue(clean.stream().anyMatch(p -> p.code.startsWith("ide.java.unused.")));
            String flow = old.replace("return arg + 2;", "int missing;\r\n\t\treturn missing;");
            assertTrue(compare(cache, source, flow, inputs(source, flow)).stream()
                .anyMatch(p -> p.code.equals("compiler.err.var.might.not.have.been.initialized")));
            String throwsChecked = old.replace("return arg + 2;", "throw new IOException(\"io\");");
            assertFalse(compare(cache, source, throwsChecked, inputs(source, throwsChecked)).stream()
                .anyMatch(p -> p.code.equals(JavaUnusedThrows.CODE)));
            try (JavaCompilationCache.Lease semantic = cache.borrow("model", inputs(source, throwsChecked), NO_PATHS, NO_PATHS, "17", false)) {
                assertFalse("A diagnostic-only AST escaped to the ordinary compiler lease", semantic.hit);
                assertFalse(semantic.compiler.isMethodSnapshot());
            }
        }
    }

    @Test public void retainsOtherMethodsWarningsAndImportsAcrossBodyEdits() throws Exception {
        File source = temporary.newFile("Draft.java"), peer = temporary.newFile("Peer.java");
        JavaAnalysis.Input side = new JavaAnalysis.Input(peer, "class Peer { @Deprecated static int old() { return 1; } }");
        String initial = "class Draft { int edit() { return 9; } int oldApi() { return Peer.old(); } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, List.of(new JavaAnalysis.Input(source, initial), side), NO_PATHS);
            String changed = initial.replace("return 9;", "int now = 11;\n\treturn now;");
            List<JavaAnalysis.Problem> result = compare(cache, source, changed, List.of(new JavaAnalysis.Input(source, changed), side));
            assertTrue(result.stream().anyMatch(p -> p.code.contains("deprecated")));
        }
    }

    @Test public void classpathOtherDraftAndSignatureChangesFallBack() throws Exception {
        File source = temporary.newFile("Draft.java"), peer = temporary.newFile("Peer.java"), marker = temporary.newFile("input.jar");
        String original = "class Draft { int edit() { return Peer.value; } }";
        JavaAnalysis.Input side = new JavaAnalysis.Input(peer, "class Peer { static int value; }");
        List<JavaAnalysis.Input> starting = List.of(new JavaAnalysis.Input(source, original), side);
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, starting, NO_PATHS);
            assertNull(cache.methodDiagnostics("model", List.of(starting.get(0),
                new JavaAnalysis.Input(peer, "class Peer { static String value; }")), NO_PATHS, NO_PATHS, source, true, true));
            assertNull(cache.methodDiagnostics("model", List.of(
                new JavaAnalysis.Input(source, original.replace("int edit()", "long edit()")), side), NO_PATHS, NO_PATHS, source, true, true));
            warm(cache, starting, NO_PATHS);
            assertNull(cache.methodDiagnostics("model", List.of(new JavaAnalysis.Input(source, original.replace("Peer.value", "1")), side),
                List.of(marker), NO_PATHS, source, true, true));
        }
    }

    @Test public void parserFailureAndLocalClassEditsCannotLeakCompilerState() throws Exception {
        File source = temporary.newFile("Draft.java");
        String original = "class Draft { int edit() { return 3; } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            for (String body : List.of("return \"unterminated;", "return new Object() { int value = 4; }.value;")) {
                warm(cache, inputs(source, original), NO_PATHS);
                List<JavaAnalysis.Input> draft = inputs(source, original.replace("return 3;", body));
                assertNull(cache.methodDiagnostics("model", draft, NO_PATHS, NO_PATHS, source, true, true));
                try (JavaCompilationCache.Lease lease = cache.borrow("model", draft, NO_PATHS, NO_PATHS, "17", false);
                     JavaAnalysis cold = new JavaAnalysis(draft, NO_PATHS, NO_PATHS, "17", false)) {
                    assertFalse(lease.hit);
                    assertEquals(normalized(cold.diagnostics(source, true, true)), normalized(lease.compiler.diagnostics(source, true, true)));
                }
            }
        }
    }

    @Test public void boundedParserDiagnosticsKeepThePreviousMethodForTheRepair() throws Exception {
        File source = temporary.newFile("Draft.java");
        String original = "class Draft { int edit() { return 3; } int other() { return 8; } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, inputs(source, original), NO_PATHS);
            String broken = original.replace("return 3;", "int interim = ; return interim;");
            assertTrue(compare(cache, source, broken, inputs(source, broken)).stream()
                .anyMatch(p -> p.code.equals("compiler.err.illegal.start.of.expr")));
            String repaired = original.replace("return 3;", "int interim = 4; return interim;");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, repaired, inputs(source, repaired))));
        }
    }

    @Test public void constructorUsesClassFlowForBlankFinalsAndFallsBackOnDelegationChange() throws Exception {
        File source = temporary.newFile("Draft.java");
        String old = "class Draft { final int number; Draft(int input) { number = input; } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, inputs(source, old), NO_PATHS);
            String incomplete = old.replace("number = input;", "if (input > 0) number = input;");
            assertTrue(compare(cache, source, incomplete, inputs(source, incomplete)).stream()
                .anyMatch(p -> p.code.equals("compiler.err.var.might.not.have.been.initialized")));
            String repaired = old.replace("number = input;", "number = input + 1;");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, repaired, inputs(source, repaired))));
            String explicit = repaired.replace("{ number =", "{ super(); number =");
            assertNull(cache.methodDiagnostics("model", inputs(source, explicit), NO_PATHS, NO_PATHS, source, true, true));
        }
    }

    @Test public void explicitDelegationReusesTheSameTargetAndRejectsAChangedGraph() throws Exception {
        File source = temporary.newFile("Draft.java");
        String old = "class Parent { Parent(int input) {} Parent(String input) {} }\r\n"
            + "class Draft extends Parent { final int number;\r\n"
            + "\tDraft(int input) { super(input); number = input; }\r\n"
            + "\tDraft() { this(3); }\r\n}";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, inputs(source, old), NO_PATHS);
            String changed = old.replace("super(input)", "super(input + 1)");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, changed, inputs(source, changed))));
            String overload = old.replace("super(input)", "super(\"text\")");
            assertNull(cache.methodDiagnostics("model", inputs(source, overload), NO_PATHS, NO_PATHS, source, true, true));
            try (JavaCompilationCache.Lease next = cache.borrow("model", inputs(source, overload), NO_PATHS, NO_PATHS, "17", false)) {
                assertFalse("Changed delegation must discard the mutated tree", next.hit);
                assertFalse(JavaMethodDiagnostics.hasErrors(next.compiler.diagnostics(source, true, true)));
            }

            warm(cache, inputs(source, old), NO_PATHS);
            String chained = old.replace("this(3);", "this(4); int local = number;");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, chained, inputs(source, chained))));
            String cycle = old.replace("this(3);", "this();");
            assertNull(cache.methodDiagnostics("model", inputs(source, cycle), NO_PATHS, NO_PATHS, source, true, true));
            try (JavaCompilationCache.Lease next = cache.borrow("model", inputs(source, cycle), NO_PATHS, NO_PATHS, "17", false)) {
                assertFalse(next.hit);
                assertTrue(next.compiler.diagnostics(source, true, true).stream()
                    .anyMatch(p -> p.code.equals("compiler.err.recursive.ctor.invocation")));
            }
        }
    }

    @Test public void localClassInventoryCanChangeWithoutRenumberingOtherMethods() throws Exception {
        File source = temporary.newFile("Draft.java");
        String old = "class Draft { int edit() { return 3; } int other() { class Shared {} return 5; } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, inputs(source, old), NO_PATHS);
            String added = old.replace("return 3;", "class OnlyHere { int value() { return 7; } } return new OnlyHere().value();");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, added, inputs(source, added))));
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, old, inputs(source, old))));
            String collision = added.replace("OnlyHere", "Shared");
            assertNull(cache.methodDiagnostics("model", inputs(source, collision), NO_PATHS, NO_PATHS, source, true, true));
        }
    }

    @Test public void checksLambdaAndReentersTheExistingLocalClasses() throws Exception {
        File source = temporary.newFile("Draft.java");
        String old = "import java.util.function.IntUnaryOperator; class Draft { "
            + "int edit(int input) { class Local { int value() { return input + 4; } } "
            + "IntUnaryOperator op = number -> number + new Local().value(); return op.applyAsInt(input); } }";
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            warm(cache, inputs(source, old), NO_PATHS);
            String edited = old.replace("input + 4", "input * 10").replace("number +", "number -");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, edited, inputs(source, edited))));
            String wrong = edited.replace("number - new Local().value()", "number + String.valueOf(0)");
            assertTrue(JavaMethodDiagnostics.hasErrors(compare(cache, source, wrong, inputs(source, wrong))));
            String repaired = edited.replace("input * 10", "input - 2");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, repaired, inputs(source, repaired))));
            String renamed = repaired.replace("Local", "OtherLocal");
            assertFalse(JavaMethodDiagnostics.hasErrors(compare(cache, source, renamed, inputs(source, renamed))));
        }
    }

    @Test public void rpcCompletionAndDefinitionReuseOnlyTheEditedMethod() throws Exception {
        File root = temporary.newFolder(), file = new File(root, "Draft.java");
        JsonObject module = new JsonObject();
        JsonArray sources = new JsonArray();
        sources.add(root.getPath());
        module.add("sources", sources);
        module.add("classpaths", new JsonArray());
        module.add("bootClasspaths", new JsonArray());
        module.addProperty("sourceVersion", "17");
        module.addProperty("type", "Java");
        String original = "class Draft { int other() { return 7; } int edit() { int old = 5; return old; } }";
        String current = original.replace("int old = 5; return old;", "int newValue = other(); return newValue;");
        int use = current.lastIndexOf("newValue");
        ByteArrayOutputStream requests = new ByteArrayOutputStream();
        request(requests, module, file, "diagnostics", original, 0, 1, true);
        request(requests, module, file, "definition", current, use + 1, 2, true);
        request(requests, module, file, "complete", current, use + 4, 3, true);
        request(requests, module, file, "definition", current, current.indexOf("other()") + 2, 4, true);
        request(requests, module, file, "definition", current, use + 1, 5, false);
        request(requests, module, file, "complete", current, use + 4, 6, false);
        ByteArrayOutputStream responses = new ByteArrayOutputStream();
        Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
        ByteArrayInputStream stream = new ByteArrayInputStream(responses.toByteArray());
        result(stream);
        JsonObject definition = result(stream);
        JsonObject complete = result(stream);
        assertEquals("method-body", definition.get("semanticReuse").getAsString());
        assertEquals("method-body", complete.get("semanticReuse").getAsString());
        assertFalse(result(stream).get("compilationCacheHit").getAsBoolean());
        JsonArray locations = definition.getAsJsonArray("locations");
        assertEquals(1, locations.size());
        assertTrue(current.substring(locations.get(0).getAsJsonObject().get("start").getAsInt(),
            locations.get(0).getAsJsonObject().get("end").getAsInt()).contains("int newValue"));
        assertEquals(result(stream).get("locations"), locations);
        assertTrue(complete.getAsJsonArray("completions").toString().contains("newValue"));
        assertEquals(result(stream).get("completions"), complete.get("completions"));
    }

    @Test public void rpcQueriesAnotherMethodInTheSameTypeAfterAnEditShiftsItsOffsets() throws Exception {
        File root = temporary.newFolder(), file = new File(root, "Draft.java");
        JsonObject module = new JsonObject();
        JsonArray sources = new JsonArray();
        sources.add(root.getPath());
        module.add("sources", sources);
        module.add("classpaths", new JsonArray());
        module.add("bootClasspaths", new JsonArray());
        module.addProperty("sourceVersion", "17");
        module.addProperty("type", "Java");
        String original = "class Draft { int edit() { return 3; } int other() { int next = 5; return next; } }";
        String current = original.replace("return 3;", "int expanded = 11; return expanded * 2;");
        int use = current.lastIndexOf("next");
        ByteArrayOutputStream requests = new ByteArrayOutputStream();
        request(requests, module, file, "diagnostics", original, 0, 1, true);
        request(requests, module, file, "definition", current, use + 1, 2, true);
        request(requests, module, file, "complete", current, use + 2, 3, true);
        request(requests, module, file, "definition", current, use + 1, 4, false);
        request(requests, module, file, "complete", current, use + 2, 5, false);
        ByteArrayOutputStream responses = new ByteArrayOutputStream();
        Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
        ByteArrayInputStream stream = new ByteArrayInputStream(responses.toByteArray());
        result(stream);
        JsonObject definition = result(stream), complete = result(stream);
        assertEquals("method-body", definition.get("semanticReuse").getAsString());
        assertEquals("method-body", complete.get("semanticReuse").getAsString());
        JsonArray locations = definition.getAsJsonArray("locations");
        assertEquals(1, locations.size());
        assertTrue(current.substring(locations.get(0).getAsJsonObject().get("start").getAsInt(),
            locations.get(0).getAsJsonObject().get("end").getAsInt()).contains("int next"));
        assertEquals(result(stream).get("locations"), locations);
        assertTrue(complete.getAsJsonArray("completions").toString().contains("next"));
        assertEquals(result(stream).get("completions"), complete.get("completions"));
    }

    private static void request(ByteArrayOutputStream frames, JsonObject module, File file, String method,
            String text, int offset, int version, boolean reuse) throws Exception {
        JsonObject params = new JsonObject();
        params.add("module", module);
        params.addProperty("file", file.getPath());
        params.addProperty("projectIdentity", "method-query");
        params.addProperty("text", text);
        params.addProperty("offset", offset);
        params.addProperty("version", version);
        params.addProperty("reuseCompiler", reuse);
        JsonObject request = new JsonObject();
        request.addProperty("id", version);
        request.addProperty("method", "language/" + method);
        request.add("params", params);
        Main.writeFrame(frames, request.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject result(ByteArrayInputStream frames) throws Exception {
        JsonObject response = JsonParser.parseString(new String(Main.readFrame(frames), StandardCharsets.UTF_8)).getAsJsonObject();
        assertFalse(response.toString(), response.has("error"));
        return response.getAsJsonObject("result");
    }

    private static List<JavaAnalysis.Input> inputs(File source, String text) throws java.io.IOException {
        return List.of(new JavaAnalysis.Input(source, text));
    }

    private static void warm(JavaCompilationCache cache, List<JavaAnalysis.Input> inputs, List<File> classpath) throws Exception {
        try (JavaCompilationCache.Lease lease = cache.borrow("model", inputs, classpath, NO_PATHS, "17", false)) {
            assertFalse(JavaMethodDiagnostics.hasErrors(lease.compiler.diagnostics()));
        }
    }

    private static List<JavaAnalysis.Problem> compare(JavaCompilationCache cache, File file, String draft,
            List<JavaAnalysis.Input> inputs) throws Exception {
        List<JavaAnalysis.Problem> result = cache.methodDiagnostics("model", inputs, NO_PATHS, NO_PATHS, file, true, true);
        assertNotNull("Full compilation for " + draft, result);
        try (JavaAnalysis cold = new JavaAnalysis(inputs, NO_PATHS, NO_PATHS, "17", false)) {
            assertEquals(normalized(cold.diagnostics(file, true, true)), normalized(result));
        }
        return result;
    }

    private static List<String> normalized(List<JavaAnalysis.Problem> problems) {
        Gson gson = new Gson();
        return problems.stream().map(gson::toJson).sorted().collect(Collectors.toList());
    }
}
