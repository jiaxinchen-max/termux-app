package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.diagnostic.*;
import org.json.*;

/** Shared validation/mapping for manual and automatic compiler diagnostics. */
public final class IdeDiagnosticRegions {
    public final DiagnosticsContainer regions = new DiagnosticsContainer();
    public final int count;
    public IdeDiagnosticRegions(JSONArray diagnostics, String path, int length) throws JSONException {
        int added = 0;
        for (int i = 0; i < diagnostics.length(); i++) {
            JSONObject problem = diagnostics.getJSONObject(i);
            long start = problem.optLong("start", -1), end = problem.optLong("end", -1);
            if (path.equals(problem.optString("file")) && start >= 0 && start < length) {
                regions.addDiagnostic(new DiagnosticRegion((int)start, (int)Math.min(length, Math.max(start + 1, end)),
                    "ERROR".equals(problem.optString("severity")) ? DiagnosticRegion.SEVERITY_ERROR
                        : "INFO".equals(problem.optString("severity")) || "HINT".equals(problem.optString("severity"))
                            ? DiagnosticRegion.SEVERITY_TYPO : DiagnosticRegion.SEVERITY_WARNING));
                added++;
            }
        }
        count = added;
    }
}
