package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import org.json.*;

/** AddImportAction adaptation: exact unresolved identifier and compiler-provided import edits. */
public final class IdeImportFix {
    public final int start, end;
    public final String name;
    public final boolean staticImport;
    private final String text;
    private final String diagnostic;
    private IdeImportFix(String text, int start, int end, JSONObject diagnostic, boolean staticImport) {
        this.text = text; this.start = start; this.end = end; name = text.substring(start, end);
        this.diagnostic = diagnostic.toString();
        this.staticImport = staticImport;
    }
    public static IdeImportFix forDiagnostic(JSONObject problem, File file, String text) throws IOException {
        return forDiagnostic(problem, file, text, false);
    }
    public static IdeImportFix forStaticDiagnostic(JSONObject problem, File file, String text) throws IOException {
        return forDiagnostic(problem, file, text, true);
    }
    private static IdeImportFix forDiagnostic(JSONObject problem, File file, String text, boolean staticImport) throws IOException {
        String code = problem.optString("code");
        if (!("compiler.err.cant.resolve.location".equals(code)
                || staticImport && "compiler.err.cant.resolve.location.args".equals(code))
                || !"ERROR".equals(problem.optString("severity"))
                || !file.getCanonicalPath().equals(problem.optString("file"))) return null;
        long from = problem.optLong("start", -1), to = problem.optLong("end", -1);
        if (from < 0 || to <= from || to > text.length()) return null;
        int start = (int)from, end = (int)to;
        if (!boundary(text, start) || !boundary(text, end)
                || start > 0 && Character.isJavaIdentifierPart(text.codePointBefore(start))
                || end < text.length() && Character.isJavaIdentifierPart(text.codePointAt(end))) return null;
        String name = text.substring(start, end);
        if (!Character.isJavaIdentifierStart(name.codePointAt(0))) return null;
        for (int i = 0; i < name.length();) {
            int point = name.codePointAt(i);
            if (!Character.isJavaIdentifierPart(point)) return null;
            i += Character.charCount(point);
        }
        return new IdeImportFix(text, start, end, problem, staticImport);
    }
    public String operation() { return staticImport ? "add-static-import" : "add-import"; }
    public JSONObject diagnostic() throws JSONException { return new JSONObject(diagnostic); }
    public boolean matches(String current) { return text.equals(current); }
    public List<IdeCompletionSnapshot.Edit> choices(IdeCompletionSnapshot snapshot, JSONObject result) throws IOException, JSONException {
        if (!matches(snapshot.sources.text) || snapshot.start != start || snapshot.end != end || snapshot.offset != end)
            throw new IOException("Diagnostic import target changed");
        List<IdeCompletionSnapshot.Edit> choices = new ArrayList<>();
        for (IdeCompletionSnapshot.Edit edit : snapshot.edits(result))
            if (edit.importOffset >= 0 && edit.name.equals(name)
                    && edit.importText.trim().startsWith("import static ") == staticImport) choices.add(edit);
        return Collections.unmodifiableList(choices);
    }
    private static boolean boundary(String text, int offset) {
        return !(offset > 0 && offset < text.length() && Character.isHighSurrogate(text.charAt(offset - 1))
            && Character.isLowSurrogate(text.charAt(offset)));
    }
}
