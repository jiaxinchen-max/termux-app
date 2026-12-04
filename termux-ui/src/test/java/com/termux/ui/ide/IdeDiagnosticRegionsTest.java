package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.diagnostic.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeDiagnosticRegionsTest {
    @Test public void diagnosticsAreFileScopedClampedAndCannotOverflowUtf16Positions() throws Exception {
        JSONArray problems = new JSONArray();
        problems.put(new JSONObject().put("file", "/A.java").put("start", 2).put("end", Long.MAX_VALUE).put("severity", "ERROR"));
        problems.put(new JSONObject().put("file", "/A.java").put("start", 9).put("end", -1).put("severity", "WARNING"));
        for (long start : new long[]{-1, 10, Long.MAX_VALUE}) problems.put(new JSONObject().put("file", "/A.java").put("start", start));
        problems.put(new JSONObject().put("file", "/B.java").put("start", 1));
        IdeDiagnosticRegions result = new IdeDiagnosticRegions(problems, "/A.java", 10);
        assertEquals(2, result.count); List<DiagnosticRegion> regions = new ArrayList<>(); result.regions.queryInRegion(regions, 0, 10);
        assertEquals(2, regions.size()); assertEquals(2, regions.get(0).startIndex); assertEquals(10, regions.get(0).endIndex);
        assertEquals(DiagnosticRegion.SEVERITY_ERROR, regions.get(0).severity);
        assertEquals(9, regions.get(1).startIndex); assertEquals(10, regions.get(1).endIndex);
    }
    @Test public void noProblemsCreatesAnEmptyContainerWhichClearsOldMarkers() throws Exception {
        IdeDiagnosticRegions result = new IdeDiagnosticRegions(new JSONArray(), "/A.java", 0);
        List<DiagnosticRegion> regions = new ArrayList<>(); result.regions.queryInRegion(regions, 0, 10);
        assertEquals(0, result.count); assertTrue(regions.isEmpty());
    }
}
