package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ImportActionsTest {
    private JsonObject call(String operation, String text) throws Exception {
        JsonObject request = new JsonObject(); request.addProperty("id", 1); request.addProperty("method", "language/" + operation);
        JsonObject params = new JsonObject(); params.addProperty("file", "/project/Demo.java"); params.addProperty("text", text);
        params.addProperty("version", 42); params.addProperty("projectIdentity", "without-model"); request.add("params", params);
        ByteArrayOutputStream input = new ByteArrayOutputStream(), output = new ByteArrayOutputStream();
        Main.writeFrame(input, request.toString().getBytes(StandardCharsets.UTF_8));
        Main.serve(new ByteArrayInputStream(input.toByteArray()), output);
        return JsonParser.parseString(new String(Main.readFrame(new ByteArrayInputStream(output.toByteArray())), StandardCharsets.UTF_8)).getAsJsonObject();
    }
    private String transform(String action, String source) throws Exception {
        JsonObject response = call(action, source); assertFalse(response.toString(), response.has("error"));
        JsonObject result = response.getAsJsonObject("result");
        assertEquals(42, result.get("version").getAsInt()); assertEquals("without-model", result.get("projectIdentity").getAsString());
        assertEquals("/project/Demo.java", result.get("file").getAsString()); return result.get("formatted").getAsString();
    }
    @Test public void sortingGroupsStaticAndAlphabetizesWithoutRemovingUnusedTypes() throws Exception {
        String source = "import java.util.Set;\nimport java.util.List;\nimport static java.lang.Math.max;\nclass Demo{}\n";
        String result = transform("sort-imports", source);
        assertTrue(result, result.contains("import static java.lang.Math.max;\n\nimport java.util.List;\nimport java.util.Set;"));
        assertTrue(result.endsWith("class Demo{}\n")); assertEquals(result, transform("sort-imports", result));
    }
    @Test public void sortingKeepsLicenseJavaDocBodyAndCrLf() throws Exception {
        String tail = "/** docs 😀 */\r\nclass Demo {  String x = \"unchanged\"; }\r\n";
        String source = "/* license */\r\npackage demo;\r\nimport java.util.Set;\r\nimport java.util.List;\r\n" + tail;
        String result = transform("sort-imports", source);
        assertTrue(result.startsWith("/* license */\r\npackage demo;")); assertTrue(result.endsWith(tail));
        assertFalse(result.replace("\r\n", "").contains("\n"));
    }
    @Test public void unusedRemovalUsesAstIdentifiersNotStringsOrOrdinaryComments() throws Exception {
        String source = "import java.util.List;\nimport java.util.Set;\nclass Demo { List<?> values; String text=\"Set\"; /* Set */ }\n";
        String result = transform("remove-unused-imports", source);
        assertTrue(result.contains("import java.util.List;")); assertFalse(result.contains("import java.util.Set;"));
        assertTrue(result.endsWith(source.substring(source.indexOf("class Demo"))));
    }
    @Test public void docReferencesAndWildcardImportsAreRetainedConservatively() throws Exception {
        String source = "import java.util.List;\nimport java.util.*;\nimport static java.lang.Math.*;\n/** {@link List} */ class Demo {}\n";
        String result = transform("remove-unused-imports", source);
        assertEquals(source, result);
    }
    @Test public void staticMembersAndMissingDependencyNamesRemainConservative() throws Exception {
        String source = "import static java.lang.Math.max;\nimport static java.lang.Math.min;\nimport missing.Dependency;\nclass Demo {Dependency x; int y=max(1,2);}\n";
        String result = transform("remove-unused-imports", source);
        assertTrue(result.contains("import static java.lang.Math.max;")); assertFalse(result.contains("import static java.lang.Math.min;"));
        assertTrue(result.contains("import missing.Dependency;"));
        assertEquals(result, transform("remove-unused-imports", result));
    }
    @Test public void samePackageAndJavaLangImportsAreRemovedButFalsePositiveNamesAreKept() throws Exception {
        String source = "package demo;\nimport java.lang.String;\nimport demo.Peer;\nimport java.util.List;\nclass Demo {String s; Peer p; int List; int value=List;}\n";
        String result = transform("remove-unused-imports", source);
        assertFalse(result.contains("import java.lang.String;")); assertFalse(result.contains("import demo.Peer;"));
        assertTrue(result.contains("import java.util.List;"));
        assertFalse(transform("remove-unused-imports", "import java.util.List; class Demo {int List;}").contains("import java.util.List;"));
    }
    @Test public void malformedInputAndSeparatedImportGroupsFailInsteadOfEditing() throws Exception {
        assertTrue(call("remove-unused-imports", "import java.util.List; class Demo { void x( }").has("error"));
        assertTrue(call("sort-imports", "import java.util.List;\n/* separator */\nimport java.util.Set;\nclass Demo {}").has("error"));
    }
    @Test public void emptyNoImportAndOversizedDocumentsAreHandledWithoutModuleData() throws Exception {
        for (String source : new String[]{"", "// 😀\nclass Demo {}\n"})
            for (String action : new String[]{"sort-imports", "remove-unused-imports"}) assertEquals(source, transform(action, source));
        assertTrue(call("sort-imports", " ".repeat(128 * 1024 + 1)).has("error"));
        assertTrue(call("remove-unused-imports", " ".repeat(128 * 1024 + 1)).has("error"));
    }
}
