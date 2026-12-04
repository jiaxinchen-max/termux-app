package com.termux.ui.ide;

import java.io.*;
import org.json.*;

/** A diagnostic identity for a new compiler pass; exception types never come from UI input. */
public final class IdeExceptionFix {
    private IdeExceptionFix() { }
    public static JSONObject forDiagnostic(JSONObject problem, File file, String text) throws IOException, JSONException {
        if (!"compiler.err.unreported.exception.need.to.catch.or.throw".equals(problem.optString("code"))
                || !"ERROR".equals(problem.optString("severity"))
                || !file.getCanonicalPath().equals(problem.optString("file"))) return null;
        long start=problem.optLong("start",-1),end=problem.optLong("end",-1);
        String message=problem.optString("message");
        if(start<0||end<start||end>text.length()||message.isEmpty()||message.length()>4096)return null;
        return new JSONObject().put("file",file.getCanonicalPath()).put("start",start).put("end",end)
            .put("code",problem.getString("code")).put("message",message);
    }
}
