package com.termux.ui.ide;

import java.io.File;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeUnusedDeclarationFixTest {
    @Test public void admitsOnlyCurrentFileInfoWithAnActualActionAndDetachedReceipt()throws Exception {
        File file=new File("/tmp/Unused.java");String text="class Demo {}";
        JSONObject problem=new JSONObject().put("file",file.getCanonicalPath()).put("start",6).put("end",10)
            .put("message","'Demo' is not used").put("code","ide.java.unused.class").put("severity","INFO");
        JSONObject copy=IdeUnusedDeclarationFix.forDiagnostic(problem,file,text);assertNotNull(copy);
        problem.put("message","changed");assertEquals("'Demo' is not used",copy.getString("message"));
        for(String code:new String[]{"ide.java.unused.local","ide.java.unused.field","ide.java.unused.method","ide.java.unused.class"}) {
            assertNotNull(IdeUnusedDeclarationFix.operation(code));assertNotNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("code",code),file,text));
        }
        for(String code:new String[]{"ide.java.unused.param","ide.java.unused.other","ide.java.empty.block","ide.java.unused.throws","compiler.err.other"})assertNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("code",code),file,text));
        assertNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("severity","ERROR"),file,text));
        assertNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("file","/tmp/Other.java"),file,text));
        assertNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("start",-1),file,text));
        assertNull(IdeUnusedDeclarationFix.forDiagnostic(new JSONObject(copy.toString()).put("end",text.length()+1),file,text));
        java.util.List<io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion> hints=new java.util.ArrayList<>();
        new IdeDiagnosticRegions(new org.json.JSONArray().put(new JSONObject(copy.toString()).put("severity","HINT")),file.getCanonicalPath(),text.length()).regions.queryInRegion(hints,0,text.length());
        assertEquals(1,hints.size());assertEquals(io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion.SEVERITY_TYPO,hints.get(0).severity);
    }
}
