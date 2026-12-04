package com.termux.ui.ide;

import java.io.*;
import org.json.*;

public final class IdeMissingMethodFix {
    private IdeMissingMethodFix() { }
    public static JSONObject forDiagnostic(JSONObject problem,File file,String text)throws IOException,JSONException {
        if(!"compiler.err.cant.resolve.location.args".equals(problem.optString("code"))||!"ERROR".equals(problem.optString("severity"))
                ||!file.getCanonicalPath().equals(problem.optString("file")))return null;
        long start=problem.optLong("start",-1),end=problem.optLong("end",-1);String message=problem.optString("message");
        if(start<0||end<=start||end>text.length()||message.isEmpty()||message.length()>4096)return null;
        return new JSONObject().put("file",file.getCanonicalPath()).put("start",start).put("end",end)
            .put("code",problem.getString("code")).put("severity","ERROR").put("message",message);
    }
}
