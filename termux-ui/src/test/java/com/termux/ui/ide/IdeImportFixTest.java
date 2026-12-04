package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeImportFixTest {
    private final File project = new File("/project"), file = new File(project, "Demo.java");
    private JSONObject problem(String text, String name) throws Exception {
        int start = text.indexOf(name);
        return new JSONObject().put("code", "compiler.err.cant.resolve.location").put("severity", "ERROR")
            .put("file", file.getCanonicalPath()).put("start", start).put("end", start + name.length());
    }
    private JSONObject choice(String name, String qualified, boolean imported) throws Exception {
        JSONObject item = new JSONObject().put("name", name).put("detail", qualified);
        if (imported) item.put("importEdit", new JSONObject().put("offset", 0).put("name", qualified)
            .put("text", "import " + qualified + ";\n\n"));
        return item;
    }
    @Test public void diagnosticsMustBelongToExactCurrentIdentifierAndSupportedCompilerCode() throws Exception {
        String text = "class Demo { Customer value; }"; JSONObject diagnostic = problem(text, "Customer");
        IdeImportFix fix = IdeImportFix.forDiagnostic(diagnostic, file, text);
        assertNotNull(fix); assertEquals("Customer", fix.name);
        assertNull(IdeImportFix.forDiagnostic(diagnostic.put("end", fix.end - 1), file, text));
        assertNull(IdeImportFix.forDiagnostic(problem(text, "Customer").put("file", "/other/Demo.java"), file, text));
        assertNull(IdeImportFix.forDiagnostic(problem(text, "Customer").put("code", "compiler.err.cant.resolve.location.args"), file, text));
        assertNull(IdeImportFix.forDiagnostic(problem(text, "Customer").put("severity", "WARNING"), file, text));
        assertNull(IdeImportFix.forDiagnostic(problem(text, "Customer").put("end", Long.MAX_VALUE), file, text));
        assertNotNull(IdeImportFix.forDiagnostic(problem("class Demo { C value; }", "C"), file, "class Demo { C value; }"));
    }
    @Test public void onlyExactUnresolvedNameWithNewImportCanBeSelected() throws Exception {
        String text = "class Demo { Customer value; }"; IdeImportFix fix = IdeImportFix.forDiagnostic(problem(text, "Customer"), file, text);
        IdeEditorSession session = new IdeEditorSession(); session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text));
        IdeCompletionSnapshot receipt = new IdeCompletionSnapshot(project, file, session, fix.end, false);
        JSONObject result = new JSONObject().put("completions", new JSONArray()
            .put(choice("Customer", "one.Customer", true)).put(choice("Customer", "two.Customer", true))
            .put(choice("CustomerFactory", "one.CustomerFactory", true)).put(choice("Customer", "app.Customer", false)));
        List<IdeCompletionSnapshot.Edit> fixes = fix.choices(receipt, result);
        assertEquals(2, fixes.size()); assertEquals("one.Customer", fixes.get(0).detail); assertEquals("two.Customer", fixes.get(1).detail);
        assertFalse(fix.matches(text + " "));
        session.documents.put("/project/Other.java", new IdeEditorSession.Document("class Other{}", ""));
        assertFalse(receipt.sources.matches(file, session));
    }
    @Test public void supplementaryIdentifierBoundariesAndEscapedSourceAreNotSpliced() throws Exception {
        String name = new String(Character.toChars(0x10400)) + "Type", text = "class Demo { " + name + " value; }";
        JSONObject diagnostic = problem(text, name); IdeImportFix fix = IdeImportFix.forDiagnostic(diagnostic, file, text);
        assertNotNull(fix); assertEquals(name, fix.name);
        assertNull(IdeImportFix.forDiagnostic(diagnostic.put("start", fix.start + 1), file, text));
        String escaped = "class Demo { " + ((char)92) + "u0043ustomer value; }";
        assertNull(IdeImportFix.forDiagnostic(problem(escaped, ((char)92) + "u0043ustomer"), file, escaped));
    }
    @Test public void oneCodePointUsesImmutableDiagnosticAndKeepsExactOnlyChoices() throws Exception {
        String name = new String(Character.toChars(0x10400)), text = "class Demo { " + name + " value; }";
        JSONObject diagnostic = problem(text, name);
        IdeImportFix fix = IdeImportFix.forDiagnostic(diagnostic, file, text); assertNotNull(fix);
        diagnostic.put("start", 0); assertEquals(text.indexOf(name), fix.diagnostic().getInt("start"));
        fix.diagnostic().put("start", 0); assertEquals(text.indexOf(name), fix.diagnostic().getInt("start"));
        IdeEditorSession session = new IdeEditorSession(); session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text));
        IdeCompletionSnapshot receipt = new IdeCompletionSnapshot(project, file, session, fix.end, false);
        List<IdeCompletionSnapshot.Edit> choices = fix.choices(receipt, new JSONObject().put("completions", new JSONArray()
            .put(choice(name, "one." + name, true)).put(choice(name + "Long", "two." + name + "Long", true))));
        assertEquals(1, choices.size()); assertEquals("one." + name, choices.get(0).detail);
    }
}
