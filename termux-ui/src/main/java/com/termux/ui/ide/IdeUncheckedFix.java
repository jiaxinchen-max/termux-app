package com.termux.ui.ide;

import java.io.*;
import org.json.*;

/** Pass only a current-file unchecked warning identity; the compiler revalidates it before editing. */
public final class IdeUncheckedFix {
    private IdeUncheckedFix() { }
    public static JSONObject forDiagnostic(JSONObject problem, File file, String text) throws IOException, JSONException {
        String severity=problem.optString("severity");
        if(!problem.optString("code").startsWith("compiler.warn.unchecked.")
                || !(severity.equals("WARNING")||severity.equals("MANDATORY_WARNING"))
                || !file.getCanonicalPath().equals(problem.optString("file")))return null;
        long start=problem.optLong("start",-1),end=problem.optLong("end",-1);
        String message=problem.optString("message");
        if(start<0||end<start||end>text.length()||message.isEmpty()||message.length()>4096)return null;
        return new JSONObject().put("file",file.getCanonicalPath()).put("start",start).put("end",end)
            .put("code",problem.getString("code")).put("message",message);
    }
}
