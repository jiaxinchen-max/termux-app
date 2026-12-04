package com.termux.ui.ide;

import java.io.*;
import org.json.*;

/** Current-file advisory receipt; the optional compiler validates the actual declaration and edit. */
public final class IdeUnusedDeclarationFix {
    private IdeUnusedDeclarationFix() { }
    public static String operation(String code) {
        switch(code) {
            case "ide.java.unused.local": return "variable-to-statement";
            case "ide.java.unused.field": return "field-to-block";
            case "ide.java.unused.method": return "remove-method";
            case "ide.java.unused.class": return "remove-class";
            default: return null;
        }
    }
    public static JSONObject forDiagnostic(JSONObject problem,File file,String text)throws IOException,JSONException {
        if(operation(problem.optString("code"))==null||!"INFO".equals(problem.optString("severity"))
                ||!file.getCanonicalPath().equals(problem.optString("file")))return null;
        long start=problem.optLong("start",-1),end=problem.optLong("end",-1);String message=problem.optString("message");
        if(start<0||end<=start||end>text.length()||message.isEmpty()||message.length()>4096)return null;
        return new JSONObject().put("file",file.getCanonicalPath()).put("start",start).put("end",end)
            .put("code",problem.getString("code")).put("severity","INFO").put("message",message);
    }
}
