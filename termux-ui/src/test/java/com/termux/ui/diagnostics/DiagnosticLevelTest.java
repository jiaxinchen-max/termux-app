package com.termux.ui.diagnostics;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class DiagnosticLevelTest {
    @Test public void defaultKeepsAllOutputExactly() {
        String raw = "unclassified\n[DEBUG] detail\n[INFO] start\n[WARN] missing\n[ERROR] broken\n stack\n";
        assertEquals(raw, DiagnosticLevel.DEBUG.filter(raw));
        assertEquals(DiagnosticLevel.DEBUG, DiagnosticLevel.load(org.robolectric.RuntimeEnvironment.getApplication()));
    }
    @Test public void thresholdsKeepWholeRecordsAndErrorStacks() {
        String raw = "[DEBUG] detail\n[INFO] start\n[WARN] missing\n[ERROR] broken\n  at call()\n[INFO] resumed\n";
        String errors = DiagnosticLevel.ERROR.filter(raw);
        assertTrue(errors, errors.contains("broken\n  at call()"));
        assertFalse(errors.contains("detail")); assertFalse(errors.contains("start"));
        assertFalse(errors.contains("missing")); assertFalse(errors.contains("resumed"));
        assertTrue(DiagnosticLevel.WARN.filter(raw).contains("missing"));
        assertTrue(DiagnosticLevel.INFO.filter(raw).contains("start"));
    }
    @Test public void filtersStructuredLogcatAndWineFormats() {
        String raw = "{\"level\":\"INFO\",\"detail\":\"info-record\"}\n{\"level\":\"ERROR\",\"detail\":\"error-record\"}\n"
            + "12-28 10:30:01.005  123  456 D Game: debug-record\n"
            + "12-28 10:30:01.006  123  456 E Game: logcat-error\n"
            + "0040:warn:vulkan:wine-warning\n0040:err:module:wine-error\n";
        String errors = DiagnosticLevel.ERROR.filter(raw);
        assertTrue(errors.contains("error-record")); assertTrue(errors.contains("logcat-error"));
        assertTrue(errors.contains("wine-error")); assertFalse(errors.contains("info-record"));
        assertFalse(errors.contains("debug-record")); assertFalse(errors.contains("wine-warning"));
    }
    @Test public void boundedStructuredRecordKeepsItsSeverityEvenWhenTruncated() {
        String raw = "{\"level\":\"ERROR\",\"detail\":\"long message [truncated]\n";
        assertTrue(DiagnosticLevel.ERROR.filter(raw).contains("long message"));
        assertFalse(DiagnosticLevel.ERROR.filter(raw + "{\"detail\":\"independent-record\"}\n").contains("independent-record"));
    }
    @Test public void phaseAndExceptionProduceExplicitSeverity() {
        assertEquals(DiagnosticLevel.ERROR, DiagnosticLevel.eventLevel("failed", null));
        assertEquals(DiagnosticLevel.ERROR, DiagnosticLevel.eventLevel("saving", new java.io.IOException()));
        assertEquals(DiagnosticLevel.WARN, DiagnosticLevel.eventLevel("partial", null));
        assertEquals(DiagnosticLevel.INFO, DiagnosticLevel.eventLevel("started", null));
    }
}
